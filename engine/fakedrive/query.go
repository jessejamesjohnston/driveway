// SPDX-License-Identifier: Apache-2.0

package fakedrive

// Drive's search language, as far as rclone and Driveway use it:
//
//	trashed=false and ('ID' in parents) and (name='a.txt' or name='a')
//	mimeType!='…'   name contains '…'   fullText contains '…'

import (
	"fmt"
	"strings"
)

type matcher func(d *Drive, f *File) bool

// parseQuery reads a query into a test for one item; "" matches everything.
func parseQuery(q string) (matcher, error) {
	p := &parser{rest: q}
	if p.peek() == "" {
		return func(*Drive, *File) bool { return true }, nil
	}
	m, err := p.either()
	if err == nil && p.peek() != "" {
		err = fmt.Errorf("Invalid Value: left over %q in %q", p.rest, q)
	}
	return m, err
}

type parser struct{ rest string }

// token takes the next word, mark or 'quoted text' (returned with its first quote).
func (p *parser) token() string {
	t := p.peek()
	p.rest = strings.TrimLeft(p.rest, " ")
	if strings.HasPrefix(t, "'") {
		i := 1
		for i < len(p.rest) && p.rest[i] != '\'' {
			if p.rest[i] == '\\' {
				i++
			}
			i++
		}
		p.rest = p.rest[min(i+1, len(p.rest)):]
		return t
	}
	p.rest = p.rest[len(t):]
	return t
}

func (p *parser) peek() string {
	s := strings.TrimLeft(p.rest, " ")
	switch {
	case s == "":
		return ""
	case s[0] == '\'':
		var b strings.Builder
		b.WriteByte('\'')
		for i := 1; i < len(s) && s[i] != '\''; i++ {
			if s[i] == '\\' && i+1 < len(s) {
				i++
			}
			b.WriteByte(s[i])
		}
		return b.String()
	case strings.HasPrefix(s, "!="):
		return "!="
	case strings.ContainsRune("()=", rune(s[0])):
		return s[:1]
	}
	if i := strings.IndexAny(s, " ()=!'"); i > 0 {
		return s[:i]
	}
	return s
}

func (p *parser) either() (matcher, error) {
	return p.chain("or", p.all, func(a, b matcher) matcher {
		return func(d *Drive, f *File) bool { return a(d, f) || b(d, f) }
	})
}

func (p *parser) all() (matcher, error) {
	return p.chain("and", p.one, func(a, b matcher) matcher {
		return func(d *Drive, f *File) bool { return a(d, f) && b(d, f) }
	})
}

func (p *parser) chain(word string, next func() (matcher, error), join func(a, b matcher) matcher) (matcher, error) {
	m, err := next()
	for err == nil && p.peek() == word {
		p.token()
		var n matcher
		if n, err = next(); err == nil {
			m = join(m, n)
		}
	}
	return m, err
}

func (p *parser) one() (matcher, error) {
	t := p.token()
	if t == "(" {
		m, err := p.either()
		if err == nil && p.token() != ")" {
			err = fmt.Errorf("Invalid Value: missing )")
		}
		return m, err
	}
	op := p.token()
	val := p.token()
	if id, quoted := strings.CutPrefix(t, "'"); quoted && op == "in" && val == "parents" {
		return func(d *Drive, f *File) bool {
			return f.Parent == id || id == "root" && f.Parent == Root
		}, nil
	}
	want := strings.TrimPrefix(val, "'")
	var m matcher
	switch t {
	case "trashed":
		m = func(d *Drive, f *File) bool { return d.trashed(f) == (want == "true") }
	case "name":
		// Drive's own = ignores case.
		m = func(d *Drive, f *File) bool { return strings.EqualFold(f.Name, want) }
		if op == "contains" {
			// Drive matches the start of each word.
			m = func(d *Drive, f *File) bool {
				return strings.Contains(" "+strings.ToLower(f.Name), " "+strings.ToLower(want))
			}
		}
	case "mimeType":
		m = func(d *Drive, f *File) bool { return f.Mime == want }
	default:
		return nil, fmt.Errorf("Invalid Value: can't search by %q", t)
	}
	switch op {
	case "=", "contains":
		return m, nil
	case "!=":
		return func(d *Drive, f *File) bool { return !m(d, f) }, nil
	}
	return nil, fmt.Errorf("Invalid Value: can't use %q", op)
}
