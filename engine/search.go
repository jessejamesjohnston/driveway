// SPDX-License-Identifier: Apache-2.0

package engine

// Finding files by name: few services can search, so Driveway looks through
// the folders itself, the top ones first, and stops at a limit.

import (
	"context"
	"encoding/json"
	"path"
	"strings"
	"sync"
	"time"

	"github.com/rclone/rclone/fs"
	"golang.org/x/text/unicode/norm"
)

// How far a search goes. (Variables so a test can use small ones.)
var (
	searchFolders = 3000
	searchHits    = 500
	searchTime    = time.Minute
)

// searchers is how many folders are listed at once.
const searchers = 4

// found is one file or folder whose name matched; Path is from the folder the
// search started in.
type found struct {
	entry
	Path string `json:"path"`
}

// Search is one search on its way. Hits come in as they are found.
type Search struct {
	stop context.CancelFunc

	mu      sync.Mutex
	hits    []found
	queue   []string // folders to look in, relative to where the search started
	looked  int
	busy    int
	ended   bool // no further folder is looked in
	limited bool // something was left out
	err     error
	more    *sync.Cond
}

// NewSearch starts looking in dir, and in every folder under it, for names
// that hold query, whatever their case.
func NewSearch(id, dir, query string) (_ *Search, err error) {
	defer scrub(&err)
	f, err := remote(ctx(), id)
	if err != nil {
		return nil, err
	}
	c, stop := context.WithTimeout(ctx(), searchTime)
	s := &Search{stop: stop, queue: []string{""}}
	s.more = sync.NewCond(&s.mu)
	context.AfterFunc(c, func() {
		s.mu.Lock()
		defer s.mu.Unlock()
		s.more.Broadcast()
	})
	query = fold(query)
	var all sync.WaitGroup
	for range searchers {
		all.Add(1)
		go func() {
			defer all.Done()
			for {
				at, ok := s.next(c)
				if !ok {
					return
				}
				es, err := f.List(c, path.Join(clean(dir), at))
				if err == nil {
					noteRepeats(f, id, path.Join(clean(dir), at), es)
				}
				s.add(at, query, es, err)
			}
		}()
	}
	go func() {
		all.Wait()
		stop()
	}()
	return s, nil
}

// fold is a name as it is compared: one case, and one way of writing accents
// (a Mac's file names split them).
func fold(s string) string { return strings.ToLower(norm.NFC.String(s)) }

// next is a folder to look in, once there is one; false when the search is over.
func (s *Search) next(c context.Context) (string, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	for len(s.queue) == 0 && s.busy > 0 && c.Err() == nil {
		s.more.Wait()
	}
	if len(s.queue) == 0 {
		return "", false
	}
	if c.Err() != nil || s.looked >= searchFolders || len(s.hits) >= searchHits {
		s.ended, s.limited = true, true
		return "", false
	}
	at := s.queue[0]
	s.queue = s.queue[1:]
	s.looked++
	s.busy++
	return at, true
}

// add takes in one folder's listing.
func (s *Search) add(at, query string, es fs.DirEntries, err error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	s.busy--
	defer s.more.Broadcast()
	if err != nil {
		// A folder this account can't open is passed over; the first one is
		// the whole search.
		err = classify(err)
		if at == "" {
			s.err = err
		}
		if k := err.Error(); !strings.HasPrefix(k, "[denied]") && !strings.HasPrefix(k, "[notfound]") {
			s.limited = true // what it holds isn't known
		}
		return
	}
	for _, e := range es {
		out := toEntry(e)
		p := path.Join(at, out.Name)
		if strings.HasPrefix(out.Name, ".driveway-") && !strings.HasPrefix(out.Name, ".driveway-old-") {
			continue
		}
		if strings.Contains(fold(out.Name), query) {
			if len(s.hits) < searchHits {
				s.hits = append(s.hits, found{out, p})
			} else {
				s.limited = true
			}
		}
		if out.Dir && !passedOver(out.Name) {
			s.queue = append(s.queue, p)
		}
	}
}

// passedOver: hidden folders, and those where a server keeps its own copies of
// what is elsewhere (thumbnails, snapshots, the recycle bin).
func passedOver(folder string) bool {
	switch folder {
	case "@eaDir", "#recycle", "#snapshot", "$RECYCLE.BIN", "System Volume Information":
		return true
	}
	return strings.HasPrefix(folder, ".")
}

// Results is what was found so far, as JSON: {"hits": [...], "done": true when
// the search is over, "limited": true if it stopped before it saw everything}.
func (s *Search) Results() (_ string, err error) {
	defer scrub(&err)
	s.mu.Lock()
	defer s.mu.Unlock()
	if s.err != nil {
		return "", s.err
	}
	over := s.busy == 0 && (len(s.queue) == 0 || s.ended)
	b, _ := json.Marshal(map[string]any{"hits": append([]found{}, s.hits...), "done": over, "limited": s.limited})
	return string(b), nil
}

// Stop ends the search; what was found stays.
func (s *Search) Stop() { s.stop() }
