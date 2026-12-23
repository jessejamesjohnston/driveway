// SPDX-License-Identifier: Apache-2.0

package engine

import (
	"bytes"
	"crypto/tls"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/jessejamesjohnston/driveway/engine/fakedrive"
)

// What saveInPlace counts on Google Drive for, and what a save does there. It
// runs on the stand-in, or on a real account when DRIVEWAY_DRIVE_TOKEN holds
// an access token for it (tools/drive-check.sh asks for one). It makes one
// folder, touches nothing outside it, and puts it in the trash at the end.
func TestDriveRules(t *testing.T) {
	t.Parallel()
	var watch atomic.Pointer[func(int64) fakedrive.Fate]
	watched := func(sent int64) fakedrive.Fate {
		if w := watch.Load(); w != nil {
			return (*w)(sent)
		}
		return fakedrive.Go
	}
	bearer := os.Getenv("DRIVEWAY_DRIVE_TOKEN")
	real, addr := bearer != "", ""
	if !real {
		google := httptest.NewTLSServer(fakedrive.New().Handler())
		defer google.Close()
		addr = google.Listener.Addr().String()
	}
	// Google may take a moment to show a change, and to answer.
	settle, wait := func() { time.Sleep(2 * time.Second) }, 8*time.Second
	if real {
		lagStep = appLagStep // the other checks' is for the stand-in, which shows a change at once
	} else {
		settle, wait = func() {}, 300*time.Millisecond
	}
	// from has every connection meet its fate once one has sent n bytes.
	from := func(n int64, fate fakedrive.Fate) func(int64) fakedrive.Fate {
		var met atomic.Bool
		return func(sent int64) fakedrive.Fate {
			if sent > n {
				met.Store(true)
			}
			if met.Load() {
				return fate
			}
			return fakedrive.Go
		}
	}
	proxy := httptest.NewServer(fakedrive.Proxy(addr, wait, watched))
	defer proxy.Close()
	direct := httptest.NewServer(fakedrive.Proxy(addr, 0, nil))
	defer direct.Close()
	via, _ := url.Parse(direct.URL)
	g := &google{t: t, bearer: bearer, client: &http.Client{Timeout: time.Minute, Transport: &http.Transport{
		Proxy: http.ProxyURL(via), TLSClientConfig: &tls.Config{InsecureSkipVerify: !real}}}}

	folder := g.make(checkFolder+token(), fakedrive.Folder, "root", nil)
	defer g.call("PATCH", "/drive/v3/files/"+folder, `{"trashed":true}`, nil)
	id := "a-rules-" + token()
	more := map[string]string{"root_folder_id": folder}
	if real {
		more["service_account_credentials"] = ""
		more["token"] = fmt.Sprintf(`{"access_token":%q,"token_type":"Bearer","expiry":%q}`, bearer, time.Now().Add(50*time.Minute).Format(time.RFC3339))
	}
	if real {
		// Such a token sees only what this check makes.
		more["scope"] = "drive.file"
	}
	connectDrive(t, id, proxy.URL, more, !real)

	t.Run("a new document, saved at once, is one file", func(t *testing.T) {
		g := g.on(t)
		for i := range 5 {
			name := fmt.Sprintf("new %d.txt", i)
			if got, err := CreateNew(id, "", name, false, ""); err != nil || got != name {
				t.Fatal(got, err)
			}
			if n := len(g.named(folder, name)); n != 1 {
				t.Logf("a listing made at once shows %d files called %s (the save allows for that)", n, name)
			}
			if err := saveIt(t, id, name, []byte("content")); err != nil {
				t.Fatal(err)
			}
			settle()
			if n := g.named(folder, name); len(n) != 1 || g.content(n[0]) != "content" {
				t.Fatalf("%d files called %s", len(n), name)
			}
		}
	})
	t.Run("saving over a file keeps the file and its earlier version", func(t *testing.T) {
		g := g.on(t)
		was := g.make("over.txt", plain, folder, []byte("old"))
		if err := saveIt(t, id, "over.txt", []byte("new")); err != nil {
			t.Fatal(err)
		}
		g.one(folder, "over.txt", was, "new")
		if v := g.versions(was); len(v) != 2 || v[0] != "old" {
			t.Fatalf("its versions: %q", v)
		}
	})
	// The content is cut off half way, or arrives whole with the answer lost;
	// sent in one piece, and in parts (from 8 MB up).
	for _, size := range []int{2 << 20, 12 << 20} {
		name := fmt.Sprintf("%d MB.txt", size>>20)
		content := bytes.Repeat([]byte("new text "), size/9+1)[:size]
		var was string
		t.Run("cut off half way, "+name, func(t *testing.T) {
			g := g.on(t)
			was = g.make(name, plain, folder, []byte("old"))
			w := from(int64(size)*3/4, fakedrive.Cut)
			watch.Store(&w)
			err := saveIt(t, id, name, content)
			watch.Store(nil)
			afWant(t, err, "network", "")
			settle()
			g.one(folder, name, was, "old")
		})
		t.Run("the answer lost, then sent again, "+name, func(t *testing.T) {
			g := g.on(t)
			w := from(int64(size)-(64<<10), fakedrive.Deaf)
			watch.Store(&w)
			err := saveIt(t, id, name, content)
			watch.Store(nil)
			t.Logf("with the answer lost the save said: %v", err)
			g.one(folder, name, was, string(content))
			if err := saveIt(t, id, name, content); err != nil {
				t.Fatal(err)
			}
			g.one(folder, name, was, string(content))
		})
	}
	t.Run("the last part sent twice is taken once", func(t *testing.T) {
		g := g.on(t)
		h := g.call("POST", "/upload/drive/v3/files?uploadType=resumable", fmt.Sprintf(`{"name":"twice.txt","parents":[%q]}`, folder),
			map[string]string{"X-Upload-Content-Length": "4", "X-Upload-Content-Type": "text/plain"}).header
		for i := range 2 {
			r := g.call("PUT", h.Get("Location"), "text", map[string]string{"Content-Range": "bytes 0-3/4"})
			t.Logf("time %d: %d", i+1, r.code)
		}
		settle()
		if n := g.named(folder, "twice.txt"); len(n) != 1 {
			t.Fatalf("%d files", len(n))
		}
	})
	t.Run("a name two files have keeps both", func(t *testing.T) {
		g := g.on(t)
		a := g.make("two.txt", plain, folder, []byte("first"))
		time.Sleep(1100 * time.Millisecond)
		b := g.make("two.txt", plain, folder, []byte("second"))
		if err := saveIt(t, id, "two.txt", []byte("new")); err != nil {
			t.Fatal(err)
		}
		if n := g.named(folder, "two.txt"); len(n) != 2 || g.content(a) != "first" || g.content(b) != "new" {
			t.Fatalf("%d files: %q and %q", len(n), g.content(a), g.content(b))
		}
		if got := string(readAll(t, id, "two.txt")); got != "new" {
			t.Fatalf("it opens as %q", got)
		}
	})
	t.Run("a Google document and a shortcut take no save", func(t *testing.T) {
		g := g.on(t)
		doc := g.make("Report", fakedrive.Document, folder, nil)
		afWant(t, saveIt(t, id, "Report.docx", []byte("new")), "nosave", "")
		if n := g.named(folder, "Report"); len(n) != 1 || n[0] != doc {
			t.Fatalf("the document: %v", n)
		}
		file := g.make("target.txt", plain, folder, []byte("old"))
		g.call("POST", "/drive/v3/files", fmt.Sprintf(`{"name":"short.txt","mimeType":%q,"parents":[%q],"shortcutDetails":{"targetId":%q}}`,
			fakedrive.Shortcut, folder, file), nil)
		afWant(t, saveIt(t, id, "short.txt", []byte("new")), "shortcut", "")
		g.one(folder, "target.txt", file, "old")
	})
	t.Run("a file in the trash is not where a save goes", func(t *testing.T) {
		g := g.on(t)
		was := g.make("binned.txt", plain, folder, []byte("old"))
		g.call("PATCH", "/drive/v3/files/"+was, `{"trashed":true}`, nil)
		if err := saveIt(t, id, "binned.txt", []byte("new")); err != nil {
			t.Fatal(err)
		}
		n := g.named(folder, "binned.txt")
		if len(n) != 1 || n[0] == was || g.content(n[0]) != "new" {
			t.Fatalf("files: %v, the old one was %s", n, was)
		}
	})
}

// checkFolder starts the name of the folder TestDriveRules makes.
const checkFolder = "Driveway check "

// Puts the folders of a check that was stopped half way in the trash.
// tools/drive-check.sh runs it after every check, on the real account.
func TestDriveRulesTidy(t *testing.T) {
	t.Parallel()
	g := &google{t: t, bearer: os.Getenv("DRIVEWAY_DRIVE_TOKEN"), client: &http.Client{Timeout: time.Minute}}
	if g.bearer == "" {
		d := fakedrive.New()
		stand := httptest.NewTLSServer(d.Handler())
		defer stand.Close()
		proxy := httptest.NewServer(fakedrive.Proxy(stand.Listener.Addr().String(), 0, nil))
		defer proxy.Close()
		via, _ := url.Parse(proxy.URL)
		g.client.Transport = &http.Transport{Proxy: http.ProxyURL(via), TLSClientConfig: &tls.Config{InsecureSkipVerify: true}}
		left := g.make(checkFolder+token(), fakedrive.Folder, "root", nil)
		g.make("in it.txt", plain, left, []byte("x"))
		others := []string{g.make("Driveway checks", fakedrive.Folder, "root", nil), g.make(checkFolder+"notes.txt", plain, "root", []byte("x"))}
		defer func() {
			if n := g.checkFolders(); len(n) != 0 {
				t.Errorf("still there: %v", n)
			}
			for _, f := range d.Trash() {
				for _, id := range others {
					if f.ID == id {
						t.Errorf("%s went to the trash too", f.Name)
					}
				}
			}
		}()
	}
	for id, name := range g.checkFolders() {
		g.call("PATCH", "/drive/v3/files/"+id, `{"trashed":true}`, nil)
		t.Logf("put %s in the trash", name)
	}
}

// google asks Google itself, past rclone and Driveway.
type google struct {
	t      *testing.T
	bearer string
	client *http.Client
}

func (g *google) on(t *testing.T) *google { c := *g; c.t = t; return &c }

type googled struct {
	code   int
	body   []byte
	header http.Header
}

func (g *google) call(method, where, body string, headers map[string]string) googled {
	g.t.Helper()
	if strings.HasPrefix(where, "/") {
		where = "https://www.googleapis.com" + where
	}
	r, err := http.NewRequest(method, where, strings.NewReader(body))
	if err != nil {
		g.t.Fatal(err)
	}
	r.Header.Set("Authorization", "Bearer "+g.bearer)
	r.Header.Set("Content-Type", "application/json; charset=UTF-8")
	for k, v := range headers {
		r.Header.Set(k, v)
	}
	res, err := g.client.Do(r)
	if err != nil {
		g.t.Fatal(err)
	}
	defer res.Body.Close()
	b, _ := io.ReadAll(res.Body)
	if res.StatusCode >= 400 {
		g.t.Fatalf("Google answered %s to %s: %s", res.Status, method, b)
	}
	return googled{res.StatusCode, b, res.Header}
}

// make puts an item in a folder and returns its ID.
func (g *google) make(name, mimeType, parent string, content []byte) string {
	g.t.Helper()
	meta := fmt.Sprintf(`{"name":%q,"mimeType":%q,"parents":[%q]}`, name, mimeType, parent)
	var a googled
	if content == nil {
		a = g.call("POST", "/drive/v3/files", meta, nil)
	} else {
		body := "--b\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" + meta + "\r\n--b\r\nContent-Type: text/plain\r\n\r\n" + string(content) + "\r\n--b--"
		a = g.call("POST", "/upload/drive/v3/files?uploadType=multipart", body, map[string]string{"Content-Type": "multipart/related; boundary=b"})
	}
	var f struct{ ID string }
	if err := json.Unmarshal(a.body, &f); err != nil || f.ID == "" {
		g.t.Fatalf("no ID in %s", a.body)
	}
	return f.ID
}

// named is the IDs of the files of a name in a folder.
func (g *google) named(folder, name string) []string {
	g.t.Helper()
	q := url.Values{"q": {fmt.Sprintf("'%s' in parents and name='%s' and trashed=false", folder, name)}}
	var l struct{ Files []struct{ ID string } }
	if err := json.Unmarshal(g.call("GET", "/drive/v3/files?"+q.Encode(), "", nil).body, &l); err != nil {
		g.t.Fatal(err)
	}
	var ids []string
	for _, f := range l.Files {
		ids = append(ids, f.ID)
	}
	return ids
}

// checkFolders is the folders of earlier checks that are not in the trash, by ID.
func (g *google) checkFolders() map[string]string {
	g.t.Helper()
	q := url.Values{"q": {fmt.Sprintf("name contains '%s' and mimeType='%s' and trashed=false", strings.TrimSpace(checkFolder), fakedrive.Folder)}}
	var l struct{ Files []struct{ ID, Name string } }
	if err := json.Unmarshal(g.call("GET", "/drive/v3/files?"+q.Encode(), "", nil).body, &l); err != nil {
		g.t.Fatal(err)
	}
	found := map[string]string{}
	for _, f := range l.Files {
		if strings.HasPrefix(f.Name, checkFolder) { // (a search finds words, not beginnings)
			found[f.ID] = f.Name
		}
	}
	return found
}

func (g *google) content(id string) string {
	g.t.Helper()
	return string(g.call("GET", "/drive/v3/files/"+id+"?alt=media", "", nil).body)
}

// versions is the content of each of a file's versions, oldest first.
func (g *google) versions(id string) []string {
	g.t.Helper()
	var l struct{ Revisions []struct{ ID string } }
	if err := json.Unmarshal(g.call("GET", "/drive/v3/files/"+id+"/revisions", "", nil).body, &l); err != nil {
		g.t.Fatal(err)
	}
	var out []string
	for _, r := range l.Revisions {
		out = append(out, string(g.call("GET", "/drive/v3/files/"+id+"/revisions/"+r.ID+"?alt=media", "", nil).body))
	}
	return out
}

// one checks that a single file has the name, the one with that ID, holding content.
func (g *google) one(folder, name, id, content string) {
	g.t.Helper()
	if n := g.named(folder, name); len(n) != 1 || n[0] != id {
		g.t.Fatalf("files called %s: %v, want only %s", name, n, id)
	}
	if got := g.content(id); got != content {
		g.t.Fatalf("%s holds %d bytes starting %q", name, len(got), got[:min(len(got), 20)])
	}
}
