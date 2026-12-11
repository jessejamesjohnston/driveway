// SPDX-License-Identifier: Apache-2.0

package engine

import (
	"bytes"
	"context"
	"fmt"
	"io"
	"path"
	"regexp"
	"sort"
	"sync"
	"testing"
	"time"

	"github.com/rclone/rclone/fs"
	"github.com/rclone/rclone/fs/config/configmap"
	"github.com/rclone/rclone/fs/hash"
)

// A service that keeps files by id, so two can share a name, and whose
// rename never looks at what the new name already holds (Google Drive works
// this way). In memory, with hooks that fail an operation before it runs, or
// after it ran (the operation happened, only its answer failed).

type dupFile struct {
	id      int
	name    string // the whole path
	content []byte
}

// dupStore is one test's server: its files in the order they were made.
type dupStore struct {
	mu    sync.Mutex
	next  int
	files []*dupFile
	calls map[string]int
	// pre and post get the operation ("newobject", "put", "move", "remove"),
	// that operation's call number from 1, and the name it is about.
	pre, post func(op string, n int, name string) error
}

// begin counts the call and returns its number, and pre's error if it fails it.
func (s *dupStore) begin(op, name string) (int, error) {
	s.mu.Lock()
	s.calls[op]++
	n := s.calls[op]
	s.mu.Unlock()
	if s.pre != nil {
		return n, s.pre(op, n, name)
	}
	return n, nil
}

func (s *dupStore) end(op string, n int, name string) error {
	if s.post != nil {
		return s.post(op, n, name)
	}
	return nil
}

func (s *dupStore) count(op string) int {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.calls[op]
}

// add puts a file straight on the server.
func (s *dupStore) add(name, content string) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.next++
	s.files = append(s.files, &dupFile{id: s.next, name: name, content: []byte(content)})
}

var dupRandomPart = regexp.MustCompile(`\.driveway-(old-)?[0-9a-f]{8}-`)

// left is every file on the server as "name=content", sorted, with the
// random part of a temporary name written as *.
func (s *dupStore) left() []string {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := []string{}
	for _, f := range s.files {
		out = append(out, dupRandomPart.ReplaceAllString(f.name, ".driveway-$1*-")+"="+string(f.content))
	}
	sort.Strings(out)
	return out
}

var dupKnobs sync.Map // remote id -> *dupStore

func init() {
	fs.Register(&fs.RegInfo{
		Name:        "adup",
		Description: "A test server where two files can share a name",
		Hide:        true,
		NewFs: func(ctx context.Context, name, root string, m configmap.Mapper) (fs.Fs, error) {
			knob, _ := m.Get("knob")
			v, ok := dupKnobs.Load(knob)
			if !ok {
				return nil, fmt.Errorf("no test server %q", knob)
			}
			return &dupFs{s: v.(*dupStore)}, nil
		},
		Options: []fs.Option{{Name: "knob", Help: "Which test's files."}},
	})
}

type dupFs struct{ s *dupStore }

func (f *dupFs) Name() string             { return "adup" }
func (f *dupFs) Root() string             { return "" }
func (f *dupFs) String() string           { return "adup" }
func (f *dupFs) Precision() time.Duration { return time.Second }
func (f *dupFs) Hashes() hash.Set         { return hash.Set(hash.None) }

func (f *dupFs) Features() *fs.Features {
	return &fs.Features{DuplicateFiles: true, Move: f.move}
}

func (f *dupFs) obj(d *dupFile) *dupObj {
	return &dupObj{f: f, id: d.id, name: d.name, size: int64(len(d.content))}
}

func (f *dupFs) List(ctx context.Context, dir string) (fs.DirEntries, error) {
	f.s.mu.Lock()
	defer f.s.mu.Unlock()
	var out fs.DirEntries
	for _, d := range f.s.files {
		if parent(d.name) == dir {
			out = append(out, f.obj(d))
		}
	}
	return out, nil
}

// NewObject finds the oldest file of that name.
func (f *dupFs) NewObject(ctx context.Context, remote string) (fs.Object, error) {
	n, err := f.s.begin("newobject", remote)
	if err != nil {
		return nil, err
	}
	f.s.mu.Lock()
	var found *dupObj
	for _, d := range f.s.files {
		if d.name == remote {
			found = f.obj(d)
			break
		}
	}
	f.s.mu.Unlock()
	if found == nil {
		return nil, fs.ErrorObjectNotFound
	}
	if err := f.s.end("newobject", n, remote); err != nil {
		return nil, err
	}
	return found, nil
}

func (f *dupFs) Put(ctx context.Context, in io.Reader, src fs.ObjectInfo, options ...fs.OpenOption) (fs.Object, error) {
	n, err := f.s.begin("put", src.Remote())
	if err != nil {
		return nil, err
	}
	b, err := io.ReadAll(in)
	if err != nil {
		return nil, err
	}
	f.s.mu.Lock()
	f.s.next++
	d := &dupFile{id: f.s.next, name: src.Remote(), content: b}
	f.s.files = append(f.s.files, d)
	o := f.obj(d)
	f.s.mu.Unlock()
	if err := f.s.end("put", n, src.Remote()); err != nil {
		return o, err
	}
	return o, nil
}

func (f *dupFs) Mkdir(ctx context.Context, dir string) error { return nil }
func (f *dupFs) Rmdir(ctx context.Context, dir string) error { return nil }

// move renames the file src stands for, whatever the new name already holds.
func (f *dupFs) move(ctx context.Context, src fs.Object, remote string) (fs.Object, error) {
	so, ok := src.(*dupObj)
	if !ok {
		return nil, fs.ErrorCantMove
	}
	n, err := f.s.begin("move", remote)
	if err != nil {
		return nil, err
	}
	f.s.mu.Lock()
	var moved *dupObj
	for _, d := range f.s.files {
		if d.id == so.id {
			d.name = remote
			moved = f.obj(d)
		}
	}
	f.s.mu.Unlock()
	if moved == nil {
		return nil, fs.ErrorObjectNotFound
	}
	if err := f.s.end("move", n, remote); err != nil {
		return nil, err
	}
	return moved, nil
}

// dupObj stands for one file by its id: it is still that file after a rename.
type dupObj struct {
	f    *dupFs
	id   int
	name string
	size int64
}

func (o *dupObj) Fs() fs.Info                           { return o.f }
func (o *dupObj) Remote() string                        { return o.name }
func (o *dupObj) String() string                        { return o.name }
func (o *dupObj) ModTime(ctx context.Context) time.Time { return time.Unix(1, 0) }
func (o *dupObj) Size() int64                           { return o.size }
func (o *dupObj) Storable() bool                        { return true }

func (o *dupObj) Hash(ctx context.Context, ty hash.Type) (string, error) {
	return "", hash.ErrUnsupported
}

func (o *dupObj) SetModTime(ctx context.Context, t time.Time) error {
	return fs.ErrorCantSetModTime
}

func (o *dupObj) Open(ctx context.Context, options ...fs.OpenOption) (io.ReadCloser, error) {
	o.f.s.mu.Lock()
	defer o.f.s.mu.Unlock()
	for _, d := range o.f.s.files {
		if d.id == o.id {
			return io.NopCloser(bytes.NewReader(d.content)), nil
		}
	}
	return nil, fs.ErrorObjectNotFound
}

func (o *dupObj) Update(ctx context.Context, in io.Reader, src fs.ObjectInfo, options ...fs.OpenOption) error {
	return fs.ErrorNotImplemented
}

func (o *dupObj) Remove(ctx context.Context) error {
	n, err := o.f.s.begin("remove", o.name)
	if err != nil {
		return err
	}
	o.f.s.mu.Lock()
	gone := false
	for i, d := range o.f.s.files {
		if d.id == o.id {
			o.f.s.files = append(o.f.s.files[:i], o.f.s.files[i+1:]...)
			gone = true
			break
		}
	}
	o.f.s.mu.Unlock()
	if !gone {
		return fs.ErrorObjectNotFound
	}
	return o.f.s.end("remove", n, o.name)
}

// dupServer adds such a server for one test and returns its id.
func dupServer(t *testing.T) (string, *dupStore) {
	t.Helper()
	id := "a-dup-" + token()
	s := &dupStore{calls: map[string]int{}}
	dupKnobs.Store(id, s)
	if err := SetRemote(id, "adup", `{"knob":"`+id+`"}`); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		RemoveRemote(id)
		dupKnobs.Delete(id)
	})
	return id, s
}

// On a service where two files can share a name, a save over a file leaves
// one file of that name: the old one is moved aside first. Whatever fails,
// the old file is still on the server: at its name, or under the
// ".driveway-old-" name it was moved aside to.
func TestSaveWhereNamesRepeat(t *testing.T) {
	const p = "d/f.txt"
	const aside = "d/.driveway-old-*-f.txt"
	denied := afErr("permission denied")
	on := func(op string, n int, err error) func(string, int, string) error {
		return func(gotOp string, gotN int, _ string) error {
			if gotOp == op && gotN == n {
				return err
			}
			return nil
		}
	}
	for _, c := range []struct {
		name      string
		existing  bool
		pre, post func(op string, n int, name string) error
		kind, msg string // "" for success
		left      []string
	}{
		{"over a file", true, nil, nil, "", "", []string{p + "=new version"}},
		{"a new file", false, nil, nil, "", "", []string{p + "=new version"}},
		{"can't tell whether the name is taken", true, func(op string, _ int, name string) error {
			if op == "newobject" && name == p {
				return afErr("500 internal error")
			}
			return nil
		}, nil, "other", "can't replace d/f.txt", []string{p + "=old"}},
		{"the old file can't be moved aside", true, on("move", 1, denied), nil,
			"denied", "can't replace d/f.txt", []string{p + "=old"}},
		{"the old file was moved aside, the answer lost", true, nil, on("move", 1, denied),
			"denied", "can't replace d/f.txt", []string{aside + "=old"}},
		{"the new file can't be put in place", true, on("move", 2, denied), nil,
			"denied", "permission denied", []string{p + "=old"}},
		{"the new file was put in place, the answer lost", true, nil, on("move", 2, denied),
			"denied", "permission denied", []string{p + "=old"}},
		{"nor can the old file be put back", true, func(op string, n int, _ string) error {
			if op == "move" && n >= 2 {
				return denied
			}
			return nil
		}, nil, "keptold", "couldn't put the old file back: it is d/.driveway-old-", []string{aside + "=old"}},
		{"the old file's aside copy can't be removed", true, on("remove", 1, denied), nil,
			"", "", []string{aside + "=old", p + "=new version"}},
	} {
		t.Run(c.name, func(t *testing.T) {
			id, s := dupServer(t)
			if c.existing {
				s.add(p, "old")
			}
			s.pre, s.post = c.pre, c.post
			err := UploadWithProgress(id, p, local(t, []byte("new version")), nil)
			if c.kind == "" {
				if err != nil {
					t.Fatal(err)
				}
			} else {
				afWant(t, err, c.kind, c.msg)
			}
			if got := s.left(); fmt.Sprint(got) != fmt.Sprint(c.left) {
				t.Fatalf("left on the server: %q, want %q", got, c.left)
			}
			if !c.existing && s.count("move") != 1 {
				t.Fatalf("%d renames for a new file, want 1", s.count("move"))
			}
		})
	}
}

// The double itself lets two files share a name, as the service does: a
// plain rename onto a taken name leaves both.
func TestDoubleLetsNamesRepeat(t *testing.T) {
	_, s := dupServer(t)
	f := &dupFs{s: s}
	s.add("a.txt", "one")
	s.add("b.txt", "two")
	o, err := f.NewObject(context.Background(), "b.txt")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := f.Features().Move(context.Background(), o, "a.txt"); err != nil {
		t.Fatal(err)
	}
	if got := fmt.Sprint(s.left()); got != "[a.txt=one a.txt=two]" {
		t.Fatalf("after the rename: %s", got)
	}
	if path.Base(o.Remote()) != "b.txt" {
		t.Fatalf("the handle's name changed: %s", o.Remote())
	}
}
