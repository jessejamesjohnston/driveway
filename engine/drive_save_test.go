// SPDX-License-Identifier: Apache-2.0

package engine

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/rclone/rclone/fs"
	"github.com/rclone/rclone/fs/config/configmap"
	mega "github.com/t3rm1n4l/go-mega"

	"github.com/jessejamesjohnston/driveway/engine/fakedrive"
)

// Saves on services where two files can share a name (samename.go), through
// rclone's own Google Drive backend and a stand-in for Google.

const (
	top   = fakedrive.Root
	plain = "text/plain; charset=utf-8"
)

var driveKey = sync.OnceValue(fakedrive.Key)

// driveServer adds a Google Drive server whose Google is d and returns its
// id. more adds settings.
func driveServer(t testing.TB, d *fakedrive.Drive, more map[string]string) string {
	t.Helper()
	google := httptest.NewTLSServer(d.Handler())
	t.Cleanup(google.Close)
	proxy := httptest.NewServer(fakedrive.Proxy(google.Listener.Addr().String(), 0, nil))
	t.Cleanup(proxy.Close)
	id := "a-drive-" + token()
	addDrive(t, id, proxy.URL, more)
	return id
}

var connecting sync.Mutex

// besideType is rclone's Drive backend under another name, so that saves on it
// go the way of the services with no update in place (saveBeside): it too
// renames and deletes by ID.
const besideType = "adrivebeside"

// driveAlias is every such name.
var driveAlias = map[string]bool{besideType: true, noIDType: true, oddType: true}

func init() {
	ri, err := fs.Find("drive")
	if err != nil {
		panic(err)
	}
	beside := *ri
	beside.Name, beside.Prefix, beside.Hide = besideType, besideType, true
	fs.Register(&beside)
	odd := beside
	odd.Name, odd.Prefix = oddType, oddType
	odd.NewFs = func(c context.Context, name, root string, m configmap.Mapper) (fs.Fs, error) {
		f, err := ri.NewFs(c, name, root, m)
		if err != nil {
			return nil, err
		}
		ft := *f.Features()
		move := ft.Move
		ft.Move = func(c context.Context, o fs.Object, to string) (fs.Object, error) {
			if _, err := move(c, o, to); err != nil {
				return nil, err
			}
			return f.NewObject(c, to)
		}
		return &oddFs{Fs: f, ft: &ft}, nil
	}
	fs.Register(&odd)
	noID := beside
	noID.Name, noID.Prefix = noIDType, noIDType
	noID.NewFs = func(c context.Context, name, root string, m configmap.Mapper) (fs.Fs, error) {
		f, err := ri.NewFs(c, name, root, m)
		if err != nil {
			return nil, err
		}
		ft := *f.Features()
		move := ft.Move
		ft.Move = func(c context.Context, o fs.Object, to string) (fs.Object, error) {
			moved, err := move(c, o.(*noIDObject).Object, to)
			if err != nil {
				return nil, err
			}
			return &noIDObject{moved}, nil
		}
		return &noIDFs{Fs: f, ft: &ft}, nil
	}
	fs.Register(&noID)
	newIDs[oddType] = true
	appLagStep, lagStep = lagStep, 10*time.Millisecond
}

// appLagStep is lagStep as the app has it.
var appLagStep time.Duration

// noIDType is besideType with no IDs, as rclone's Uloz.to.
const noIDType = "adrivenoid"

type noIDFs struct {
	fs.Fs
	ft *fs.Features
}

func (f *noIDFs) Features() *fs.Features { return f.ft }

func (f *noIDFs) List(c context.Context, dir string) (fs.DirEntries, error) {
	es, err := f.Fs.List(c, dir)
	for i, e := range es {
		if o, ok := e.(fs.Object); ok {
			es[i] = &noIDObject{o}
		}
	}
	return es, err
}

func (f *noIDFs) Put(c context.Context, in io.Reader, src fs.ObjectInfo, options ...fs.OpenOption) (fs.Object, error) {
	o, err := f.Fs.Put(c, in, src, options...)
	if o == nil {
		return nil, err
	}
	return &noIDObject{o}, err
}

type noIDObject struct{ fs.Object }

// oddType is besideType with two services' habits: a rename answers with
// whatever has the name (put.io), and a delete the service refused is reported
// as done (1Fichier).
const oddType = "adriveodd"

type oddFs struct {
	fs.Fs
	ft *fs.Features
}

func (f *oddFs) Features() *fs.Features { return f.ft }

func (f *oddFs) List(c context.Context, dir string) (fs.DirEntries, error) {
	es, err := f.Fs.List(c, dir)
	for i, e := range es {
		if o, ok := e.(fs.Object); ok {
			es[i] = &oddObject{o}
		}
	}
	return es, err
}

type oddObject struct{ fs.Object }

func (o *oddObject) ID() string { return o.Object.(fs.IDer).ID() }
func (o *oddObject) Remove(c context.Context) error {
	if err := o.Object.Remove(c); err != nil && !strings.Contains(err.Error(), "insufficientFilePermissions") {
		return err
	}
	return nil
}

// addDrive adds the server id, whose Google is behind proxy. more adds
// settings; "type" picks besideType.
func addDrive(t testing.TB, id, proxy string, more map[string]string) {
	t.Helper()
	connectDrive(t, id, proxy, more, true)
}

// connectDrive is addDrive; anyCert takes the stand-in's certificate for Google's.
func connectDrive(t testing.TB, id, proxy string, more map[string]string, anyCert bool) {
	t.Helper()
	setup()
	params := map[string]string{"service_account_credentials": driveKey(), "scope": "drive", "root_folder_id": top,
		"pacer_min_sleep": "1ms"}
	for k, v := range more {
		params[k] = v
	}
	kind := "drive"
	if k := params["type"]; k != "" {
		kind = k
		delete(params, "type")
	}
	b, _ := json.Marshal(params)
	if err := SetRemote(id, kind, string(b)); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { RemoveRemote(id) })
	// rclone reads these when it connects, for that connection's life.
	connecting.Lock()
	defer connecting.Unlock()
	ci := fs.GetConfig(ctx())
	was, insecure := ci.HTTPProxy, ci.InsecureSkipVerify
	ci.HTTPProxy, ci.InsecureSkipVerify = proxy, anyCert
	defer func() { ci.HTTPProxy, ci.InsecureSkipVerify = was, insecure }()
	if _, err := remote(ctx(), id); err != nil {
		t.Fatal(err)
	}
}

// inParts makes every upload one in parts, as a large file's is.
var inParts = map[string]string{"upload_cutoff": "0", "chunk_size": "256Ki"}

// holds is what a folder holds: "name=content", and "+n" for n earlier versions.
func holds(d *fakedrive.Drive, folder string) string {
	var out []string
	for _, f := range d.In(folder) {
		s := f.Name + "=" + short(f.Content)
		if len(f.Earlier) > 0 {
			s += fmt.Sprintf("+%d", len(f.Earlier))
		}
		out = append(out, s)
	}
	return strings.Join(out, " ")
}

// short is a file's first word: the tests' large files repeat one.
func short(b []byte) string { return strings.SplitN(string(b), " ", 2)[0] }

// both runs check with a small file and with one large enough to go in
// parts, and with either of two files of one name listed first.
func both(t *testing.T, check func(t *testing.T, d *fakedrive.Drive, id string, new []byte)) {
	for _, size := range []string{"small", "parts"} {
		for _, newest := range []bool{false, true} {
			t.Run(fmt.Sprintf("%s newest-first=%v", size, newest), func(t *testing.T) {
				t.Parallel()
				d := fakedrive.New()
				d.Newest = newest
				new, more := []byte("new version"), map[string]string(nil)
				if size == "parts" {
					new, more = []byte("new "+strings.Repeat("version ", 80_000)), inParts
				}
				check(t, d, driveServer(t, d, more), new)
			})
		}
	}
}

func saveIt(t *testing.T, id, p string, content []byte) error {
	t.Helper()
	return UploadWithProgress(id, p, local(t, content), nil)
}

func want(t *testing.T, d *fakedrive.Drive, folder, expect string) {
	t.Helper()
	if got := holds(d, folder); got != expect {
		t.Fatalf("in the folder: %q, want %q", got, expect)
	}
}

func TestDriveSave(t *testing.T) {
	old := []byte("old")
	fail := func(kind, what string) func(fakedrive.Op) string {
		return func(o fakedrive.Op) string {
			if o.Kind == kind || kind == "content" && o.Kind == "start" {
				return what
			}
			return ""
		}
	}
	t.Run("over a file keeps its ID and its earlier version", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			was := d.Add(top, "f.txt", plain, old, longAgo)
			d.Add(top, "other.txt", plain, old, longAgo)
			if err := saveIt(t, id, "f.txt", new); err != nil {
				t.Fatal(err)
			}
			want(t, d, top, "f.txt=new+1 other.txt=old")
			if f := d.Get(was); string(f.Content) != string(new) || string(f.Earlier[0]) != "old" {
				t.Fatalf("the file with the old ID holds %q, before that %q", short(f.Content), f.Earlier)
			}
			if tr := d.Trash(); len(tr) != 0 {
				t.Fatalf("in the trash: %+v", tr)
			}
		})
	})
	t.Run("a new file, in a new folder", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			if err := saveIt(t, id, "d/f.txt", new); err != nil {
				t.Fatal(err)
			}
			want(t, d, d.In(top)[0].ID, "f.txt=new")
		})
	})
	t.Run("the account is full", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			d.Add(top, "f.txt", plain, old, longAgo)
			d.SetFault(fail("content", fakedrive.Full))
			afWant(t, saveIt(t, id, "f.txt", new), "full", "storage quota")
			want(t, d, top, "f.txt=old")
		})
	})
	t.Run("asked too often is not a full account", func(t *testing.T) {
		d := fakedrive.New()
		id := driveServer(t, d, nil)
		d.Add(top, "f.txt", plain, old, longAgo)
		d.SetFault(fail("content", fakedrive.Busy))
		afWant(t, saveIt(t, id, "f.txt", []byte("new")), "other", "Quota exceeded")
		want(t, d, top, "f.txt=old")
	})
	t.Run("a file the account may only read", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			d.Add(top, "f.txt", plain, old, longAgo)
			d.SetFault(fail("content", fakedrive.Denied))
			afWant(t, saveIt(t, id, "f.txt", new), "denied", "permissions")
			want(t, d, top, "f.txt=old")
		})
	})
	t.Run("a folder shared from a personal Drive", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			d.NoRoomForNew = true
			d.Add(top, "f.txt", plain, old, longAgo)
			if err := saveIt(t, id, "f.txt", new); err != nil {
				t.Fatal(err)
			}
			afWant(t, saveIt(t, id, "g.txt", new), "full", "Service Accounts do not have storage quota")
			want(t, d, top, "f.txt=new+1")
		})
	})
	t.Run("changed elsewhere during the upload", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			was := d.Add(top, "f.txt", plain, old, longAgo)
			d.Meanwhile = func(fakedrive.Op) { d.SetContent(was, []byte("theirs"), time.Now()) }
			if err := saveIt(t, id, "f.txt", new); err != nil {
				t.Fatal(err)
			}
			want(t, d, top, "f.txt=new+2")
			if e := d.Get(was).Earlier; string(e[1]) != "theirs" {
				t.Fatalf("earlier versions: %q", e)
			}
		})
	})
	for _, c := range []struct{ name, expect string }{
		{"put in the trash", "f.txt=new"},
		{"renamed", "g.txt=new+1 f.txt=new"},
		{"erased", "f.txt=new"},
	} {
		t.Run(c.name+" elsewhere during the upload", func(t *testing.T) {
			both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
				was := d.Add(top, "f.txt", plain, old, longAgo)
				d.Meanwhile = func(o fakedrive.Op) {
					if o.ID == "" {
						return
					}
					switch c.name {
					case "put in the trash":
						d.Change(was, func(f *fakedrive.File) { f.Trashed = true })
					case "renamed":
						d.Change(was, func(f *fakedrive.File) { f.Name = "g.txt" })
					default:
						d.Erase(was)
					}
				}
				if err := saveIt(t, id, "f.txt", new); err != nil {
					t.Fatal(err)
				}
				want(t, d, top, c.expect)
			})
		})
	}
	t.Run("its folder was thrown away and made again elsewhere", func(t *testing.T) {
		d := fakedrive.New()
		id := driveServer(t, d, nil)
		gone := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
		d.Add(gone, "f.txt", plain, old, longAgo)
		if _, err := List(id, "d"); err != nil {
			t.Fatal(err)
		}
		d.Change(gone, func(f *fakedrive.File) { f.Trashed = true })
		now := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
		if err := saveIt(t, id, "d/f.txt", []byte("new")); err != nil {
			t.Fatal(err)
		}
		want(t, d, now, "f.txt=new")
	})
	t.Run("a name two files already have", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			d.Add(top, "f.txt", plain, []byte("older"), longAgo)
			d.Add(top, "f.txt", plain, []byte("newer"), longAgo.Add(time.Hour))
			d.Add(top, "f.txt", plain, []byte("oldest"), longAgo.Add(-time.Hour))
			if err := saveIt(t, id, "f.txt", new); err != nil {
				t.Fatal(err)
			}
			want(t, d, top, "f.txt=older f.txt=new+1 f.txt=oldest")
			// What was saved is what opens.
			if got := short(readAll(t, id, "f.txt")); got != "new" {
				t.Fatalf("opens as %q", got)
			}
			// Deleting or renaming "f.txt" could take any of them.
			if _, err := List(id, ""); err != nil {
				t.Fatal(err)
			}
			afWant(t, DeleteWithin(id, "f.txt", 0), "samename", "two files")
			afWant(t, RenameWithin(id, "f.txt", "g.txt", 0), "samename", "two files")
			afWant(t, MoveWithin(id, "f.txt", "d/f.txt", 0), "samename", "two files")
			want(t, d, top, "f.txt=older f.txt=new+1 f.txt=oldest")
		})
	})
	t.Run("a late save over a name two files have still opens", func(t *testing.T) {
		// Saved before the other file's last change, sent after it.
		d := fakedrive.New()
		id := driveServer(t, d, nil)
		d.Add(top, "f.txt", plain, []byte("one"), longAgo.Add(time.Hour))
		d.Add(top, "f.txt", plain, []byte("two"), longAgo.Add(2*time.Hour))
		if err := UploadWithProgress(id, "f.txt", agedFile(t, "new"), nil); err != nil {
			t.Fatal(err)
		}
		if got := string(readAll(t, id, "f.txt")); got != "new" {
			t.Fatalf("opens as %q", got)
		}
	})
	t.Run("a Google document", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			doc := d.Add(top, "Report", fakedrive.Document, []byte("doc"), longAgo)
			afWant(t, saveIt(t, id, "Report.docx", new), "nosave", "")
			want(t, d, top, "Report=doc")
			if f := d.Get(doc); f.Trashed || f.Mime != fakedrive.Document {
				t.Fatalf("the document is now %+v", f)
			}
			// A Word file of the same shown name is the one that opens and saves.
			d.Add(top, "Report.docx", plain, old, longAgo.Add(-time.Hour))
			if err := saveIt(t, id, "Report.docx", new); err != nil {
				t.Fatal(err)
			}
			want(t, d, top, "Report=doc Report.docx=new+1")
			if got := short(readAll(t, id, "Report.docx")); got != "new" {
				t.Fatalf("opens as %q", got)
			}
		})
	})
	t.Run("a shortcut", func(t *testing.T) {
		both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
			away := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
			target := d.Add(away, "f.txt", plain, old, longAgo)
			d.AddShortcut(top, "f.txt", target)
			afWant(t, saveIt(t, id, "f.txt", new), "shortcut", "")
			want(t, d, top, "d= f.txt=")
			want(t, d, away, "f.txt=old")
		})
	})
	t.Run("a folder has the name", func(t *testing.T) {
		d := fakedrive.New()
		id := driveServer(t, d, nil)
		d.Add(top, "f.txt", fakedrive.Folder, nil, longAgo)
		afWant(t, saveIt(t, id, "f.txt", []byte("new")), "exists", "is a folder")
		want(t, d, top, "f.txt=")
	})
	t.Run("a listing says what can't be saved over", func(t *testing.T) {
		d := fakedrive.New()
		id := driveServer(t, d, nil)
		f := d.Add(top, "a.txt", plain, old, longAgo)
		d.Add(top, "Report", fakedrive.Document, nil, longAgo)
		d.AddShortcut(top, "s.txt", f)
		js, err := List(id, "")
		if err != nil {
			t.Fatal(err)
		}
		var es []entry
		if err := json.Unmarshal([]byte(js), &es); err != nil {
			t.Fatal(err)
		}
		got := map[string]string{}
		for _, e := range es {
			got[e.Name] = e.NoSave
		}
		if fmt.Sprint(got) != "map[Report.docx:nosave a.txt: s.txt:shortcut]" {
			t.Fatalf("can't be saved over: %v", got)
		}
	})
}

// A new document is made, then written: one file, even while listings don't
// show it yet, and however many apps ask at once.
func TestDriveNewDocument(t *testing.T) {
	d := fakedrive.New()
	d.Lag = 4
	id := driveServer(t, d, nil)
	name, err := CreateNew(id, "", "f.txt", false, "")
	if err != nil || name != "f.txt" {
		t.Fatal(name, err)
	}
	for range 2 {
		if err := saveIt(t, id, "f.txt", []byte("new")); err != nil {
			t.Fatal(err)
		}
	}
	want(t, d, top, "f.txt=new+2")
	// Deleted here, it is not the file a later save of that name writes to.
	was := d.In(top)[0].ID
	d.Lag = 0
	d.Change(was, func(f *fakedrive.File) { *f = fakedrive.File{ID: f.ID, Name: f.Name, Mime: f.Mime, Parent: f.Parent} })
	if err := DeleteWithin(id, "f.txt", 0); err != nil {
		t.Fatal(err)
	}
	if err := saveIt(t, id, "f.txt", []byte("again")); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=again")

	var wg sync.WaitGroup
	for range 4 {
		wg.Add(1)
		go func() {
			defer wg.Done()
			_, _ = CreateNew(id, "", "g.txt", false, "[]")
		}()
	}
	wg.Wait()
	names := d.Names(top)
	for i := 1; i < len(names); i++ {
		if names[i] == names[i-1] {
			t.Fatalf("two files share a name: %q", names)
		}
	}
}

// Two saves of one file at the same time leave one file, and the save that
// lost is in its version history.
func TestDriveTwoSavesAtOnce(t *testing.T) {
	both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
		d.Add(top, "f.txt", plain, []byte("old"), longAgo)
		other := []byte("other" + strings.TrimPrefix(string(new), "new"))
		for _, p := range []string{"f.txt", "g.txt"} {
			var wg sync.WaitGroup
			for _, b := range [][]byte{new, other} {
				l := local(t, b)
				wg.Add(1)
				go func() {
					defer wg.Done()
					if err := UploadWithProgress(id, p, l, nil); err != nil {
						t.Error(err)
					}
				}()
			}
			wg.Wait()
		}
		in := d.In(top)
		if len(in) != 2 || len(in[0].Earlier) != 2 || len(in[1].Earlier) != 1 {
			t.Fatalf("in the folder: %s", holds(d, top))
		}
		if got := short(in[1].Content) + short(in[1].Earlier[0]); got != "newother" && got != "othernew" {
			t.Fatalf("the new file holds %s", got)
		}
	})
}

// Whatever happens to any request of a save, the old content or the new is
// whole at the file's name, and trying again ends with one file holding the
// new content and nothing left over. In place there is one file throughout.
func TestDriveSaveCutAnywhere(t *testing.T) {
	t.Parallel()
	type cut struct {
		kind            string
		existing, parts bool
		what            string
		at, forHow      int
	}
	// A save makes fewer requests than this, connecting included.
	const most = 12
	var wg sync.WaitGroup
	few := make(chan struct{}, 1500) // most of a cut save is rclone waiting to try again
	for _, kind := range []string{"drive", besideType} {
		for _, existing := range []bool{true, false} {
			for _, parts := range []bool{false, true} {
				for _, what := range []string{fakedrive.Drop, fakedrive.DropHalf, fakedrive.DropLate, fakedrive.Full, fakedrive.Denied, fakedrive.Broken} {
					// rclone tries most requests twice: one failure it gets
					// past by itself (which matters if the request was done), two
					// fail a request, 1000 is a dead connection.
					for _, forHow := range []int{1, 2, 1000} {
						if forHow == 1 && what != fakedrive.DropLate {
							continue
						}
						for at := 1; at <= most; at++ {
							c := cut{kind, existing, parts, what, at, forHow}
							wg.Add(1)
							few <- struct{}{}
							go func() {
								defer wg.Done()
								defer func() { <-few }()
								reached, err := cutSave(t, c.kind, c.existing, c.parts, c.what, c.at, c.forHow)
								if err != nil {
									t.Errorf("%+v: %v", c, err)
								}
								if reached && c.at == most {
									t.Errorf("%+v: a save makes more requests than this check cuts", c)
								}
							}()
						}
					}
				}
			}
		}
	}
	wg.Wait()
}

// cutSave fails a save's requests from number at on, for forHow requests,
// then saves again with nothing failing. reached: the save got that far.
func cutSave(t *testing.T, kind string, existing, parts bool, what string, at, forHow int) (reached bool, _ error) {
	d := fakedrive.New()
	more, size := map[string]string{"type": kind}, 1
	if parts {
		size = 40_000
		for k, v := range inParts {
			more[k] = v
		}
	}
	id := driveServer(t, d, more)
	if existing {
		d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	}
	src := local(t, []byte("new "+strings.Repeat("version ", size)))
	var mu sync.Mutex
	n := 0
	d.SetFault(func(fakedrive.Op) string {
		mu.Lock()
		defer mu.Unlock()
		n++
		if n >= at && n < at+forHow {
			reached = true
			return what
		}
		return ""
	})
	err := UploadWithProgress(id, "f.txt", src, nil)
	d.SetFault(nil)
	mu.Lock()
	defer mu.Unlock()
	in := visible(d)
	files := strings.Count(in, "f.txt=")
	switch {
	case err == nil && in != "f.txt=new":
		return reached, fmt.Errorf("the save worked, and the folder holds %q", in)
	case err != nil && existing && !strings.HasPrefix(in, "f.txt=") && !strings.Contains(in, " f.txt="):
		return reached, fmt.Errorf("no file at the name: %q", in)
	case files > 1 && kind == "drive":
		return reached, fmt.Errorf("two files: %q", in)
	}
	for _, f := range d.In(top) {
		if c := string(f.Content); c != "old" && !strings.HasPrefix(c, "new version") {
			return reached, fmt.Errorf("%s is not whole: %q", f.Name, short(f.Content))
		}
	}
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		return reached, fmt.Errorf("trying again: %w", err)
	}
	if got := visible(d); got != "f.txt=new" {
		return reached, fmt.Errorf("the folder held %q (%v), and after trying again %q", in, err, got)
	}
	if _, err := os.Stat(swapNote(id, "f.txt", src)); err == nil {
		return reached, fmt.Errorf("the note is still there")
	}
	return reached, nil
}

// visible is what the top folder holds, without the count of earlier versions.
func visible(d *fakedrive.Drive) string {
	var out []string
	for _, f := range d.In(top) {
		out = append(out, f.Name+"="+short(f.Content))
	}
	return strings.Join(out, " ")
}

// On a service that deletes the old file, one that someone else changed
// during the upload is not the old file any more.
func TestSaveBesideKeepsWhatOthersSaved(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": besideType})
	was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	d.Meanwhile = func(o fakedrive.Op) {
		if strings.HasPrefix(o.Name, ".driveway-") {
			d.Erase(was)
			d.Add(top, "f.txt", plain, []byte("theirs"), time.Now())
		}
	}
	src := local(t, []byte("new"))
	afWant(t, UploadWithProgress(id, "f.txt", src, nil), "changedthere", "")
	want(t, d, top, "f.txt=theirs")
	// Trying again is the person's choice to replace it.
	d.Meanwhile = nil
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
}

// A save stopped before its file got its name, and a file of the same size put
// there by somebody else since: theirs isn't taken for this save's.
func TestSaveBesideNoteAndAnotherFile(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": besideType})
	was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	src := local(t, []byte("new"))
	d.Add(top, tempName("f.txt", src), plain, []byte("new"), longAgo)
	if err := (&swap{ID: id, P: "f.txt", Temp: tempName("f.txt", src), Before: []string{was}, Old: was, Size: 3}).write(swapNote(id, "f.txt", src)); err != nil {
		t.Fatal(err)
	}
	theirs := d.Add(top, "f.txt", plain, []byte("own"), longAgo.Add(-time.Hour))
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	if got := visible(d); got != "f.txt=own f.txt=new" || d.Get(theirs).Trashed {
		t.Fatalf("the folder holds %q", got)
	}
}

// The new file has another ID since it got its name: it is known by its size,
// and by no longer being at its temporary name.
func TestSaveBesideNewID(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": oddType})
	was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	d.Add(top, "f.txt", plain, []byte("new"), longAgo)
	src := local(t, []byte("new"))
	n := &swap{ID: id, P: "f.txt", Temp: tempName("f.txt", src), Before: []string{was}, Old: was, New: "before the rename", Size: 3}
	if err := n.write(swapNote(id, "f.txt", src)); err != nil {
		t.Fatal(err)
	}
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
}

// A service that gives files no ID: the same local copy sent again, after a
// save that had worked, neither stops nor deletes the file.
func TestSaveBesideNoIDs(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": noIDType})
	d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	src := local(t, []byte("new")) // its time is finer than the service keeps
	for range 3 {
		if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=new")
	}
	// A note that can't tell the two apart deletes neither.
	o := d.In(top)[0]
	same := fmt.Sprintf("%d at %d", len(o.Content), o.Modified.UnixNano())
	n := &swap{ID: id, P: "f.txt", Temp: tempName("f.txt", src), Before: []string{same}, Old: same, New: same, Size: 3}
	if err := n.write(swapNote(id, "f.txt", src)); err != nil {
		t.Fatal(err)
	}
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
}

// restart forgets what only a running Driveway knows, as stopping it does.
func restart() {
	listings.Clear()
	made.Clear()
}

// A save cut off with two files at the name, then a newer save, or a Discard:
// the note is the name's, not the save's.
func TestSaveBesideCutThenNewer(t *testing.T) {
	cut := func(t *testing.T) (*fakedrive.Drive, string, string) {
		d := fakedrive.New()
		id := driveServer(t, d, map[string]string{"type": besideType})
		was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
		d.SetFault(func(o fakedrive.Op) string {
			if o.Kind == "update" && o.ID == was {
				return fakedrive.Broken
			}
			return ""
		})
		src := local(t, []byte("one"))
		if err := UploadWithProgress(id, "f.txt", src, nil); err == nil {
			t.Fatal("the save worked")
		}
		want(t, d, top, "f.txt=old f.txt=one")
		d.SetFault(nil)
		restart()
		return d, id, src
	}
	t.Run("newer", func(t *testing.T) {
		d, id, src := cut(t)
		newer := filepath.Join(filepath.Dir(src), "newer")
		if err := os.WriteFile(newer, []byte("two"), 0o600); err != nil {
			t.Fatal(err)
		}
		if err := UploadWithProgress(id, "f.txt", newer, nil); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=two")
	})
	t.Run("what the note is about can't be cleared away", func(t *testing.T) {
		// As on Mega, whose listing can still show the temporary name when
		// the file has its own.
		d := fakedrive.New()
		id := driveServer(t, d, map[string]string{"type": besideType})
		was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
		src := local(t, []byte("new"))
		temp := d.Add(top, tempName("f.txt", src), plain, []byte("new"), longAgo)
		note := swapNote(id, "f.txt", src)
		if err := (&swap{ID: id, P: "f.txt", Temp: tempName("f.txt", src), Before: []string{was}, Old: was, New: temp, Size: 3}).write(note); err != nil {
			t.Fatal(err)
		}
		d.SetFault(func(o fakedrive.Op) string {
			if o.Kind == "update" && o.ID == temp {
				return fakedrive.Drop
			}
			return ""
		})
		afWant(t, UploadWithProgress(id, "f.txt", src, nil), "network", "")
		if readSwap(note) == nil {
			t.Fatal("the note is gone")
		}
		d.SetFault(nil)
		d.Change(temp, func(f *fakedrive.File) { f.Name = "f.txt" }) // the listing catches up
		if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=new")
	})
	t.Run("a second temporary file was left", func(t *testing.T) {
		d, id, src := cut(t)
		d.Add(top, tempName("f.txt", src), plain, []byte("one"), longAgo)
		if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=one")
	})
	t.Run("discard, stopped before the server is asked, then a newer save", func(t *testing.T) {
		d, id, src := cut(t)
		if err := MarkDiscarded(id, "f.txt", src); err != nil {
			t.Fatal(err)
		}
		d.SetFault(func(o fakedrive.Op) string {
			if o.Kind == "create" {
				return fakedrive.Full
			}
			return ""
		})
		newer := filepath.Join(filepath.Dir(src), "newer")
		if err := os.WriteFile(newer, []byte("two"), 0o600); err != nil {
			t.Fatal(err)
		}
		afWant(t, UploadWithProgress(id, "f.txt", newer, nil), "full", "")
		want(t, d, top, "f.txt=old")
	})
	t.Run("discard", func(t *testing.T) {
		d, id, src := cut(t)
		if err := DiscardSave(id, "f.txt", src); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=old")
	})
	offline := func(t *testing.T) (*fakedrive.Drive, string, string) {
		d, id, src := cut(t)
		d.SetFault(func(fakedrive.Op) string { return fakedrive.Drop })
		if err := DiscardSave(id, "f.txt", src); err == nil {
			t.Fatal("discarded with no connection")
		}
		d.SetFault(nil)
		return d, id, src
	}
	t.Run("discard offline, settled at the next start", func(t *testing.T) {
		d, id, src := offline(t)
		if err := SettleDiscarded(swapNote(id, "f.txt", src)); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=old")
	})
	t.Run("discard offline, then a newer save that fails", func(t *testing.T) {
		d, id, src := offline(t)
		d.SetFault(func(o fakedrive.Op) string {
			if o.Kind == "create" {
				return fakedrive.Full
			}
			return ""
		})
		newer := filepath.Join(filepath.Dir(src), "newer")
		if err := os.WriteFile(newer, []byte("two"), 0o600); err != nil {
			t.Fatal(err)
		}
		afWant(t, UploadWithProgress(id, "f.txt", newer, nil), "full", "")
		want(t, d, top, "f.txt=old")
	})
}

// A save that failed before its file got its name leaves no note that a file of
// the same size, put there since, could be taken for.
func TestSaveBesideStaleNote(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": besideType})
	was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	src := local(t, []byte("new"))
	d.Add(top, tempName("f.txt", src), plain, []byte("new"), longAgo)
	if err := (&swap{ID: id, P: "f.txt", Temp: tempName("f.txt", src), Before: []string{was}, Old: was, Size: 3}).write(swapNote(id, "f.txt", src)); err != nil {
		t.Fatal(err)
	}
	d.SetFault(func(o fakedrive.Op) string {
		if o.Kind == "content" || o.Kind == "create" {
			return fakedrive.Full
		}
		return ""
	})
	afWant(t, UploadWithProgress(id, "f.txt", src, nil), "full", "")
	d.SetFault(nil)
	d.Erase(was)
	d.Add(top, "f.txt", plain, []byte("own"), longAgo)
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
}

// The old file can't be deleted, and rclone doesn't notice; and a rename
// answers with the old file.
func TestSaveBesideOddServices(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": oddType})
	was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	src := local(t, []byte("new"))
	d.SetFault(func(o fakedrive.Op) string {
		if o.Kind == "update" && o.ID == was {
			return fakedrive.Denied
		}
		return ""
	})
	afWant(t, UploadWithProgress(id, "f.txt", src, nil), "samename", "the old f.txt is still there")
	want(t, d, top, "f.txt=old f.txt=new")
	d.SetFault(nil)
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
}

// Just started, with no folder listed yet: the newest of two files is still the
// one that opens, and neither is deleted or renamed by the name.
func TestDriveTwoFilesUnlisted(t *testing.T) {
	both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
		d.Add(top, "f.txt", plain, []byte("older"), longAgo)
		d.Add(top, "f.txt", plain, []byte("newer!"), time.Now().Add(24*time.Hour)) // a wrong clock somewhere
		if got := string(readAll(t, id, "f.txt")); got != "newer!" {
			t.Fatalf("opens as %q", got)
		}
		js, err := Stat(id, "f.txt")
		if err != nil || !strings.Contains(js, `"size":6`) {
			t.Fatal(js, err)
		}
		listings.Delete(id + ":")
		afWant(t, DeleteWithin(id, "f.txt", 0), "samename", "two files")
		listings.Delete(id + ":")
		afWant(t, RenameWithin(id, "f.txt", "g.txt", 0), "samename", "two files")
		listings.Delete(id + ":")
		if err := saveIt(t, id, "f.txt", new); err != nil {
			t.Fatal(err)
		}
		want(t, d, top, "f.txt=older f.txt=new+1")
		if got := short(readAll(t, id, "f.txt")); got != "new" {
			t.Fatalf("opens as %q", got)
		}
	})
}

// Two folders share a name: a save under it could go to either, so it goes to
// neither.
func TestDriveTwoFoldersOfOneName(t *testing.T) {
	both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
		for range 2 {
			f := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
			d.Add(f, "f.txt", plain, []byte("old"), longAgo)
		}
		afWant(t, saveIt(t, id, "d/f.txt", new), "samefolder", "two folders")
		afWant(t, saveIt(t, id, "d/e/new.txt", new), "samefolder", "two folders")
		// Nor is anything deleted, renamed or moved there: which of the two?
		d.Add(top, "g.txt", plain, []byte("old"), longAgo)
		afWant(t, DeleteWithin(id, "d/f.txt", 0), "samefolder", "")
		afWant(t, DeleteWithin(id, "d", 0), "samename", "")
		afWant(t, RenameWithin(id, "d/f.txt", "d/h.txt", 0), "samefolder", "")
		afWant(t, MoveWithin(id, "g.txt", "d/g.txt", 0), "samefolder", "")
		for _, f := range d.In(top)[:2] {
			want(t, d, f.ID, "f.txt=old")
		}
	})
}

// A folder was renamed elsewhere and another made in its place: the save goes
// where its path leads now.
func TestDriveFolderReplaced(t *testing.T) {
	both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
		was := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
		d.Add(was, "f.txt", plain, []byte("old"), longAgo)
		if _, err := List(id, ""); err != nil {
			t.Fatal(err)
		}
		d.Change(was, func(f *fakedrive.File) { f.Name = "e" })
		now := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
		if err := saveIt(t, id, "d/f.txt", new); err != nil {
			t.Fatal(err)
		}
		want(t, d, was, "f.txt=old")
		want(t, d, now, "f.txt=new")
	})
}

// Its folder is put in the trash while the content is on its way.
func TestDriveFolderTrashedMeanwhile(t *testing.T) {
	both(t, func(t *testing.T, d *fakedrive.Drive, id string, new []byte) {
		f := d.Add(top, "d", fakedrive.Folder, nil, longAgo)
		d.Add(f, "f.txt", plain, []byte("old"), longAgo)
		trash := func(fakedrive.Op) { d.Change(f, func(f *fakedrive.File) { f.Trashed = true }) }
		d.Meanwhile = trash
		if err := saveIt(t, id, "d/f.txt", new); err != nil {
			t.Fatal(err)
		}
		// A new file: said, and the copy kept, since it may only be a slow listing.
		d.Change(f, func(f *fakedrive.File) { f.Trashed = true })
		g := d.Add(top, "g", fakedrive.Folder, nil, longAgo)
		d.Meanwhile = func(o fakedrive.Op) {
			if o.Name == "new.txt" {
				d.Change(g, func(f *fakedrive.File) { f.Trashed = true })
			}
		}
		afWant(t, saveIt(t, id, "g/new.txt", new), "changedthere", "")
		in := d.In(top)
		if len(in) != 1 || in[0].ID == f || in[0].Name != "d" {
			t.Fatalf("folders: %+v", in)
		}
		want(t, d, in[0].ID, "f.txt=new")
	})
}

// A file made here a moment ago and put in the trash elsewhere: the save says
// so and keeps its copy, rather than report a file nobody will find.
func TestDriveJustMadeThenTrashed(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, nil)
	if _, err := CreateNew(id, "", "f.txt", false, ""); err != nil {
		t.Fatal(err)
	}
	d.Change(d.In(top)[0].ID, func(f *fakedrive.File) { f.Trashed = true })
	src := local(t, []byte("new"))
	afWant(t, UploadWithProgress(id, "f.txt", src, nil), "changedthere", "")
	restart() // or a minute later
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
}

// A new file whose answer was lost, and which listings don't show yet, isn't
// made twice.
func TestDriveNewFileUnansweredAndUnlisted(t *testing.T) {
	d := fakedrive.New()
	d.Lag = 3
	id := driveServer(t, d, nil)
	d.SetFault(func(o fakedrive.Op) string {
		if o.Kind == "create" {
			return fakedrive.DropLate
		}
		return ""
	})
	src := local(t, []byte("new"))
	afWant(t, UploadWithProgress(id, "f.txt", src, nil), "network", "")
	d.SetFault(nil)
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new+1")
}

// go-mega took a request that never got through for one that was done.
func TestMegaSaysWhenARequestFails(t *testing.T) {
	answers := map[string]roundTrip{
		"no connection": func(*http.Request) (*http.Response, error) { return nil, errors.New("connection refused") },
		"an error": func(*http.Request) (*http.Response, error) {
			return &http.Response{StatusCode: 500, Status: "500", Body: http.NoBody}, nil
		},
	}
	for name, answer := range answers {
		m := mega.New().SetClient(&http.Client{Transport: answer})
		m.SetRetries(1)
		if err := m.Delete(&mega.Node{}, true); err == nil {
			t.Errorf("%s: the delete was reported as done", name)
		}
	}
}

type roundTrip func(*http.Request) (*http.Response, error)

func (r roundTrip) RoundTrip(q *http.Request) (*http.Response, error) { return r(q) }

// A delete whose answer never came may still happen. The new file stays then,
// or nothing would be left at the name; the next try deletes the old one.
func TestSaveBesideDeleteUnanswered(t *testing.T) {
	d := fakedrive.New()
	id := driveServer(t, d, map[string]string{"type": besideType})
	was := d.Add(top, "f.txt", plain, []byte("old"), longAgo)
	d.SetFault(func(o fakedrive.Op) string {
		if o.Kind == "update" && o.ID == was {
			return fakedrive.Drop
		}
		return ""
	})
	src := local(t, []byte("new"))
	afWant(t, UploadWithProgress(id, "f.txt", src, nil), "network", "can't delete the old f.txt")
	want(t, d, top, "f.txt=old f.txt=new")
	d.Erase(was) // it happens after all
	want(t, d, top, "f.txt=new")
	d.SetFault(nil)
	if err := UploadWithProgress(id, "f.txt", src, nil); err != nil {
		t.Fatal(err)
	}
	want(t, d, top, "f.txt=new")
	if n := d.Calls("create"); n != 1 {
		t.Fatalf("the content was sent %d times", n)
	}
}

// Driveway is stopped (killed) at each request of a save; the next start
// sends it again from the same local copy.
func TestDriveSaveKilledAnywhere(t *testing.T) {
	if proxy := os.Getenv("DRIVEWAY_TEST_SAVE_PROXY"); proxy != "" {
		// The process to be killed, or to finish the save.
		addDrive(t, "killed", proxy, map[string]string{"type": os.Getenv("DRIVEWAY_TEST_SAVE_TYPE"),
			"upload_cutoff": "0", "chunk_size": "256Ki"})
		if err := UploadWithProgress("killed", "f.txt", os.Getenv("DRIVEWAY_TEST_SAVE_SRC"), nil); err != nil {
			t.Fatal(err)
		}
		return
	}
	t.Parallel()
	for _, kind := range []string{"drive", besideType} {
		t.Run(kind, func(t *testing.T) {
			t.Parallel()
			for at := 1; ; at++ {
				d := fakedrive.New()
				google := httptest.NewTLSServer(d.Handler())
				proxy := httptest.NewServer(fakedrive.Proxy(google.Listener.Addr().String(), 0, nil))
				d.Add(top, "f.txt", plain, []byte("old"), longAgo)
				src := filepath.Join(t.TempDir(), "copy")
				if err := os.WriteFile(src, []byte("new "+strings.Repeat("version ", 40_000)), 0o600); err != nil {
					t.Fatal(err)
				}
				run := func() *exec.Cmd {
					c := exec.Command(os.Args[0], "-test.run=^TestDriveSaveKilledAnywhere$")
					c.Env = append(os.Environ(), "DRIVEWAY_TEST_SAVE_PROXY="+proxy.URL, "DRIVEWAY_TEST_SAVE_SRC="+src, "DRIVEWAY_TEST_SAVE_TYPE="+kind)
					return c
				}
				first := run()
				var mu sync.Mutex
				n := 0
				d.SetFault(func(fakedrive.Op) string {
					mu.Lock()
					defer mu.Unlock()
					if n++; n == at {
						// Killed with this request done and its answer on the way.
						_ = first.Process.Kill()
						return fakedrive.DropLate
					}
					return ""
				})
				mu.Lock()
				err := first.Start()
				mu.Unlock()
				if err != nil {
					t.Fatal(err)
				}
				err = first.Wait()
				if in := visible(d); !strings.Contains(in, "f.txt=") || kind == "drive" && strings.Count(in, "f.txt=") != 1 {
					t.Fatalf("killed at request %d: the folder holds %q", at, in)
				}
				d.SetFault(nil)
				if out, err := run().CombinedOutput(); err != nil {
					t.Fatalf("killed at request %d, then: %v\n%s", at, err, out)
				}
				if got := visible(d); got != "f.txt=new" {
					t.Fatalf("killed at request %d, then sent again: the folder holds %q", at, got)
				}
				proxy.Close()
				google.Close()
				if err == nil {
					t.Logf("%d requests in a save", at-1)
					return
				}
			}
		})
	}
}

// readAll opens p as an app would and reads it whole.
func readAll(t *testing.T, id, p string) []byte {
	t.Helper()
	r, err := Open(id, p)
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	b, err := r.ReadAt(0, int(r.Size()))
	if err != nil {
		t.Fatal(err)
	}
	return b
}
