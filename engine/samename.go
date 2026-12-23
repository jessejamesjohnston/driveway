// SPDX-License-Identifier: Apache-2.0

package engine

// Services where two files in a folder can share a name (Google Drive, Mega
// and a few more). A rename there never replaces anything, so the usual save
// (a temporary name renamed over the file) would leave the old file and the
// new one side by side. Saves on them are here, and so is which file a name
// means when a folder already holds two.
//
// Google Drive takes new content for a file it has: the file keeps its ID,
// its links and its sharing, the content before it stays in its version
// history, and an upload that doesn't finish changes nothing (saveInPlace).
// rclone's update for the others uploads a second file and deletes the first,
// or deletes first and then uploads, so for them the steps are taken here,
// one at a time, with a note of how far they got (saveBeside).

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"github.com/rclone/rclone/fs"
)

// inPlace is the services that swap a file's content whole when an upload
// ends (read in rclone's code; its backends don't say).
var inPlace = map[string]bool{"drive": true}

// saving holds one lock per file being saved on these services, so that two
// saves can't both find the name free and each make a file.
var saving sync.Map // "id:path" -> chan struct{}, full while a save has it

// lockSave waits for the lock on p, no longer than c allows.
func lockSave(c context.Context, id, p string) (unlock func(), err error) {
	l, _ := saving.LoadOrStore(id+":"+p, make(chan struct{}, 1))
	lock := l.(chan struct{})
	select {
	case lock <- struct{}{}:
		return func() { <-lock }, nil
	case <-c.Done():
		return nil, tag("network", fmt.Errorf("another save of %s took too long: %w", p, c.Err()))
	}
}

// saveWhereNamesRepeat puts s at its place on a service where names repeat.
func saveWhereNamesRepeat(c context.Context, f fs.Fs, s *save) error {
	unlock, err := lockSave(c, s.id, s.p)
	if err != nil {
		return err
	}
	defer unlock()
	if t, _ := store.GetValue(s.id, "type"); inPlace[t] {
		return saveInPlace(c, f, s)
	}
	return saveBeside(c, f, s)
}

// saveInPlace gives the file at s.p new content, or makes it.
//
// Until the upload ends the file is as it was, and after it the content before
// is in the file's version history, including what someone else saved during
// the upload. When the answer is lost, saving again gives the same file the
// same content. It reports success only once the file is seen at s.p.
func saveInPlace(c context.Context, f fs.Fs, s *save) error {
	for try := 1; ; try++ {
		if err := findFolder(c, f, s.id, s.p); err != nil {
			return err
		}
		files, err := named(c, f, s.id, s.p)
		if err != nil {
			return err
		}
		o, err := toSaveOver(files)
		if err != nil {
			return err
		}
		listed := o != nil
		if !listed {
			if o, err = justMade(c, f, s.id, s.p); err != nil {
				return err
			}
		}
		if o != nil && s.fresh {
			return tag("exists", fmt.Errorf("%s already exists", s.p))
		}
		body, err := s.content()
		if err != nil {
			return err
		}
		if o == nil {
			o, err := f.Features().PutUnchecked(c, body, s.info(f, s.p))
			if err != nil {
				if err = classify(err); isNetwork(err) {
					noteMade(s.id, s.p, nil) // perhaps
				}
				return err
			}
			if err := sizeCheck(o, s.size); err != nil {
				removeTemp(o)
				return err
			}
			noteMade(s.id, s.p, o)
			// An empty new document is there for the save that follows. Anything
			// else has to be seen: its folder can have gone to the trash.
			if s.fresh || seen(c, f, s.id, s.p, o, true) {
				return nil
			}
			return tag("changedthere", fmt.Errorf("%s isn't in its folder after the upload", s.p))
		}
		s.mtime = lastOf(files, o, s.mtime)
		err = o.Update(c, body, s.info(f, s.p))
		switch {
		case err != nil && isGone(err) && try == 1:
			// Deleted for good since it was listed: look again.
			forgetMade(s.id, s.p)
			continue
		case err != nil:
			return classify(err)
		}
		if err := sizeCheck(o, s.size); err != nil {
			return err
		}
		if seen(c, f, s.id, s.p, o, !listed) {
			return nil
		}
		// Moved, renamed or put in the trash while the content was on its way,
		// so the save went there with it. It has to be at s.p too. A file made
		// here a moment ago may only be missing from listings that lag, and a
		// second one would then be one too many: the person decides.
		if !listed || try == 2 {
			return tag("changedthere", fmt.Errorf("%s was moved or deleted on the server during the upload", s.p))
		}
	}
}

// seen reports whether o is at p now, or, for a file made a moment ago, within
// the time a listing may take to show it.
func seen(c context.Context, f fs.Fs, id, p string, o fs.Object, new bool) bool {
	look := func() bool { return stillAt(c, f, id, p, o) }
	return look() || new && seenWithin(c, look)
}

// lagStep and lagSteps are how often and how many times a file that listings
// may not show yet is looked for. (Variables so a test needn't wait.)
var lagStep, lagSteps = 2 * time.Second, 5

// seenWithin asks look until it says yes, for as long as a listing may lag.
func seenWithin(c context.Context, look func() bool) bool {
	for range lagSteps {
		select {
		case <-time.After(lagStep):
		case <-c.Done():
			return false
		}
		if look() {
			return true
		}
	}
	return false
}

// lastOf is the time to give o so that it is the last changed of files: the
// others stay, and it has to be the one that opens (newest).
func lastOf(files []fs.Object, o fs.Object, t time.Time) time.Time {
	// To the second: a service may keep less of a time than it was given.
	if other := newest(files, o); other != nil && !other.ModTime(ctx()).Before(t.Truncate(time.Second)) {
		return other.ModTime(ctx()).Add(time.Second)
	}
	return t
}

// saveBeside uploads the new file under a temporary name, gives it the old
// one's name, and only then deletes the old one, so there is a whole file at
// s.p throughout. Between the last two steps there are two. A note on the
// device (swap), written before them, says which is which, so that the next
// save of s.p finishes the job, even after Driveway was stopped: a save cut off
// there and tried again uploads nothing.
func saveBeside(c context.Context, f fs.Fs, s *save) error {
	if err := findFolder(c, f, s.id, s.p); err != nil {
		return err
	}
	files, err := named(c, f, s.id, s.p)
	if err != nil {
		return err
	}
	if s.fresh && len(files) > 0 {
		return tag("exists", fmt.Errorf("%s already exists", s.p))
	}
	if n := readSwap(s.note); n != nil {
		done, err := n.settle(c, f, files, s.note)
		if err != nil || done && n.Temp == s.tmp {
			return err
		}
		// That was an earlier save, or this one before its file had the name.
		if files, err = named(c, f, s.id, s.p); err != nil {
			return err
		}
	}
	old, err := toSaveOver(files)
	if err != nil {
		return err
	}
	// Later than every file there, old included: on Uloz.to, which gives no IDs,
	// the time is what tells the new file from the old one.
	s.mtime = lastOf(files, nil, s.mtime)
	o, err := putTemp(c, f, s)
	if err != nil {
		return err
	}
	// Only the file this save set out to replace is deleted: one changed, or
	// made, since the upload began holds somebody else's save.
	now, err := named(c, f, s.id, s.p)
	if err == nil && !sameFile(old, now) {
		err = tag("changedthere", fmt.Errorf("%s changed on the server during the upload", s.p))
		if s.fresh {
			err = tag("exists", fmt.Errorf("%s already exists", s.p))
		}
	}
	n := &swap{ID: s.id, P: s.p, Temp: s.tmp, New: identity(o), Size: s.size}
	for _, o := range now {
		n.Before = append(n.Before, identity(o))
	}
	if err == nil && old != nil {
		n.Old = identity(old)
		if n.New == n.Old {
			err = tag("other", fmt.Errorf("can't tell the new %s from the old one", s.p))
		} else {
			err = n.write(s.note)
		}
	}
	if err != nil {
		removeTemp(o)
		return err
	}
	landed, err := f.Features().Move(c, o, s.p)
	if err != nil {
		// It may have happened, with only the answer lost.
		after, lerr := named(c, f, s.id, s.p)
		if lerr == nil {
			landed, lerr = n.landed(c, f, after)
		}
		if lerr != nil {
			return classify(err) // the note has it for the next try
		}
		if landed == nil {
			// Mega's listing can be behind: only a file that is gone for sure
			// can't turn up at s.p later.
			if removeTemp(o) {
				forgetSwap(s.note)
			}
			return classify(err)
		}
	}
	if landed == nil || contains(n.Before, identity(landed)) {
		// rclone looks a file moved on put.io up by its name, which can find
		// the old one.
		landed = o
	}
	return n.finish(c, f, s.note, landed, old)
}

// settle ends a swap that was cut off, given the files called n.P now: done if
// its new file has the name for good. A save the person gave up is taken back
// instead, and one that never got the name is cleared away.
func (n *swap) settle(c context.Context, f fs.Fs, files []fs.Object, note string) (done bool, _ error) {
	landed, err := n.landed(c, f, files)
	if err != nil {
		return false, err
	}
	temp, err := named(c, f, n.ID, n.Temp)
	if err != nil {
		return false, err
	}
	if landed != nil {
		for _, o := range temp {
			removeTemp(o) // a second upload's, of the same save
		}
	}
	old := find(files, n.Old)
	switch {
	case landed == nil:
		for _, o := range temp {
			// Mega's listing can be behind: until this is gone for sure, it
			// may have the name already.
			if err := o.Remove(c); err != nil && !isGone(err) {
				return false, classify(fmt.Errorf("can't clear away an earlier save of %s: %w", n.P, err))
			}
		}
	case !n.Discarded:
		err := n.finish(c, f, note, landed, old)
		return err == nil, err
	case old != nil: // else the new file is all there is, and stays
		if err := landed.Remove(c); err != nil && !isGone(err) {
			return false, classify(err)
		}
	}
	forgetSwap(note)
	return false, nil
}

// finish deletes old (nil if there is none) now that the new file has the name.
// If the service refuses, the new file goes instead and the save fails with the
// server as it was. Without a clear answer old may be gone, or may yet go, so
// the new file stays, and so does the note for the next try.
func (n *swap) finish(c context.Context, f fs.Fs, note string, landed, old fs.Object) error {
	if old == nil {
		forgetSwap(note)
		return nil
	}
	var lost error // the last look had no answer
	gone := func() bool {
		var files []fs.Object
		files, lost = named(c, f, n.ID, n.P)
		return lost == nil && find(files, n.Old) == nil
	}
	err := old.Remove(c)
	switch {
	case err != nil && isGone(err):
	case err != nil && strings.HasPrefix(classify(err).Error(), "[denied]"):
		if !gone() && lost == nil && removeTemp(landed) {
			forgetSwap(note)
		}
		return classify(err)
	case err != nil:
		return classify(fmt.Errorf("can't delete the old %s: %w", n.P, err))
	case !gone() && !seenWithin(c, gone):
		if lost != nil {
			return lost
		}
		// 1Fichier can refuse and rclone not notice.
		return tag("samename", fmt.Errorf("the old %s is still there beside the new one", n.P))
	}
	forgetSwap(note)
	return nil
}

// MarkDiscarded notes that the person gave up the save whose local copy is src,
// so that the next save of p doesn't finish it. It asks the server nothing:
// DiscardSave does the rest.
func MarkDiscarded(id, p, src string) (err error) {
	defer scrub(&err)
	p = clean(p)
	note := swapNote(id, p, src)
	if readSwap(note) == nil {
		return nil
	}
	c, cancel := context.WithTimeout(ctx(), 200*time.Millisecond)
	defer cancel()
	unlock, err := lockSave(c, id, p)
	if err != nil {
		return err // a newer save is at it now
	}
	defer unlock()
	n := readSwap(note)
	if n == nil || n.Discarded || n.Temp != tempName(p, src) {
		return nil
	}
	n.Discarded = true
	return n.write(note)
}

// DiscardSave takes a save the person gave up back off the server, if it was
// cut off with two files at p (saveBeside): the new one goes. src is the save's
// local copy. If the server can't be reached, the note says so to the next save
// of p and to SettleDiscarded.
func DiscardSave(id, p, src string) (err error) {
	defer scrub(&err)
	p = clean(p)
	note := swapNote(id, p, src)
	if readSwap(note) == nil {
		return nil
	}
	return settleDiscarded(id, p, note, tempName(p, src))
}

// SettleDiscarded takes back a discarded save that couldn't be when it was
// discarded. note is the path of a note in the app's uploads folder.
func SettleDiscarded(note string) (err error) {
	defer scrub(&err)
	n := readSwap(note)
	if n == nil || !n.Discarded {
		return nil
	}
	return settleDiscarded(n.ID, n.P, note, n.Temp)
}

func settleDiscarded(id, p, note, temp string) error {
	c, cancel := context.WithTimeout(ctx(), callLimit)
	defer cancel()
	unlock, err := lockSave(c, id, p)
	if err != nil {
		return err
	}
	defer unlock()
	n := readSwap(note)
	if n == nil || n.Temp != temp {
		return nil // a newer save settled it
	}
	if !n.Discarded {
		n.Discarded = true
		if err := n.write(note); err != nil {
			return err
		}
	}
	f, err := remote(c, id)
	if err != nil {
		return err
	}
	if err := findFolder(c, f, id, p); err != nil {
		return err
	}
	files, err := named(c, f, id, p)
	if err == nil {
		_, err = n.settle(c, f, files, note)
	}
	return err
}

// swapNote is where saveBeside notes a swap at p: beside the save's local copy
// src, but named after p, since the save that finishes it can be a newer one.
func swapNote(id, p, src string) string {
	sum := sha1.Sum([]byte(id + ":" + p))
	return filepath.Join(filepath.Dir(src), "swap-"+hex.EncodeToString(sum[:])+".json")
}

// swap is the note saveBeside keeps while two files have the name.
type swap struct {
	ID     string   `json:"id"`     // the server
	P      string   `json:"p"`      // the name
	Temp   string   `json:"temp"`   // where the new file was before, which tells one save from another
	Before []string `json:"before"` // the files that had the name before the new one
	Old    string   `json:"old"`    // the one of them to delete
	New    string   `json:"new"`    // the new file
	Size   int64    `json:"size"`   // of the new file
	// Discarded: the person gave the save up, so the new file is the one to go.
	Discarded bool `json:"discarded,omitempty"`
}

// newIDs is the services where a file's ID (its address, on 1Fichier) can
// change with its name.
var newIDs = map[string]bool{"fichier": true}

// landed is the new file among files, those called n.P, or nil. It is known by
// its ID; or, where that can change with the name, by this: it didn't have the
// name before, has the new size, and is not at its temporary name any more.
// (A new ID alone could be a file someone else made there since.)
func (n *swap) landed(c context.Context, f fs.Fs, files []fs.Object) (fs.Object, error) {
	if n.New == n.Old {
		return nil, nil // nothing to tell them by: neither is to be deleted
	}
	if o := find(files, n.New); o != nil {
		return o, nil
	}
	if t, _ := store.GetValue(n.ID, "type"); !newIDs[t] {
		return nil, nil
	}
	for _, o := range files {
		if o.Size() == n.Size && !contains(n.Before, identity(o)) {
			temp, err := named(c, f, n.ID, n.Temp)
			if err != nil || len(temp) > 0 {
				return nil, err
			}
			return o, nil
		}
	}
	return nil, nil
}

func contains(ids []string, id string) bool {
	for _, i := range ids {
		if i == id {
			return true
		}
	}
	return false
}

func readSwap(note string) *swap {
	var n swap
	if b, err := os.ReadFile(note); err != nil || json.Unmarshal(b, &n) != nil {
		return nil
	}
	return &n
}

// write keeps the note on the device, whole and there for good before it returns.
func (n *swap) write(note string) error {
	if note == "" {
		return nil
	}
	b, _ := json.Marshal(n)
	w, err := os.Create(note + ".tmp")
	if err == nil {
		_, err = w.Write(b)
		err = errors.Join(err, w.Sync(), w.Close())
	}
	if err == nil {
		err = os.Rename(note+".tmp", note)
	}
	return tag("other", err)
}

func forgetSwap(note string) {
	if note != "" {
		_ = os.Remove(note)
	}
}

// Which file a name means.

// findFolder has rclone find p's folder anew. It remembers folders by ID, and
// one renamed, thrown away or made again elsewhere since would take the save
// with it, unseen. It refuses if two folders share a name on the way: which of
// them rclone picks is chance, and the save could land in, or over, a file the
// person never opened.
func findFolder(c context.Context, f fs.Fs, id, p string) error {
	if flush := f.Features().DirCacheFlush; flush != nil {
		flush()
	}
	return oneFolder(c, f, id, p, 0)
}

// oneFolder refuses if two folders share a name on the way to p. Listings
// made within trust are taken at their word.
func oneFolder(c context.Context, f fs.Fs, id, p string, trust time.Duration) error {
	dir := parent(p)
	if dir == "" {
		return nil
	}
	in := ""
	for _, name := range strings.Split(dir, "/") {
		d := path.Join(in, name)
		if trust > 0 && knownSingle(id, d, trust) {
			in = d
			continue
		}
		es, err := f.List(c, in)
		if errors.Is(err, fs.ErrorDirNotFound) {
			return nil // nothing there yet
		}
		if err != nil {
			return classify(err)
		}
		noteRepeats(f, id, in, es)
		n := 0
		for _, e := range es {
			if _, ok := e.(fs.Directory); ok && e.Remote() == d {
				n++
			}
		}
		if n > 1 {
			return tag("samefolder", fmt.Errorf("two folders are called %s", d))
		}
		in = d
	}
	return nil
}

// named lists the files called p: usually none or one. A folder that isn't
// there holds none. It fails if p is a folder and no file.
func named(c context.Context, f fs.Fs, id, p string) ([]fs.Object, error) {
	es, err := f.List(c, parent(p))
	if errors.Is(err, fs.ErrorDirNotFound) {
		return nil, nil
	}
	if err != nil {
		return nil, classify(err)
	}
	noteRepeats(f, id, parent(p), es)
	var files []fs.Object
	folder := false
	for _, e := range es {
		if e.Remote() != p {
			continue
		}
		if o, ok := e.(fs.Object); ok {
			files = append(files, o)
		} else {
			folder = true
		}
	}
	if folder && len(files) == 0 {
		return nil, tag("exists", fmt.Errorf("%s is a folder", p))
	}
	return files, nil
}

// newest is the file last changed, leaving out except (nil for none). Files
// that can't be saved over count only when there are no others. Every read and
// every save goes through this order, so that what was saved is what opens.
func newest(files []fs.Object, except fs.Object) fs.Object {
	var best fs.Object
	for _, o := range files {
		if o == except {
			continue
		}
		if best == nil || before(best, o) {
			best = o
		}
	}
	return best
}

func before(a, b fs.Object) bool {
	if x, y := cantSaveOver(a) == nil, cantSaveOver(b) == nil; x != y {
		return y
	}
	if x, y := a.ModTime(ctx()), b.ModTime(ctx()); !x.Equal(y) {
		return x.Before(y)
	}
	return identity(a) < identity(b)
}

// toSaveOver is the one of files a save replaces, nil if there are none.
func toSaveOver(files []fs.Object) (fs.Object, error) {
	o := newest(files, nil)
	if o == nil {
		return nil, nil
	}
	return o, cantSaveOver(o)
}

// cantSaveOver says why a file on one of these services can't take a save,
// or is nil. A Google document could only be replaced by an Office file, and
// its comments and history would go. rclone saves over a shortcut by deleting
// it and making a separate file.
func cantSaveOver(o fs.Object) error {
	if o.Size() < 0 {
		return tag("nosave", errors.New("the service makes this file when it's downloaded"))
	}
	if i, ok := o.(fs.IDer); ok && strings.Contains(i.ID(), "\t") {
		return tag("shortcut", errors.New("this is a shortcut to a file kept somewhere else"))
	}
	return nil
}

// identity is the service's own ID for the file, or for a service that has
// none to give, what sets it apart from a file of the same name.
func identity(o fs.Object) string {
	if i, ok := o.(fs.IDer); ok && i.ID() != "" {
		return i.ID()
	}
	return fmt.Sprintf("%d at %d", o.Size(), o.ModTime(ctx()).UnixNano())
}

func find(files []fs.Object, id string) fs.Object {
	for _, o := range files {
		if identity(o) == id {
			return o
		}
	}
	return nil
}

// sameFile reports whether old, nil for none, is still what now holds, unchanged.
func sameFile(old fs.Object, now []fs.Object) bool {
	if old == nil {
		return len(now) == 0
	}
	o := find(now, identity(old))
	return o != nil && o.Size() == old.Size() && o.ModTime(ctx()).Equal(old.ModTime(ctx()))
}

// stillAt reports whether o is one of the files called p. An answer that
// can't be had counts as yes: the save itself was answered.
func stillAt(c context.Context, f fs.Fs, id, p string, o fs.Object) bool {
	now, err := f.NewObject(c, p)
	if err == nil && identity(now) == identity(o) {
		return true
	}
	files, err := named(c, f, id, p)
	return err != nil || find(files, identity(o)) != nil
}

// isGone reports whether err says the file is no longer there.
func isGone(err error) bool {
	return strings.HasPrefix(classify(err).Error(), "[notfound]")
}

// listing is what a folder's last listing showed about its names.
type listing struct {
	at    time.Time
	twice map[string]bool // files, or folders, that shared one
}

var listings sync.Map // "id:folder" -> listing

// How long a listing's word that a name is one file's is taken: by a read
// (without it, opening each of a folder's photos would list the folder) and by
// a rename or delete, which Files makes from a listing it just showed.
const (
	readTrust   = 5 * time.Minute
	changeTrust = time.Minute
)

// knownSingle reports whether p's folder was listed within trust, and held no
// two of that name.
func knownSingle(id, p string, trust time.Duration) bool {
	l, ok := listings.Load(id + ":" + parent(p))
	return ok && time.Since(l.(listing).at) <= trust && !l.(listing).twice[p]
}

// noteRepeats remembers which names repeat in a folder just listed, on a
// service where they can.
func noteRepeats(f fs.Fs, id, dir string, es fs.DirEntries) {
	if !f.Features().DuplicateFiles {
		return
	}
	seen := map[string]bool{}
	l := listing{at: time.Now(), twice: map[string]bool{}}
	for _, e := range es {
		if seen[e.Remote()] {
			l.twice[e.Remote()] = true
		}
		seen[e.Remote()] = true
	}
	listings.Store(id+":"+dir, l)
}

// repeated reports whether p's folder was last seen holding two of that name.
func repeated(id, p string) bool {
	l, ok := listings.Load(id + ":" + parent(p))
	return ok && l.(listing).twice[p]
}

// newestAt is the last changed file called p, from a listing made now.
func newestAt(c context.Context, f fs.Fs, id, p string) (fs.Object, error) {
	files, err := named(c, f, id, p)
	if err != nil {
		return nil, err
	}
	if o := newest(files, nil); o != nil {
		return o, nil
	}
	return nil, fs.ErrorObjectNotFound
}

// objectAt is the file at p: the newest, where names can repeat and this one
// does. (Asked for one by name, a service picks any.)
func objectAt(c context.Context, f fs.Fs, id, p string) (fs.Object, error) {
	if f.Features().DuplicateFiles && !knownSingle(id, p, readTrust) {
		return newestAt(c, f, id, p)
	}
	return f.NewObject(c, p)
}

// oneFile refuses to rename, move or delete p where its name, or a folder's on
// the way to it, repeats: Files says which name, and only the person knows
// which file.
func oneFile(c context.Context, f fs.Fs, id, p string) error {
	if !f.Features().DuplicateFiles {
		return nil
	}
	if err := oneFolder(c, f, id, p, changeTrust); err != nil {
		return err
	}
	if knownSingle(id, p, changeTrust) {
		return nil
	}
	if _, err := named(c, f, id, p); err != nil && !strings.HasPrefix(err.Error(), "[exists]") {
		return err
	}
	if repeated(id, p) {
		return tag("samename", fmt.Errorf("two files are called %s", p))
	}
	return nil
}

// madeFile is a file saveInPlace made, and when; o is nil if the answer was
// lost, so that it may have been made.
type madeFile struct {
	o  fs.Object
	at time.Time
}

// made is the files made a moment ago ("id:path"). An app that asks for a new
// document writes it seconds later, and a listing that doesn't show it yet
// must not make that a second file.
var made sync.Map

const madeFor = time.Minute

func noteMade(id, p string, o fs.Object) {
	made.Range(func(k, m any) bool {
		if time.Since(m.(madeFile).at) > madeFor {
			made.Delete(k)
		}
		return true
	})
	made.Store(id+":"+p, madeFile{o, time.Now()})
}

// justMade is the file made at p within madeFor, or nil. One that may have been
// made is waited for.
func justMade(c context.Context, f fs.Fs, id, p string) (fs.Object, error) {
	m, ok := made.Load(id + ":" + p)
	if !ok || time.Since(m.(madeFile).at) > madeFor {
		return nil, nil
	}
	o := m.(madeFile).o
	if o != nil {
		return o, nil
	}
	var err error
	seenWithin(c, func() bool {
		o, err = newestAt(c, f, id, p)
		if errors.Is(err, fs.ErrorObjectNotFound) {
			err = nil
		}
		return err != nil || o != nil
	})
	if err == nil {
		made.Delete(id + ":" + p)
	}
	return o, err
}

// forgetMade: p, or the folder p, was deleted, moved or renamed.
func forgetMade(id, p string) {
	made.Range(func(k, _ any) bool {
		if k == id+":"+p || strings.HasPrefix(k.(string), id+":"+p+"/") {
			made.Delete(k)
		}
		return true
	})
}

// forgetNames: the server id's settings changed, and it may be another account.
func forgetNames(id string) {
	made.Range(func(k, _ any) bool {
		if strings.HasPrefix(k.(string), id+":") {
			made.Delete(k)
		}
		return true
	})
	listings.Range(func(k, _ any) bool {
		if strings.HasPrefix(k.(string), id+":") {
			listings.Delete(k)
		}
		return true
	})
}
