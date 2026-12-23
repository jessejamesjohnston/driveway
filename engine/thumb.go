// SPDX-License-Identifier: Apache-2.0

package engine

// The start of a file, for a picture's thumbnail.

import (
	"context"
	"io"

	"github.com/rclone/rclone/fs"
)

// Head returns the first n bytes of the file p, or all of it if it is shorter,
// asking the server for no more than that. It ends within budgetMs.
func Head(id, p string, n, budgetMs int64) (_ []byte, err error) {
	defer scrub(&err)
	f, c, done, err := beginWithin(id, budgetMs)
	if err != nil {
		return nil, err
	}
	defer done()
	f = forHeads(c, id, f)
	o, err := objectAt(c, f, id, clean(p))
	if err != nil {
		return nil, classify(err)
	}
	rc, err := o.Open(c, &fs.RangeOption{Start: 0, End: n - 1})
	if err != nil {
		return nil, classify(err)
	}
	defer rc.Close()
	// A service without ranges sends it all: stop reading at n.
	b, err := io.ReadAll(io.LimitReader(rc, n))
	return b, classify(err)
}

// heads is, per SFTP server, its connection for Head (dropRemote closes it
// with the server's own). Guarded by mu.
var heads = map[string]fs.Fs{}

// forHeads is the connection to read a file's start on: f, except on SFTP. There
// rclone asks for 2 MB of a file ahead of what is read, so a hundred photos'
// thumbnails would take 200 MB. A second connection reads one piece at a time.
func forHeads(c context.Context, id string, f fs.Fs) fs.Fs {
	if t, _ := store.GetValue(id, "type"); t != "sftp" {
		return f
	}
	mu.Lock()
	h, ok := heads[id]
	gen := gens[id]
	mu.Unlock()
	if ok {
		return h
	}
	got := make(chan fs.Fs, 1)
	go func() {
		if h, err := fs.NewFs(settingsContext(id), id+",disable_concurrent_reads=true:"); err == nil {
			got <- h
		} else {
			got <- nil
		}
	}()
	select {
	case h = <-got:
	case <-c.Done():
		go func() {
			if late := <-got; late != nil {
				shutdown(late)
			}
		}()
	}
	if h == nil {
		return f // which says what is wrong, if it still is
	}
	mu.Lock()
	defer mu.Unlock()
	if other, ok := heads[id]; ok || gens[id] != gen {
		shutdown(h)
		if ok {
			return other
		}
		return f
	}
	heads[id] = h
	return h
}
