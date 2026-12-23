// SPDX-License-Identifier: Apache-2.0

// Package fakedrive is a stand-in for Google Drive's v3 API, for the
// engine's tests and for a debug build on an emulator. rclone's own Drive
// backend talks to it over HTTPS, as it would to Google. Only tests import
// it: nothing here is in the app.
//
// It keeps the rules that make Drive unlike a disk:
//
//   - a file is its ID; any number of files in a folder may share a name, and
//     a rename or a create never looks at what already has the name;
//   - new content for a file takes effect whole, when the upload ends, and
//     the content before it stays as an earlier version;
//   - an upload that never ends changes nothing;
//   - trashing a folder trashes what is in it, and a trashed file can still
//     be written to;
//   - a Google document has no size and no checksum, and is shown to rclone
//     as the Office file it can be exported to;
//   - a listing comes back in no promised order (Newest picks one here), and
//     may miss a file made a moment ago (Lag).
//
// TestDriveRules (engine/drive_rules_test.go) states those rules as checks and
// runs them here; tools/drive-check.sh runs the same checks on a real account.
package fakedrive

import (
	"crypto/md5"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"io"
	"mime"
	"mime/multipart"
	"net/http"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

// Mime types Drive gives its own kinds of item.
const (
	Folder   = "application/vnd.google-apps.folder"
	Shortcut = "application/vnd.google-apps.shortcut"
	Document = "application/vnd.google-apps.document"
	docx     = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
)

// Root is the ID of the top folder.
const Root = "root0"

// File is one item. Its fields are read and written under Drive's lock.
type File struct {
	ID       string
	Name     string
	Mime     string
	Parent   string
	Target   string // the item a shortcut points to
	Trashed  bool
	Modified time.Time
	Content  []byte
	Earlier  [][]byte // the content before each change, oldest first
	hidden   int      // listings left that don't show it yet (Lag)
}

// Op is one request, as SetFault's function sees it.
type Op struct {
	// Kind is "list", "get", "download", "create", "update" (the name, the
	// folder, the trash), "content" (new content for a file), "start" (of an
	// upload in parts), "part" (one of them), "delete" or "about".
	Kind string
	N    int    // which one of its kind this is, from 1
	ID   string // the file it is about, "" for a new one
	Name string // the name it gives a file, or ""
}

// What a fault can have happen to a request.
const (
	Drop     = "drop"     // the connection is cut before anything happens
	DropHalf = "drophalf" // the connection is cut with half the body read
	DropLate = "droplate" // it happens, and the connection is cut before the answer
	Full     = "full"     // Google's answer when the account has no room
	Denied   = "denied"   // Google's answer when the account may not change the file
	Busy     = "busy"     // Google's answer when it is asked too often
	Broken   = "broken"   // Google's answer when something is wrong on its side
)

// Drive is one account.
type Drive struct {
	mu      sync.Mutex
	files   []*File
	next    int
	calls   map[string]int
	uploads map[string]*upload

	// Newest lists the last file made first; otherwise the first made.
	Newest bool
	// Lag is how many listings miss a new file before one shows it.
	Lag int
	// NoRoomForNew refuses new files and takes new content for old ones, as
	// Google does for a service account in a folder shared from a personal Drive.
	NoRoomForNew bool
	fault        func(Op) string // SetFault
	// Meanwhile, when set, runs once a file's new content has been received
	// and before it takes effect: what someone else does during an upload.
	// It runs without the lock, so it may call any method.
	Meanwhile func(Op)
}

// SetFault has fault decide what happens to each request from now on ("" for
// nothing out of the ordinary); nil for none.
func (d *Drive) SetFault(fault func(Op) string) {
	d.mu.Lock()
	defer d.mu.Unlock()
	d.fault = fault
}

// upload is an upload in parts.
type upload struct {
	id   string // the file whose content it replaces, "" for a new file
	meta map[string]any
	mime string
	got  []byte
	want int64
	made string // the file it became, once it has ended
}

// New is an empty account.
func New() *Drive {
	d := &Drive{calls: map[string]int{}, uploads: map[string]*upload{}}
	d.files = []*File{{ID: Root, Name: "My Drive", Mime: Folder}}
	return d
}

// Add puts an item in a folder and returns its ID.
func (d *Drive) Add(parent, name, mimeType string, content []byte, modified time.Time) string {
	d.mu.Lock()
	defer d.mu.Unlock()
	return d.add(&File{Name: name, Mime: mimeType, Parent: parent, Content: content, Modified: modified}).ID
}

// AddShortcut puts a shortcut to target in a folder and returns its ID.
func (d *Drive) AddShortcut(parent, name, target string) string {
	d.mu.Lock()
	defer d.mu.Unlock()
	return d.add(&File{Name: name, Mime: Shortcut, Parent: parent, Target: target, Modified: time.Now()}).ID
}

func (d *Drive) add(f *File) *File {
	d.next++
	f.ID = fmt.Sprintf("id%04d", d.next)
	d.files = append(d.files, f)
	return f
}

// Get is a copy of the item with that ID, or nil.
func (d *Drive) Get(id string) *File {
	d.mu.Lock()
	defer d.mu.Unlock()
	if f := d.find(id); f != nil {
		c := *f
		return &c
	}
	return nil
}

// Change edits the item with that ID in place, as another client would.
func (d *Drive) Change(id string, edit func(*File)) {
	d.mu.Lock()
	defer d.mu.Unlock()
	edit(d.find(id))
}

// SetContent gives a file new content, keeping what it had as an earlier version.
func (d *Drive) SetContent(id string, content []byte, modified time.Time) {
	d.Change(id, func(f *File) { f.replace(content, modified) })
}

func (f *File) replace(content []byte, modified time.Time) {
	f.Earlier = append(f.Earlier, f.Content)
	f.Content = content
	f.Modified = modified
}

// Erase removes the item with that ID for good.
func (d *Drive) Erase(id string) {
	d.mu.Lock()
	defer d.mu.Unlock()
	d.erase(id)
}

func (d *Drive) erase(id string) {
	for i, f := range d.files {
		if f.ID == id {
			d.files = append(d.files[:i], d.files[i+1:]...)
			return
		}
	}
}

// In is a copy of every item in a folder that isn't in the trash, in the
// order they were made.
func (d *Drive) In(parent string) []File {
	d.mu.Lock()
	defer d.mu.Unlock()
	var out []File
	for _, f := range d.files {
		if f.Parent == parent && !d.trashed(f) {
			out = append(out, *f)
		}
	}
	return out
}

// Trash is a copy of every item in the trash.
func (d *Drive) Trash() []File {
	d.mu.Lock()
	defer d.mu.Unlock()
	var out []File
	for _, f := range d.files {
		if d.trashed(f) {
			out = append(out, *f)
		}
	}
	return out
}

// Calls is how many requests of a kind there have been.
func (d *Drive) Calls(kind string) int {
	d.mu.Lock()
	defer d.mu.Unlock()
	return d.calls[kind]
}

func (d *Drive) find(id string) *File {
	if id == "root" {
		id = Root
	}
	for _, f := range d.files {
		if f.ID == id {
			return f
		}
	}
	return nil
}

// trashed: a file in a trashed folder is in the trash too.
func (d *Drive) trashed(f *File) bool {
	for ; f != nil; f = d.find(f.Parent) {
		if f.Trashed {
			return true
		}
	}
	return false
}

// ServeHTTP answers one request to www.googleapis.com or to the address a
// service account key gives for its tokens.
func (d *Drive) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	q := r.URL.Query()
	p := r.URL.Path
	uploading := strings.HasPrefix(p, "/upload/drive/v3/files")
	id := strings.Trim(strings.TrimPrefix(strings.TrimPrefix(p, "/upload"), "/drive/v3/files"), "/")
	switch {
	case p == "/token":
		reply(w, map[string]any{"access_token": "t", "token_type": "Bearer", "expires_in": 3600})
	case p == "/drive/v3/about":
		if d.begin(w, r, Op{Kind: "about"}) {
			reply(w, map[string]any{
				"exportFormats": map[string]any{Document: []string{docx}},
				"importFormats": map[string]any{docx: []string{Document}},
			})
		}
	case p == "/session":
		d.part(w, r, q.Get("upload_id"))
	case uploading && q.Get("uploadType") == "resumable":
		d.start(w, r, id)
	case uploading:
		d.whole(w, r, id)
	case !strings.HasPrefix(p, "/drive/v3/files"):
		http.Error(w, "no such address: "+p, http.StatusNotFound)
	case id == "" && r.Method == http.MethodGet:
		d.list(w, r)
	case id == "" && r.Method == http.MethodPost:
		d.create(w, r)
	case r.Method == http.MethodPatch:
		d.update(w, r, id)
	case r.Method == http.MethodDelete:
		if d.begin(w, r, Op{Kind: "delete", ID: id}) {
			d.Erase(id)
			w.WriteHeader(http.StatusNoContent)
		}
	case strings.Contains(id, "/revisions"):
		d.revisions(w, id)
	case q.Get("alt") == "media":
		d.download(w, r, id)
	default:
		d.get(w, r, id)
	}
}

// begin counts a request and applies the fault to it: false when it was answered
// here. A request to be answered too late goes on as usual; Handler loses its
// answer once the work is done.
func (d *Drive) begin(w http.ResponseWriter, r *http.Request, op Op) bool {
	d.mu.Lock()
	d.calls[op.Kind]++
	op.N = d.calls[op.Kind]
	fault := d.fault
	d.mu.Unlock()
	what := ""
	if fault != nil {
		what = fault(op)
	}
	switch what {
	case Drop:
		cut()
	case DropHalf:
		_, _ = io.CopyN(io.Discard, r.Body, max(r.ContentLength/2, 512))
		cut()
	case DropLate:
		if l, ok := w.(*late); ok {
			l.cut = true
		}
	case Full:
		refuse(w, 403, "storageQuotaExceeded", "The user's Drive storage quota has been exceeded.")
		return false
	case Denied:
		refuse(w, 403, "insufficientFilePermissions", "The user does not have sufficient permissions for this file.")
		return false
	case Broken:
		refuse(w, 500, "backendError", "Internal Error")
		return false
	case Busy:
		refuse(w, 403, "userRateLimitExceeded", "Quota exceeded for quota metric 'Queries' and limit 'Queries per minute per user'.")
		return false
	}
	return true
}

// cut ends the request by closing its connection.
func cut() { panic(http.ErrAbortHandler) }

// late holds an answer back so it can be lost after the work is done.
type late struct {
	http.ResponseWriter
	cut  bool
	code int
	body []byte
}

func (l *late) WriteHeader(code int) { l.code = code }
func (l *late) Write(b []byte) (int, error) {
	l.body = append(l.body, b...)
	return len(b), nil
}

// Handler is d as a handler whose answers can be lost (DropLate).
func (d *Drive) Handler() http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		l := &late{ResponseWriter: w, code: http.StatusOK}
		d.ServeHTTP(l, r)
		if l.cut {
			cut()
		}
		w.WriteHeader(l.code)
		_, _ = w.Write(l.body)
	})
}

func reply(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json; charset=UTF-8")
	_ = json.NewEncoder(w).Encode(v)
}

// refuse answers as Google does: its words, and a reason in one word.
func refuse(w http.ResponseWriter, code int, reason, message string) {
	w.Header().Set("Content-Type", "application/json; charset=UTF-8")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(map[string]any{"error": map[string]any{
		"code": code, "message": message,
		"errors": []any{map[string]any{"domain": "global", "reason": reason, "message": message}},
	}})
}

func missing(w http.ResponseWriter, id string) {
	refuse(w, 404, "notFound", "File not found: "+id+".")
}

// resource is an item as the API describes it. Caller holds the lock.
func (d *Drive) resource(f *File) map[string]any {
	out := map[string]any{
		"id": f.ID, "name": f.Name, "mimeType": f.Mime, "trashed": d.trashed(f),
		"modifiedTime": f.Modified.UTC().Format("2006-01-02T15:04:05.000Z"),
		"createdTime":  f.Modified.UTC().Format("2006-01-02T15:04:05.000Z"),
	}
	if f.Parent != "" {
		out["parents"] = []string{f.Parent}
	}
	switch {
	case f.Mime == Shortcut:
		details := map[string]any{"targetId": f.Target}
		if t := d.find(f.Target); t != nil {
			details["targetMimeType"] = t.Mime
		}
		out["shortcutDetails"] = details
	case f.Mime == Document:
		out["exportLinks"] = map[string]string{docx: "https://docs.google.com/export?id=" + f.ID}
	case !strings.HasPrefix(f.Mime, "application/vnd.google-apps."):
		sum := md5.Sum(f.Content)
		out["md5Checksum"] = hex.EncodeToString(sum[:])
		out["size"] = strconv.Itoa(len(f.Content))
	}
	return out
}

func (d *Drive) get(w http.ResponseWriter, r *http.Request, id string) {
	if !d.begin(w, r, Op{Kind: "get", ID: id}) {
		return
	}
	d.mu.Lock()
	defer d.mu.Unlock()
	f := d.find(id)
	if f == nil {
		missing(w, id)
		return
	}
	reply(w, d.resource(f))
}

func (d *Drive) download(w http.ResponseWriter, r *http.Request, id string) {
	if !d.begin(w, r, Op{Kind: "download", ID: id}) {
		return
	}
	d.mu.Lock()
	f := d.find(id)
	var content []byte
	if f != nil {
		content = f.Content
	}
	d.mu.Unlock()
	if f == nil {
		missing(w, id)
		return
	}
	http.ServeContent(w, r, "", time.Time{}, strings.NewReader(string(content)))
}

// revisions lists a file's versions, or gives the content of one: the path is
// ID/revisions or ID/revisions/N, the oldest version being 0.
func (d *Drive) revisions(w http.ResponseWriter, path string) {
	id, rest, _ := strings.Cut(path, "/revisions")
	d.mu.Lock()
	defer d.mu.Unlock()
	f := d.find(id)
	if f == nil {
		missing(w, id)
		return
	}
	all := append(append([][]byte{}, f.Earlier...), f.Content)
	if rest == "" {
		list := []any{}
		for i := range all {
			list = append(list, map[string]any{"id": strconv.Itoa(i)})
		}
		reply(w, map[string]any{"revisions": list})
		return
	}
	n, err := strconv.Atoi(strings.Trim(rest, "/"))
	if err != nil || n < 0 || n >= len(all) {
		missing(w, path)
		return
	}
	_, _ = w.Write(all[n])
}

func (d *Drive) list(w http.ResponseWriter, r *http.Request) {
	if !d.begin(w, r, Op{Kind: "list"}) {
		return
	}
	match, err := parseQuery(r.URL.Query().Get("q"))
	if err != nil {
		refuse(w, 400, "invalid", err.Error())
		return
	}
	d.mu.Lock()
	defer d.mu.Unlock()
	var hits []*File
	for _, f := range d.files {
		if f.ID == Root || !match(d, f) {
			continue
		}
		if f.hidden > 0 {
			f.hidden--
			continue
		}
		hits = append(hits, f)
	}
	if d.Newest {
		for i, j := 0, len(hits)-1; i < j; i, j = i+1, j-1 {
			hits[i], hits[j] = hits[j], hits[i]
		}
	}
	size, _ := strconv.Atoi(r.URL.Query().Get("pageSize"))
	if size <= 0 {
		size = 100
	}
	from, _ := strconv.Atoi(r.URL.Query().Get("pageToken"))
	out := map[string]any{"incompleteSearch": false}
	items := []any{}
	for i := from; i < len(hits); i++ {
		if i == from+size {
			out["nextPageToken"] = strconv.Itoa(i)
			break
		}
		items = append(items, d.resource(hits[i]))
	}
	out["files"] = items
	reply(w, out)
}

// create makes an item with no content: a folder, or a shortcut.
func (d *Drive) create(w http.ResponseWriter, r *http.Request) {
	var meta map[string]any
	if json.NewDecoder(r.Body).Decode(&meta) != nil {
		refuse(w, 400, "parseError", "Parse Error")
		return
	}
	if !d.begin(w, r, Op{Kind: "create", Name: text(meta, "name")}) {
		return
	}
	d.finish(w, "", meta, "", nil)
}

func text(m map[string]any, k string) string {
	s, _ := m[k].(string)
	return s
}

// update changes an item's name, folder, time or place in the trash.
func (d *Drive) update(w http.ResponseWriter, r *http.Request, id string) {
	var meta map[string]any
	if json.NewDecoder(r.Body).Decode(&meta) != nil {
		refuse(w, 400, "parseError", "Parse Error")
		return
	}
	if !d.begin(w, r, Op{Kind: "update", ID: id, Name: text(meta, "name")}) {
		return
	}
	d.mu.Lock()
	defer d.mu.Unlock()
	f := d.find(id)
	if f == nil {
		missing(w, id)
		return
	}
	f.describe(meta)
	if to := r.URL.Query().Get("addParents"); to != "" {
		f.Parent = to
	}
	reply(w, d.resource(f))
}

// describe applies what a request says about an item.
func (f *File) describe(meta map[string]any) {
	if n := text(meta, "name"); n != "" {
		f.Name = n
	}
	if m := text(meta, "mimeType"); m != "" {
		f.Mime = m
	}
	if t, ok := meta["trashed"].(bool); ok {
		f.Trashed = t
	}
	if t, err := time.Parse(time.RFC3339Nano, text(meta, "modifiedTime")); err == nil {
		f.Modified = t
	}
}

// whole is an upload in one request: what the file is, then its content.
func (d *Drive) whole(w http.ResponseWriter, r *http.Request, id string) {
	_, params, err := mime.ParseMediaType(r.Header.Get("Content-Type"))
	if err != nil {
		refuse(w, 400, "badRequest", "not multipart")
		return
	}
	kind := "content"
	if id == "" {
		kind = "create"
	}
	mr := multipart.NewReader(r.Body, params["boundary"])
	var meta map[string]any
	part, err := mr.NextPart()
	if err != nil || json.NewDecoder(part).Decode(&meta) != nil {
		cut() // the connection ended first
	}
	if !d.begin(w, r, Op{Kind: kind, ID: id, Name: text(meta, "name")}) {
		return
	}
	part, err = mr.NextPart()
	if err != nil {
		cut()
	}
	content, err := io.ReadAll(part)
	if err != nil {
		cut() // the content never ended: nothing is stored
	}
	if _, err := mr.NextPart(); err != io.EOF {
		cut()
	}
	d.finish(w, id, meta, part.Header.Get("Content-Type"), content)
}

// start opens an upload in parts.
func (d *Drive) start(w http.ResponseWriter, r *http.Request, id string) {
	var meta map[string]any
	if json.NewDecoder(r.Body).Decode(&meta) != nil {
		refuse(w, 400, "parseError", "Parse Error")
		return
	}
	if !d.begin(w, r, Op{Kind: "start", ID: id, Name: text(meta, "name")}) {
		return
	}
	d.mu.Lock()
	defer d.mu.Unlock()
	if id != "" && d.find(id) == nil {
		missing(w, id)
		return
	}
	if id == "" && d.NoRoomForNew {
		noRoom(w)
		return
	}
	want, _ := strconv.ParseInt(r.Header.Get("X-Upload-Content-Length"), 10, 64)
	key := fmt.Sprintf("u%d", len(d.uploads)+1)
	d.uploads[key] = &upload{id: id, meta: meta, mime: r.Header.Get("X-Upload-Content-Type"), want: want}
	w.Header().Set("Location", "https://www.googleapis.com/session?upload_id="+key)
}

// part takes the next part of an upload; the last one makes it take effect.
func (d *Drive) part(w http.ResponseWriter, r *http.Request, key string) {
	d.mu.Lock()
	u := d.uploads[key]
	d.mu.Unlock()
	if u == nil {
		missing(w, key)
		return
	}
	if !d.begin(w, r, Op{Kind: "part", ID: u.id, Name: text(u.meta, "name")}) {
		return
	}
	b, err := io.ReadAll(r.Body)
	if err != nil {
		cut()
	}
	var from, to, total int64
	if _, err := fmt.Sscanf(r.Header.Get("Content-Range"), "bytes %d-%d/%d", &from, &to, &total); err != nil {
		refuse(w, 400, "badRequest", "no Content-Range")
		return
	}
	d.mu.Lock()
	if f := d.find(u.made); u.made != "" && f != nil {
		// It ended before, and that answer was lost: the same answer again.
		reply(w, d.resource(f))
		d.mu.Unlock()
		return
	}
	if from <= int64(len(u.got)) { // a part sent again replaces itself
		u.got = append(u.got[:from:from], b...)
	}
	done := int64(len(u.got)) == u.want
	got := len(u.got)
	d.mu.Unlock()
	if !done {
		w.Header().Set("Range", fmt.Sprintf("bytes=0-%d", got-1))
		w.WriteHeader(308)
		return
	}
	made := d.finish(w, u.id, u.meta, u.mime, u.got)
	d.mu.Lock()
	u.made = made
	d.mu.Unlock()
}

func noRoom(w http.ResponseWriter) {
	refuse(w, 403, "storageQuotaExceeded", "Service Accounts do not have storage quota. Leverage shared drives, or use OAuth delegation instead.")
}

// finish makes an upload take effect, all at once, and returns the file's ID
// ("" if it was refused).
func (d *Drive) finish(w http.ResponseWriter, id string, meta map[string]any, mimeType string, content []byte) string {
	if d.Meanwhile != nil {
		d.Meanwhile(Op{ID: id, Name: text(meta, "name")})
	}
	d.mu.Lock()
	defer d.mu.Unlock()
	var f *File
	if id == "" {
		if d.NoRoomForNew && text(meta, "mimeType") != Folder {
			noRoom(w)
			return ""
		}
		f = d.add(&File{Mime: mimeType, Parent: Root, Modified: time.Now(), Content: content, hidden: d.Lag})
		if ps, _ := meta["parents"].([]any); len(ps) > 0 {
			f.Parent, _ = ps[0].(string)
			if f.Parent == "root" {
				f.Parent = Root
			}
		}
		if t, _ := meta["shortcutDetails"].(map[string]any); t != nil {
			f.Target = text(t, "targetId")
		}
	} else {
		if f = d.find(id); f == nil {
			missing(w, id)
			return ""
		}
		f.replace(content, time.Now())
	}
	f.describe(meta)
	reply(w, d.resource(f))
	return f.ID
}

// Names is the names in a folder, trash left out, sorted.
func (d *Drive) Names(parent string) []string {
	out := []string{}
	for _, f := range d.In(parent) {
		out = append(out, f.Name)
	}
	sort.Strings(out)
	return out
}
