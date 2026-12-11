// SPDX-License-Identifier: Apache-2.0

package engine

// The time a listing shows for each file. S3 keeps two: the one the server
// records when an object is stored, which comes with the listing, and the
// file's own time that rclone stores beside the object at upload, which
// costs a request per object to read back.

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/http/httputil"
	"os"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/rclone/rclone/fs"
)

// longAgo is a file time no upload in these checks could happen at.
var longAgo = time.Date(2001, 2, 3, 4, 5, 6, 0, time.UTC)

// agedFile is a local file holding data, last changed at longAgo.
func agedFile(t *testing.T, data string) string {
	t.Helper()
	p := local(t, []byte(data))
	if err := os.Chtimes(p, longAgo, longAgo); err != nil {
		t.Fatal(err)
	}
	return p
}

// listed is the folder dir as List returns it.
func listed(t *testing.T, id, dir string) []entry {
	t.Helper()
	ls, err := List(id, dir)
	if err != nil {
		t.Fatal(err)
	}
	var es []entry
	if err := json.Unmarshal([]byte(ls), &es); err != nil {
		t.Fatal(err)
	}
	return es
}

// requestLog is every request that passed through countedS3, as "METHOD path".
type requestLog struct {
	mu   sync.Mutex
	seen []string
}

// take returns the requests seen since the last take.
func (l *requestLog) take() []string {
	l.mu.Lock()
	defer l.mu.Unlock()
	out := l.seen
	l.seen = nil
	return out
}

// countedS3 sets up the server id as the S3 test server reached through a
// local proxy that notes every request. The proxy leaves the Host header as
// the engine sent it, since the request's signature covers it. more is any
// further settings, as JSON members that each start with a comma.
func countedS3(t *testing.T, id, more string) *requestLog {
	t.Helper()
	log := &requestLog{}
	proxy := &httputil.ReverseProxy{Director: func(r *http.Request) {
		r.URL.Scheme, r.URL.Host = "http", "127.0.0.1:9000"
	}}
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		log.mu.Lock()
		log.seen = append(log.seen, r.Method+" "+r.URL.Path)
		log.mu.Unlock()
		proxy.ServeHTTP(w, r)
	}))
	t.Cleanup(srv.Close)
	params := fmt.Sprintf(`{"provider":"Other","endpoint":%q,"access_key_id":"driveway","secret_access_key":"driveway-test"%s}`, srv.URL, more)
	if err := SetRemote(id, "s3", params); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { RemoveRemote(id) })
	return log
}

// An S3 folder's listing shows the time the server stored each object, which
// the listing itself carries: no request is made per object, however many
// the folder holds.
func TestS3ListingShowsServerTimesWithoutAskingPerObject(t *testing.T) {
	if os.Getenv("DRIVEWAY_SERVERS") == "" {
		t.Skip("set DRIVEWAY_SERVERS=1 with test/servers running")
	}
	const id = "t-s3-times"
	log := countedS3(t, id, "")
	dir := "dw-bucket/times-" + token()
	defer Delete(id, dir)
	earliest := time.Now().Add(-2 * time.Second)
	names := []string{"few/a.txt"}
	for i := range 6 {
		names = append(names, fmt.Sprintf("many/%d.txt", i))
	}
	for _, n := range names {
		if err := Upload(id, dir+"/"+n, agedFile(t, n)); err != nil {
			t.Fatal(err)
		}
	}
	latest := time.Now().Add(2 * time.Second)

	// The server did keep the file's own time beside each object: read the
	// way rclone reads it by default, it is what comes back. Otherwise the
	// times below could not tell the two apart.
	plain, err := fs.NewFs(context.Background(), id+":"+dir+"/many")
	if err != nil {
		t.Fatal(err)
	}
	defer shutdown(plain)
	o, err := plain.NewObject(context.Background(), "0.txt")
	if err != nil {
		t.Fatal(err)
	}
	if got := o.ModTime(context.Background()); !got.Equal(longAgo) {
		t.Fatalf("the time stored beside the object is %v, want the file's own %v", got, longAgo)
	}

	log.take()
	few := listed(t, id, dir+"/few")
	fewRequests := log.take()
	many := listed(t, id, dir+"/many")
	manyRequests := log.take()
	if len(few) != 1 || len(many) != 6 {
		t.Fatalf("listed %d and %d entries, want 1 and 6", len(few), len(many))
	}
	for _, e := range many {
		at := time.UnixMilli(e.MTime)
		if at.Before(earliest) || at.After(latest) {
			t.Errorf("%s is listed at %v, want when the server stored it (between %v and %v)",
				e.Name, at.UTC(), earliest.UTC(), latest.UTC())
		}
	}
	for _, r := range manyRequests {
		if strings.HasPrefix(r, "HEAD ") || strings.HasSuffix(r, ".txt") {
			t.Errorf("listing the folder asked about one object: %s", r)
		}
	}
	if len(manyRequests) != len(fewRequests) {
		t.Errorf("listing 6 objects took %d requests and listing 1 took %d, want the same:\n%s\n%s",
			len(manyRequests), len(fewRequests), strings.Join(manyRequests, "\n"), strings.Join(fewRequests, "\n"))
	}

	// One file's details show the same time as its line in the listing, to
	// the second (S3 answers about one object in whole seconds, and a
	// listing may carry fractions).
	st, err := Stat(id, dir+"/many/0.txt")
	if err != nil {
		t.Fatal(err)
	}
	var one entry
	if err := json.Unmarshal([]byte(st), &one); err != nil {
		t.Fatal(err)
	}
	if one.MTime/1000 != many[0].MTime/1000 {
		t.Errorf("0.txt: its details say %v and its listing %v", time.UnixMilli(one.MTime).UTC(), time.UnixMilli(many[0].MTime).UTC())
	}

	// A server set to skip the request for an object's details is not read
	// this way: asking for the file's own time is then the one request that
	// fetches the size.
	const bare = "t-s3-times-bare"
	countedS3(t, bare, `,"no_head_object":true`)
	st, err = Stat(bare, dir+"/many/0.txt")
	if err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal([]byte(st), &one); err != nil {
		t.Fatal(err)
	}
	if one.Size != int64(len("many/0.txt")) || one.MTime != longAgo.UnixMilli() {
		t.Errorf("with no_head_object set, 0.txt's details are %s, want %d bytes at the file's own time", st, len("many/0.txt"))
	}

	// Only S3 servers are read this way: rclone's own setting, which covers
	// every service, stays off.
	if fs.GetConfig(context.Background()).UseServerModTime {
		t.Error("rclone's own settings now use server times for every service")
	}
}

// Which servers are opened to show the server's times: S3 ones, unless a
// stored setting makes that change more than the time shown. Nothing here
// connects to a server.
func TestOnlyPlainS3ServersShowServerTimes(t *testing.T) {
	const s3 = `"provider":"Other","access_key_id":"k","secret_access_key":"s"`
	for i, c := range []struct {
		name, backend, params string
		empty                 []string // keys stored with an empty value, which SetRemote itself never stores
		want                  bool
	}{
		{"s3", "s3", `{` + s3 + `}`, nil, true},
		{"s3 with no_head_object", "s3", `{` + s3 + `,"no_head_object":true}`, nil, false},
		{"s3 with decompress", "s3", `{` + s3 + `,"decompress":"true"}`, nil, false},
		{"s3 with download_url", "s3", `{` + s3 + `,"download_url":"https://files.example.com"}`, nil, false},
		{"s3 with object_lock_mode", "s3", `{` + s3 + `,"object_lock_mode":"GOVERNANCE"}`, nil, false},
		{"s3 with object_lock_retain_until_date", "s3", `{` + s3 + `,"object_lock_retain_until_date":"2030-01-01T00:00:00Z"}`, nil, false},
		{"s3 with object_lock_legal_hold_status", "s3", `{` + s3 + `,"object_lock_legal_hold_status":"ON"}`, nil, false},
		{"s3 with each of them off or empty", "s3", `{` + s3 + `,"no_head_object":false,"decompress":"false"}`,
			[]string{"download_url", "object_lock_mode", "object_lock_retain_until_date", "object_lock_legal_hold_status"}, true},
		{"swift", "swift", `{}`, nil, false},
		{"azureblob", "azureblob", `{}`, nil, false},
		{"oracleobjectstorage", "oracleobjectstorage", `{}`, nil, false},
		{"sftp", "sftp", `{"host":"127.0.0.1"}`, nil, false},
		{"webdav", "webdav", `{"url":"http://127.0.0.1:8080","vendor":"other"}`, nil, false},
	} {
		id := fmt.Sprintf("t-times-%d", i)
		if err := SetRemote(id, c.backend, c.params); err != nil {
			t.Fatalf("%s: %v", c.name, err)
		}
		t.Cleanup(func() { RemoveRemote(id) })
		for _, k := range c.empty {
			store.setQuiet(id, k, "")
		}
		if got := fs.GetConfig(settingsContext(id)).UseServerModTime; got != c.want {
			t.Errorf("%s: opened to show server times: %v, want %v", c.name, got, c.want)
		}
	}
	if fs.GetConfig(context.Background()).UseServerModTime {
		t.Error("rclone's own settings now use server times for every service")
	}
}

// A server that keeps the time a file is given shows that time: an SFTP
// folder lists a file at its own time, not at the time it was uploaded.
func TestSFTPListingShowsTheFilesOwnTime(t *testing.T) {
	if os.Getenv("DRIVEWAY_SERVERS") == "" {
		t.Skip("set DRIVEWAY_SERVERS=1 with test/servers running")
	}
	s := servers[0]
	if s.backend != "sftp" {
		t.Fatalf("the first test server is %s, want sftp", s.backend)
	}
	if err := SetRemote(s.id, s.backend, s.params); err != nil {
		t.Fatal(err)
	}
	dir := join(s.base, "times-"+token())
	defer Delete(s.id, dir)
	if err := Upload(s.id, dir+"/a.txt", agedFile(t, "a")); err != nil {
		t.Fatal(err)
	}
	es := listed(t, s.id, dir)
	if len(es) != 1 || es[0].MTime != longAgo.UnixMilli() {
		t.Fatalf("listed %+v, want a.txt at %v", es, longAgo)
	}
	st, err := Stat(s.id, dir+"/a.txt")
	if err != nil {
		t.Fatal(err)
	}
	var one entry
	if err := json.Unmarshal([]byte(st), &one); err != nil {
		t.Fatal(err)
	}
	if one.MTime != longAgo.UnixMilli() {
		t.Fatalf("its details say %v, want %v", time.UnixMilli(one.MTime).UTC(), longAgo)
	}
}
