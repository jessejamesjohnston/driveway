// SPDX-License-Identifier: Apache-2.0

package engine

// Short forms of the engine's calls, for the checks. The calls the app makes
// take a progress listener or what is left of Files' wait, which most checks
// have no use for.

// Upload is UploadWithProgress with no one listening.
func Upload(id, p, src string) error { return UploadWithProgress(id, p, src, nil) }

// Delete is DeleteWithin with the usual limit.
func Delete(id, p string) error { return DeleteWithin(id, p, 0) }

// Move is MoveWithin with the usual limit.
func Move(id, from, to string) error { return MoveWithin(id, from, to, 0) }

// Rename is RenameWithin with the usual limit.
func Rename(id, from, to string) error { return RenameWithin(id, from, to, 0) }

// Mkdir makes the folder p and any missing parents, to set a check up. (The
// app makes a folder with CreateNew, which picks a free name.)
func Mkdir(id, p string) (err error) {
	defer scrub(&err)
	f, c, done, err := begin(id)
	if err != nil {
		return err
	}
	defer done()
	w, cancel := op(c)
	defer cancel()
	return classify(f.Mkdir(w, clean(p)))
}

// Copy copies the file from to to on the server itself, under exactly that
// name. (The app copies with CopyNew, which picks a free name and then copies
// the same way.) It fails with [unsupported] when the service can't.
func Copy(id, from, to string) (err error) {
	defer scrub(&err)
	f, call, done, err := begin(id)
	if err != nil {
		return err
	}
	defer done()
	return copyTo(call, f, id, clean(from), clean(to))
}
