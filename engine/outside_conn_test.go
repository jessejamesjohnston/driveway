// SPDX-License-Identifier: Apache-2.0

package engine

import (
	"fmt"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"
)

// guardEnv is added to the environment of a child that guards its own
// network: cloud clients that find their machine's metadata service with a
// resolver and dialer of their own (Google's, Amazon's) are pointed at a
// closed loopback port or told not to look.
var guardEnv = []string{
	"DRIVEWAY_GUARD_NETWORK=1",
	"GCE_METADATA_HOST=127.0.0.1:9",
	"NO_GCE_CHECK=True",
	"AWS_EC2_METADATA_DISABLED=true",
}

// outsideLine is how a guarded child reports the connections it saw leave
// loopback (or reach a name server, which forwards the question outside).
const outsideLine = "OUTSIDE CONNECTIONS: "

var outsideCount = regexp.MustCompile(outsideLine + `(\d+)`)

// outsideConnections reads a guarded child's report: how many connections it
// saw outside loopback, and false when the child made no report (its watcher
// never ran, so nothing was checked).
func outsideConnections(out string) (int, bool) {
	m := outsideCount.FindStringSubmatch(out)
	if m == nil {
		return 0, false
	}
	n, _ := strconv.Atoi(m[1])
	return n, true
}

// watchConnections polls this process's sockets until stop is called and
// returns each remote address seen that is outside loopback, or a name
// server's port (53) anywhere. It samples: a TCP attempt is seen every time,
// but one quick query to a local name server can come and go between two
// polls, so it backs up guardHolds and is not what proves the guard.
func watchConnections() (stop func() []string) {
	var mu sync.Mutex
	seen := map[string]bool{}
	done := make(chan struct{})
	finished := make(chan struct{})
	go func() {
		defer close(finished)
		for {
			for _, r := range outsideSockets() {
				mu.Lock()
				seen[r] = true
				mu.Unlock()
			}
			select {
			case <-done:
				return
			case <-time.After(500 * time.Microsecond):
			}
		}
	}()
	return func() []string {
		close(done)
		<-finished
		mu.Lock()
		defer mu.Unlock()
		var out []string
		for r := range seen {
			out = append(out, r)
		}
		return out
	}
}

// outsideSockets lists this process's sockets whose remote end is outside
// loopback, or on port 53, as "proto address:port".
func outsideSockets() []string {
	mine := map[string]bool{}
	fds, _ := filepath.Glob("/proc/self/fd/*")
	for _, fd := range fds {
		if l, err := os.Readlink(fd); err == nil && strings.HasPrefix(l, "socket:[") {
			mine[strings.TrimSuffix(strings.TrimPrefix(l, "socket:["), "]")] = true
		}
	}
	var out []string
	for _, proto := range []string{"tcp", "tcp6", "udp", "udp6"} {
		b, err := os.ReadFile("/proc/self/net/" + proto)
		if err != nil {
			continue
		}
		for _, line := range strings.Split(string(b), "\n")[1:] {
			f := strings.Fields(line)
			if len(f) < 10 || !mine[f[9]] {
				continue
			}
			ip, port, ok := procAddr(f[2])
			if !ok || ip.IsUnspecified() || (ip.IsLoopback() && port != 53) {
				continue
			}
			out = append(out, fmt.Sprintf("%s %s", proto, net.JoinHostPort(ip.String(), strconv.Itoa(port))))
		}
	}
	return out
}

// procAddr reads an address as /proc/net/tcp writes it: hex, each 32-bit
// word in host (little-endian) order, then ":" and the port in hex.
func procAddr(s string) (net.IP, int, bool) {
	h, p, ok := strings.Cut(s, ":")
	if !ok || (len(h) != 8 && len(h) != 32) {
		return nil, 0, false
	}
	port, err := strconv.ParseUint(p, 16, 16)
	if err != nil {
		return nil, 0, false
	}
	ip := make(net.IP, len(h)/2)
	for w := 0; w < len(h)/8; w++ {
		v, err := strconv.ParseUint(h[w*8:w*8+8], 16, 32)
		if err != nil {
			return nil, 0, false
		}
		ip[w*4], ip[w*4+1], ip[w*4+2], ip[w*4+3] = byte(v), byte(v>>8), byte(v>>16), byte(v>>24)
	}
	return ip, int(port), true
}

// TestProcAddr: addresses as /proc/net writes them.
func TestProcAddr(t *testing.T) {
	for in, want := range map[string]string{
		"0100007F:0035":                         "127.0.0.1:53",
		"FEA9FEA9:0050":                         "169.254.169.254:80",
		"00000000000000000000000001000000:0016": "[::1]:22",
		"0000000000000000FFFF00000100007F:01BB": "127.0.0.1:443",
	} {
		ip, port, ok := procAddr(in)
		if !ok || net.JoinHostPort(ip.String(), strconv.Itoa(port)) != want {
			t.Errorf("%s: got %v %d %v, want %s", in, ip, port, ok, want)
		}
	}
}

// TestOutsideConnectionsAreCounted: the watcher a guarded child runs sees a
// connection to an outside address (a UDP socket connected to a
// documentation address, which sends nothing) and reports it, so a sweep
// that relies on it can't pass with the network open.
func TestOutsideConnectionsAreCounted(t *testing.T) {
	if os.Getenv("DRIVEWAY_PROBE_OUTSIDE") == "1" {
		stop := watchConnections()
		if c, err := net.Dial("udp", "192.0.2.1:9"); err == nil {
			time.Sleep(50 * time.Millisecond)
			c.Close()
		} else {
			fmt.Printf("NO ROUTE: %v\n", err)
		}
		seen := stop()
		fmt.Printf("%s%d %v\n", outsideLine, len(seen), seen)
		return
	}
	out := isolatedGuarded("TestOutsideConnectionsAreCounted", "DRIVEWAY_PROBE_OUTSIDE=1")
	if strings.Contains(out, "NO ROUTE") {
		t.Skip("this machine has no route to an outside address: nothing could leave it")
	}
	if n, ok := outsideConnections(out); !ok || n == 0 {
		t.Fatalf("the watcher missed a connection to 192.0.2.1:9: %s", lastLine(out))
	}
}
