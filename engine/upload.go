// SPDX-License-Identifier: Apache-2.0

package engine

// Saving a file whole or not at all: upload beside the original, check, rename over it.

import (
	"bytes"
	"context"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path"
	"strings"
	"time"

	"github.com/rclone/rclone/fs"
	"github.com/rclone/rclone/fs/object"
)

// Progress hears how far an upload has got.
type Progress interface {
	Update(done, total int64)
}

// counter reports bytes read to a Progress, at most a few times a second.
type counter struct {
	io.Reader
	prog  Progress
	done  int64
	total int64
	last  time.Time
}

func (c *counter) Read(b []byte) (int, error) {
	n, err := c.Reader.Read(b)
	c.done += int64(n)
	if c.prog != nil && (time.Since(c.last) > 250*time.Millisecond || err == io.EOF) {
		c.last = time.Now()
		c.prog.Update(c.done, c.total)
	}
	return n, err
}

// Seek starts the count again with the content (an upload sent twice).
func (c *counter) Seek(offset int64, whence int) (int64, error) {
	n, err := c.Reader.(io.Seeker).Seek(offset, whence)
	c.done = n
	return n, err
}

// UploadWithProgress writes the local file src to p on the server, without
// ever leaving p half-written: it uploads to a temporary name beside p, checks
// the size, then renames it over p. If anything fails, p is as it was.
// (Services where two files can share a name have their own way: samename.go.)
// Progress is reported to prog (which may be nil).
func UploadWithProgress(id, p, src string, prog Progress) (err error) {
	defer scrub(&err)
	in, err := os.Open(src)
	if err != nil {
		return tag("other", err)
	}
	defer in.Close()
	st, err := in.Stat()
	if err != nil {
		return tag("other", err)
	}
	// The temporary name comes from the local copy: a save resumed after
	// Driveway was stopped writes over its own unfinished temporary file
	// instead of leaving it.
	return upload(ctx(), &save{id: id, p: clean(p), tmp: tempName(clean(p), src), note: swapNote(id, clean(p), src),
		body: &counter{Reader: in, prog: prog, total: st.Size()}, size: st.Size(), mtime: st.ModTime()})
}

// createLimit bounds CreateNew's work once connected (looking for a free
// name, checking it, making the file), inside the call's own limit.
const createLimit = 15 * time.Second

// CreateNew makes an empty file, or a folder, called name in the folder dir
// (a save dialog's new document, Files' new folder) and returns the name it
// used: name itself, or "name (1).ext" and so on when that is taken, as
// Android's own providers do. taken is a JSON array of names the app knows
// are in dir from a listing it just made, or "" to list dir here. Every
// step, connecting included, shares one deadline. A name that turns out to
// be taken after all (the listing was out of date) is never written over:
// dir is listed again and another name picked.
func CreateNew(id, dir, name string, folder bool, taken string) (_ string, err error) {
	defer scrub(&err)
	f, call, done, err := begin(id)
	if err != nil {
		return "", err
	}
	defer done()
	c, cancel := context.WithTimeout(call, createLimit)
	defer cancel()
	dir = clean(dir)
	names := map[string]bool{}
	list := taken == ""
	if !list {
		var known []string
		if err := json.Unmarshal([]byte(taken), &known); err != nil {
			list = true
		}
		for _, n := range known {
			names[n] = true
		}
	}
	for attempt := 0; attempt < 2; attempt++ {
		if list {
			es, err := f.List(c, dir)
			if err != nil {
				return "", classify(err)
			}
			for _, e := range es {
				names[path.Base(e.Remote())] = true
			}
		}
		pick := freeName(names, name)
		p := path.Join(dir, pick)
		err := free(c, f, p)
		if err == nil {
			if folder {
				return pick, classify(f.Mkdir(c, p))
			}
			err = upload(c, &save{id: id, p: p, tmp: tempName(p, "create:"+p), body: bytes.NewReader(nil), mtime: time.Now(), fresh: true})
			if err == nil {
				return pick, nil
			}
		}
		if !strings.HasPrefix(err.Error(), "[exists]") {
			return "", err
		}
		names[pick] = true
		list = true
	}
	return "", tag("exists", fmt.Errorf("%s already exists", name))
}

// freeName is name, or "name (n).ext" with the lowest n not in taken.
func freeName(taken map[string]bool, name string) string {
	if !taken[name] {
		return name
	}
	base, ext := name, ""
	if i := strings.LastIndex(name, "."); i > 0 {
		base, ext = name[:i], name[i:]
	}
	for n := 1; ; n++ {
		if c := fmt.Sprintf("%s (%d)%s", base, n, ext); !taken[c] {
			return c
		}
	}
}

// tempName is the name beside p an upload to it goes to first, made from key
// (the same key, the same temporary name).
func tempName(p, key string) string {
	sum := sha1.Sum([]byte(key))
	return path.Join(parent(p), ".driveway-"+hex.EncodeToString(sum[:4])+"-"+capName(path.Base(p)))
}

// save is one file on its way to a server.
type save struct {
	id    string // the server
	p     string // where the file goes
	tmp   string // the temporary name beside p
	body  io.ReadSeeker
	size  int64
	mtime time.Time
	note  string // a local file for saveBeside's note, "" to keep none
	fresh bool   // a new document: never to be written over anything at p
}

// info describes the save's content to rclone, to be stored under name.
func (s *save) info(f fs.Fs, name string) fs.ObjectInfo {
	return object.NewStaticObjectInfo(name, s.mtime, s.size, true, nil, f)
}

// content is the save's content from its start. A local copy that ends early
// fails the upload instead of being stored short.
func (s *save) content() (io.Reader, error) {
	if _, err := s.body.Seek(0, io.SeekStart); err != nil {
		return nil, tag("other", err)
	}
	return &whole{r: s.body, left: s.size}, nil
}

// whole reads left bytes from r, and fails if r ends before that.
type whole struct {
	r    io.Reader
	left int64
}

func (w *whole) Read(b []byte) (int, error) {
	n, err := w.r.Read(b)
	w.left -= int64(n)
	if err == io.EOF && w.left > 0 {
		err = fmt.Errorf("the copy on this device ended %d bytes early", w.left)
	}
	return n, err
}

// upload puts s at its place on the server.
func upload(c context.Context, s *save) error {
	f, err := remote(c, s.id)
	if err != nil {
		return err
	}
	if f.Features().DuplicateFiles {
		return saveWhereNamesRepeat(c, f, s)
	}
	if f.Features().Move == nil {
		// No rename on this service (object stores): a single upload
		// replaces the object whole, or not at all.
		body, err := s.content()
		if err != nil {
			return err
		}
		o, err := f.Put(c, body, s.info(f, s.p))
		if err != nil {
			return classify(err)
		}
		return sizeCheck(o, s.size)
	}
	o, err := putTemp(c, f, s)
	if err != nil {
		return err
	}
	if err := replace(c, f, o, s.p); err != nil {
		removeTemp(o)
		return err
	}
	return nil
}

// putTemp uploads s under its temporary name and checks its size; nothing is
// left there if that fails.
func putTemp(c context.Context, f fs.Fs, s *save) (fs.Object, error) {
	body, err := s.content()
	if err != nil {
		return nil, err
	}
	o, err := f.Put(c, body, s.info(f, s.tmp))
	// Tidying up after a failure is best effort and short, and has its own
	// limit: a create whose upload ran out of time still removes what it
	// left, up to tidyLimit past the call's end.
	tidy, tidyCancel := context.WithTimeout(context.Background(), tidyLimit)
	defer tidyCancel()
	if err != nil {
		if o != nil {
			_ = o.Remove(tidy)
		} else if old, nerr := f.NewObject(tidy, s.tmp); nerr == nil {
			_ = old.Remove(tidy)
		}
		// A failed upload can leave the server holding the deleted temporary
		// file open (rclone's SFTP keeps the handle), so its space isn't freed
		// until the connection closes: close them.
		reset(s.id)
		return nil, classify(err)
	}
	if err := sizeCheck(o, s.size); err != nil {
		_ = o.Remove(tidy)
		return nil, err
	}
	return o, nil
}

// removeTemp removes an upload that isn't going to its place after all.
// It reports whether the file is gone.
func removeTemp(o fs.Object) bool {
	tidy, cancel := context.WithTimeout(context.Background(), tidyLimit)
	defer cancel()
	err := o.Remove(tidy)
	return err == nil || isGone(err)
}

// tidyLimit bounds removing a failed upload's temporary file, or a failed
// server copy's partial one (sftpCopy).
const tidyLimit = 4 * time.Second

// replace renames tmp over p. Most services replace p in one step; for those
// that refuse while p exists, p is moved aside first and put back on failure.
func replace(c context.Context, f fs.Fs, tmp fs.Object, p string) error {
	move := f.Features().Move
	if _, err := move(c, tmp, p); err == nil {
		return nil
	} else if isNetwork(err) {
		return classify(err)
	}
	// The rename may have landed and only its answer failed: then the
	// temporary name is gone and p has the new size.
	if _, terr := f.NewObject(c, tmp.Remote()); errors.Is(terr, fs.ErrorObjectNotFound) {
		if now, perr := f.NewObject(c, p); perr == nil && now.Size() == tmp.Size() {
			return nil
		}
	}
	old, err := f.NewObject(c, p)
	if err != nil {
		return classify(fmt.Errorf("can't put the new file in place: %w", err))
	}
	aside := path.Join(parent(p), ".driveway-old-"+token()+"-"+capName(path.Base(p)))
	moved, err := move(c, old, aside)
	if err != nil {
		return classify(fmt.Errorf("can't replace %s: %w", p, err))
	}
	if _, err := move(c, tmp, p); err != nil {
		if _, rerr := move(c, moved, p); rerr != nil {
			return tag("keptold", fmt.Errorf("couldn't replace %s, and couldn't put the old file back: it is %s", p, aside))
		}
		return classify(err)
	}
	_ = moved.Remove(ctx())
	return nil
}

func sizeCheck(o fs.Object, want int64) error {
	if got := o.Size(); got >= 0 && got != want {
		return tag("short", fmt.Errorf("the server stored %d bytes of %d", got, want))
	}
	return nil
}
