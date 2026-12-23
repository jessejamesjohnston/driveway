// SPDX-License-Identifier: Apache-2.0

package engine

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"testing"
	"time"

	"github.com/jessejamesjohnston/driveway/engine/fakedrive"
)

type searched struct {
	Hits    []found
	Done    bool
	Limited bool
}

func searchFor(t *testing.T, id, dir, query string) (searched, []string) {
	t.Helper()
	s, err := NewSearch(id, dir, query)
	if err != nil {
		t.Fatal(err)
	}
	for range 1000 {
		js, err := s.Results()
		if err != nil {
			t.Fatal(err)
		}
		var r searched
		if err := json.Unmarshal([]byte(js), &r); err != nil {
			t.Fatal(err)
		}
		if r.Done {
			var paths []string
			for _, h := range r.Hits {
				paths = append(paths, h.Path)
			}
			sort.Strings(paths)
			return r, paths
		}
		time.Sleep(5 * time.Millisecond)
	}
	t.Fatal("the search doesn't end")
	return searched{}, nil
}

func searchTree(t *testing.T, files ...string) string {
	t.Helper()
	root := t.TempDir()
	for _, f := range files {
		p := filepath.Join(root, f)
		if err := os.MkdirAll(filepath.Dir(p), 0o700); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte("x"), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	id := "a-search-" + token()
	if err := SetRemote(id, "local", `{}`); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { RemoveRemote(id) })
	t.Chdir(root) // where a local server starts
	if err := Check(id); err != nil {
		t.Fatal(err)
	}
	return id
}

func TestSearch(t *testing.T) {
	id := searchTree(t, "Beach.jpg", "2026/beach house/plan.pdf", "2026/a/b/c/THE BEACH.txt", "2026/other.txt",
		"@eaDir/beach.jpg", ".hidden/beach.jpg", ".driveway-12345678-beach.jpg", "Cafe\u0301 beach.txt")
	r, got := searchFor(t, id, "", "beach")
	want := "[2026/a/b/c/THE BEACH.txt 2026/beach house Beach.jpg Cafe\u0301 beach.txt]"
	if fmt.Sprint(got) != want || r.Limited {
		t.Fatalf("found %q (limited %v), want %s", got, r.Limited, want)
	}
	if _, got := searchFor(t, id, "", "CAF\u00c9"); len(got) != 1 {
		t.Fatalf("an accent written the other way: %q", got)
	}
	if _, got := searchFor(t, id, "", "nowhere"); len(got) != 0 {
		t.Fatalf("found %q", got)
	}
}

func TestSearchLimits(t *testing.T) {
	folders, hits, limit := searchFolders, searchHits, searchTime
	t.Cleanup(func() { searchFolders, searchHits, searchTime = folders, hits, limit })
	var files []string
	for i := range 30 {
		files = append(files, fmt.Sprintf("d%02d/file.txt", i))
	}
	id := searchTree(t, files...)
	searchFolders = 11
	if r, got := searchFor(t, id, "", "file"); !r.Limited || len(got) != 10 {
		t.Fatalf("limited %v, %d hits after 11 folders", r.Limited, len(got))
	}
	searchFolders, searchHits = folders, 5
	if r, got := searchFor(t, id, "", "file"); !r.Limited || len(got) != 5 {
		t.Fatalf("limited %v, %d hits of at most 5", r.Limited, len(got))
	}
	many := searchTree(t, "file1", "file2", "file3", "file4", "file5", "file6")
	if r, got := searchFor(t, many, "", "file"); !r.Limited || len(got) != 5 {
		t.Fatalf("limited %v, %d hits of six in the last folder", r.Limited, len(got))
	}
	searchHits, searchTime = hits, time.Nanosecond
	if r, _ := searchFor(t, id, "", "file"); !r.Limited {
		t.Fatal("out of time, and not said")
	}
}

// Where it started stays out of the paths.
func TestSearchInAFolder(t *testing.T) {
	id := searchTree(t, "a/b/file.txt", "file.txt")
	if _, got := searchFor(t, id, "a", "file"); fmt.Sprint(got) != "[b/file.txt]" {
		t.Fatalf("found %q", got)
	}
}

// Stopped in the middle, a search ends; a server that fails says so.
func TestSearchStopAndFail(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, nil)
	for i := range 50 {
		d.Add(top, fmt.Sprint("d", i), fakedrive.Folder, nil, longAgo)
	}
	slow := make(chan struct{})
	d.SetFault(func(o fakedrive.Op) string {
		if o.N > 3 {
			<-slow
		}
		return ""
	})
	s, err := NewSearch(id, "", "x")
	if err != nil {
		t.Fatal(err)
	}
	s.Stop()
	for i := 0; ; i++ {
		if js, err := s.Results(); err != nil || strings.Contains(js, `"done":true`) {
			break
		}
		if i > 1000 {
			t.Fatal("stopped, and still going")
		}
		time.Sleep(5 * time.Millisecond)
	}
	close(slow)
	// The first folder answers and the rest don't: said, not passed over.
	from := d.Calls("list")
	d.SetFault(func(o fakedrive.Op) string {
		if o.Kind == "list" && o.N > from+1 {
			return fakedrive.Full
		}
		return ""
	})
	if r, _ := searchFor(t, id, "", "x"); !r.Limited {
		t.Fatal("folders that couldn't be read, and not said")
	}
	d.SetFault(func(fakedrive.Op) string { return fakedrive.Denied })
	if s, err = NewSearch(id, "", "x"); err != nil {
		t.Fatal(err)
	}
	for i := 0; ; i++ {
		if _, err := s.Results(); err != nil {
			afWant(t, err, "denied", "")
			break
		}
		if i > 1000 {
			t.Fatal("no error")
		}
		time.Sleep(5 * time.Millisecond)
	}
}

func TestHead(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, nil)
	d.Add(top, "a.jpg", plain, []byte(strings.Repeat("0123456789", 1000)), longAgo)
	for n, want := range map[int64]int{100: 100, 1 << 20: 10_000} {
		b, err := Head(id, "a.jpg", n, 5000)
		if err != nil || len(b) != want {
			t.Fatalf("%d bytes of the first %d: %v", len(b), n, err)
		}
	}
	if _, err := Head(id, "b.jpg", 10, 5000); err == nil {
		t.Fatal("no error for a file that isn't there")
	}
}
