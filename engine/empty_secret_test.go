// SPDX-License-Identifier: Apache-2.0

package engine

import (
	"context"
	"encoding/json"
	"fmt"
	"net"
	"os"
	"os/exec"
	"sort"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/rclone/rclone/fs"
	"github.com/rclone/rclone/fs/fshttp"
)

// fillerSettings are settings for backend with every required setting that
// has no default filled with a made-up value: an address for an address
// setting, a password for a password unless emptyPasswords, "filler" for
// the rest.
func fillerSettings(ri *fs.RegInfo, emptyPasswords bool) map[string]string {
	m := map[string]string{}
	for _, o := range ri.Options {
		if !o.Required || fmt.Sprint(o.Default) != "" {
			continue
		}
		switch {
		case o.IsPassword && emptyPasswords:
		case o.IsPassword:
			m[o.Name] = "fillerpw7"
		case isAddress(o) && hostName.MatchString(o.Name):
			m[o.Name] = "filler.example.com"
		case isAddress(o):
			m[o.Name] = "https://filler.example.com/"
		default:
			m[o.Name] = "filler"
		}
	}
	return m
}

// emptySecretSettings are fillerSettings with passwords left out: what a
// path other than the form (which asks for every required field) could hand
// SetRemote.
func emptySecretSettings(ri *fs.RegInfo) string {
	b, _ := json.Marshal(fillerSettings(ri, true))
	return string(b)
}

// TestEmptyRevealedSecretIsRefused: a password rclone reveals whenever it
// opens the server is refused when empty, with a settings error, and the
// same settings with the password are accepted.
func TestEmptyRevealedSecretIsRefused(t *testing.T) {
	setup()
	if revealedOnOpen["netstorage"] != "secret" {
		t.Fatalf("revealedOnOpen must name NetStorage's secret: %v", revealedOnOpen)
	}
	for backend, key := range revealedOnOpen {
		ri, err := fs.Find(backend)
		if err != nil {
			t.Fatalf("%s: %v", backend, err)
		}
		empty := emptySecretSettings(ri)
		err = SetRemote("empty-secret", backend, empty)
		if err == nil || !strings.HasPrefix(err.Error(), "[badsettings]") {
			t.Errorf("%s without %s: got %v, want a [badsettings] refusal", backend, key, err)
		}
		var m map[string]string
		_ = json.Unmarshal([]byte(empty), &m)
		m[key] = "filler-secret-7"
		filled, _ := json.Marshal(m)
		if err := SetRemote("empty-secret", backend, string(filled)); err != nil {
			t.Errorf("%s with %s: got %v, want accepted", backend, key, err)
		}
		RemoveRemote("empty-secret")
	}
}

// netless says whether bwrap can run a process in a namespace with no
// network on this machine.
var netless = sync.OnceValue(func() string {
	bw, err := exec.LookPath("bwrap")
	if err != nil || exec.Command(bw, "--unshare-net", "--dev-bind", "/", "/", "true").Run() != nil {
		return ""
	}
	return bw
})

// isolated runs test (this binary's test function of that name) again in a
// process of its own with env added, and returns what it printed. With
// bwrap the process has no network at all; without it, the child guards
// itself (isolatedGuarded): every service still runs either way.
func isolated(test string, env ...string) string {
	bw := netless()
	if bw == "" {
		return isolatedGuarded(test, env...)
	}
	args := []string{"--unshare-net", "--die-with-parent", "--dev-bind", "/", "/", os.Args[0], "-test.run", "^" + test + "$", "-test.count", "1", "-test.timeout", "2m"}
	cmd := exec.Command(bw, args...)
	cmd.Env = append(os.Environ(), env...)
	out, _ := cmd.CombinedOutput()
	return string(out)
}

// isolatedGuarded is isolated without bwrap, on any machine: the child
// guards its own network (guardNetwork) and reports every connection it saw
// outside loopback, which its parent counts (checkGuarded).
func isolatedGuarded(test string, env ...string) string {
	cmd := exec.Command(os.Args[0], "-test.run", "^"+test+"$", "-test.count", "1", "-test.timeout", "2m")
	cmd.Env = append(append(os.Environ(), guardEnv...), env...)
	out, _ := cmd.CombinedOutput()
	return string(out)
}

// guardNetwork, in a child isolatedGuarded runs: rclone's HTTP goes to a
// proxy that answers none, name lookups fail, other connections are bound to
// the loopback address, and guardEnv keeps cloud clients off their metadata
// services. The guard is the protection, and the child proves it holds
// before the service runs (guardHolds; the parent requires guardOK). The
// socket watcher beside it samples: it sees any connection that stays open
// a few milliseconds (a TCP attempt every time), but can miss one quick
// name-server query, so it backs the guard up and is not what proves it.
// The function it returns prints the watcher's report (outsideLine).
// Outside a guarded child it does nothing.
func guardNetwork(t *testing.T) (report func()) {
	if os.Getenv("DRIVEWAY_GUARD_NETWORK") != "1" {
		return func() {}
	}
	stop := watchConnections()
	seen := blockedNetwork(t)
	ci := fs.GetConfig(context.Background())
	ci.BindAddr = net.ParseIP("127.0.0.1")
	ci.LowLevelRetries = 1
	fshttp.ResetTransport()
	if bad := guardHolds(seen); bad != "" {
		fmt.Printf("GUARD FAILED: %s\n", bad)
	} else {
		fmt.Println(guardOK)
	}
	return func() {
		seen := stop()
		sort.Strings(seen)
		fmt.Printf("%s%d %v\n", outsideLine, len(seen), seen)
	}
}

// guardOK is what a guarded child prints when guardHolds found the guard in
// place.
const guardOK = "GUARD HOLDS"

// guardHolds checks the guard directly, before any service runs: a name
// lookup fails; a request through rclone's HTTP client reaches the blocking
// proxy instead of the network (proxied() lists what the proxy was asked
// for); rclone binds other connections to loopback; the cloud clients'
// variables are set. "" when all hold.
func guardHolds(proxied func() []string) string {
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer cancel()
	if addrs, err := net.DefaultResolver.LookupHost(ctx, "example.com"); err == nil {
		return fmt.Sprintf("a name lookup succeeded (%v)", addrs)
	}
	const probe = "http://192.0.2.1:9/guard-check"
	if resp, err := fshttp.NewClient(ctx).Get(probe); err == nil {
		resp.Body.Close()
	}
	reached := false
	for _, u := range proxied() {
		reached = reached || u == probe
	}
	if !reached {
		return "rclone's HTTP client did not go through the blocking proxy"
	}
	if ip := fs.GetConfig(context.Background()).BindAddr; !ip.IsLoopback() {
		return fmt.Sprintf("rclone binds connections to %v, not loopback", ip)
	}
	for _, kv := range guardEnv[1:] {
		k, v, _ := strings.Cut(kv, "=")
		if os.Getenv(k) != v {
			return k + " is not set"
		}
	}
	return ""
}

// checkGuarded: a guarded child's output must say the guard held, and carry
// its watcher's report with no connection outside loopback. "" when it does.
func checkGuarded(out string) string {
	if !strings.Contains(out, guardOK) {
		if i := strings.Index(out, "GUARD FAILED"); i >= 0 {
			return strings.SplitN(out[i:], "\n", 2)[0]
		}
		return "the child did not check its guard"
	}
	n, ok := outsideConnections(out)
	switch {
	case !ok:
		return "the child made no report of its connections"
	case n > 0:
		return fmt.Sprintf("%d connections left loopback: %s", n, out[strings.Index(out, outsideLine):])
	}
	return ""
}

// lastLine is the last line of out, for a failure message.
func lastLine(out string) string {
	lines := strings.Split(strings.TrimSpace(out), "\n")
	return lines[len(lines)-1]
}

// TestEmptySecretsNeverEndTheEngine gives every service rclone has its
// required settings with every password left empty, then opens it (Check),
// each in a process of its own: the engine must answer with a refusal or an
// error, never end the process (rclone ends it on revealing an empty
// password, as NetStorage's secret did).
func TestEmptySecretsNeverEndTheEngine(t *testing.T) {
	if b := os.Getenv("DRIVEWAY_EMPTY_SECRET_BACKEND"); b != "" {
		report := guardNetwork(t)
		defer report()
		setup()
		ri, err := fs.Find(b)
		if err != nil {
			fmt.Printf("no such service %s\n", b)
			return
		}
		err = SetRemote("empty-secret", b, emptySecretSettings(ri))
		if err == nil {
			err = Check("empty-secret")
		}
		fmt.Printf("ENGINE ANSWERED: %v\n", err != nil)
		return
	}
	setup()
	var names []string
	for _, ri := range fs.Registry {
		names = append(names, ri.Name)
	}
	sort.Strings(names)
	// Always guarded, never in bwrap's namespace: this is the sweep that
	// proves the guard on every machine (services opened with empty
	// credentials are the ones that look for a cloud's metadata service).
	for _, name := range names {
		out := isolatedGuarded("TestEmptySecretsNeverEndTheEngine", "DRIVEWAY_EMPTY_SECRET_BACKEND="+name)
		if !strings.Contains(out, "ENGINE ANSWERED") {
			t.Errorf("%s with its passwords empty ended the engine's process: %s", name, lastLine(out))
		}
		if bad := checkGuarded(out); bad != "" {
			t.Errorf("%s with its passwords empty: %s", name, bad)
		}
	}
	t.Logf("%d services opened with their passwords empty, each behind the in-process guard, checked in each child before the service ran", len(names))
}

// isolation names how isolated's children are kept off the network.
func isolation() string {
	if netless() != "" {
		return "a namespace with no network"
	}
	return "the in-process guard"
}

// malformedValues are values a required setting is given by
// TestMalformedSettingsNeverEndTheEngine, by name: what a hand-edited or
// corrupted setting, a paste with a line break, or a careless address could
// hold.
var malformedValues = []struct{ name, v string }{
	{"empty", ""},
	{"spaces", "   "},
	{"tab", "\t"},
	{"two colons", "::"},
	{"bad escape", "%zz"},
	{"line break", "\n"},
	{"inner line break", "a\nb"},
	{"NUL", "a\x00b"},
	{"not UTF-8", "a\xff\xfeb"},
	{"a megabyte", strings.Repeat("x", 1<<20)},
	{"address with no host", "https://"},
	{"address with a login", "https://alice:" + malformedMarker + "@filler.example.com/"},
	{"login without a scheme", "alice:" + malformedMarker + "@filler.example.com"},
	{"64 KB address", "https://filler.example.com/" + strings.Repeat("QZQ/", 16384)},
	{"address not UTF-8", "https://fil\xffler.example.com/"},
	{"control character", "a\x01b"},
	{"DEL", "a\x7fb"},
	{"CRLF", "a\r\nb"},
	{"escape sequence", "\x1b[31mred"},
	{"open bracket", "https://[::1"},
	{"escaped host", "http://%41:80/"},
	{"port too big", "https://filler.example.com:99999/"},
	{"file address", "file:///etc/passwd"},
	{"javascript address", "javascript:alert(1)"},
	{"right-to-left mark", "https://\u202efiller.example.com/"},
	{"bad IPv6 zone", "https://[fe80::1%zz]/"},
	{"slashes and a login", "//alice:" + malformedMarker + "@filler.example.com"},
	{"at sign", "@"},
	{"colon", ":"},
	{"two at signs", "a@b@c"},
	{"IPv6 with a login", "https://alice:" + malformedMarker + "@[2001:db8::1]:99/"},
	{"space in the host", "https://filler .example.com/"},
	{"scheme and colon", "https:"},
	{"JSON", `{"a":1}`},
	{"minus one", "-1"},
	{"huge number", "99999999999999999999999"},
}

// malformedMarker is the password in malformedValues' logins: no output of
// a run may hold it.
const malformedMarker = "QZQsecret9"

// TestMalformedSettingsNeverEndTheEngine gives every required setting of
// every service rclone has each of malformedValues in turn (the other
// required settings filled), then opens the server (Check), each in a
// process of its own: the engine must answer with a refusal or an error,
// never end the process. A failure names the service, the setting and the
// value.
func TestMalformedSettingsNeverEndTheEngine(t *testing.T) {
	if spec := os.Getenv("DRIVEWAY_MALFORMED"); spec != "" {
		report := guardNetwork(t)
		defer report()
		setup()
		parts := strings.SplitN(spec, "|", 3)
		i, _ := strconv.Atoi(parts[2])
		ri, err := fs.Find(parts[0])
		if err != nil {
			fmt.Printf("no such service %s\n", parts[0])
			return
		}
		m := fillerSettings(ri, false)
		m[parts[1]] = malformedValues[i].v
		b, _ := json.Marshal(m)
		err = SetRemote("malformed", parts[0], string(b))
		if err == nil {
			err = Check("malformed")
		}
		fmt.Printf("ENGINE ANSWERED: %v\n", err != nil)
		return
	}
	if testing.Short() {
		t.Skip("short")
	}
	setup()
	type job struct {
		backend, setting string
		value            int
	}
	var jobs []job
	for _, ri := range fs.Registry {
		for _, o := range ri.Options {
			if !o.Required || fmt.Sprint(o.Default) != "" {
				continue
			}
			for i := range malformedValues {
				jobs = append(jobs, job{ri.Name, o.Name, i})
			}
		}
	}
	sort.Slice(jobs, func(a, b int) bool {
		x, y := jobs[a], jobs[b]
		if x.backend != y.backend {
			return x.backend < y.backend
		}
		if x.setting != y.setting {
			return x.setting < y.setting
		}
		return x.value < y.value
	})
	var mu sync.Mutex
	var ended, leaked []string
	work := make(chan job)
	var wg sync.WaitGroup
	for w := 0; w < 8; w++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			for j := range work {
				out := isolated("TestMalformedSettingsNeverEndTheEngine", fmt.Sprintf("DRIVEWAY_MALFORMED=%s|%s|%d", j.backend, j.setting, j.value))
				if !strings.Contains(out, "ENGINE ANSWERED") {
					mu.Lock()
					ended = append(ended, fmt.Sprintf("%s.%s = %s: %s", j.backend, j.setting, malformedValues[j.value].name, lastLine(out)))
					mu.Unlock()
				}
				if netless() == "" {
					if bad := checkGuarded(out); bad != "" {
						mu.Lock()
						ended = append(ended, fmt.Sprintf("%s.%s = %s: %s", j.backend, j.setting, malformedValues[j.value].name, bad))
						mu.Unlock()
					}
				}
				if strings.Contains(out, malformedMarker) {
					mu.Lock()
					leaked = append(leaked, fmt.Sprintf("%s.%s = %s", j.backend, j.setting, malformedValues[j.value].name))
					mu.Unlock()
				}
			}
		}()
	}
	for _, j := range jobs {
		work <- j
	}
	close(work)
	wg.Wait()
	sort.Strings(ended)
	for _, e := range ended {
		t.Errorf("ended the engine's process: %s", e)
	}
	sort.Strings(leaked)
	for _, e := range leaked {
		t.Errorf("the run's output holds the password: %s", e)
	}
	t.Logf("%d runs (%d values in every required setting of every service), isolation: %s; %d ended the engine",
		len(jobs), len(malformedValues), isolation(), len(ended))
}
