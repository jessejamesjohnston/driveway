// SPDX-License-Identifier: Apache-2.0
package engine

import (
	"crypto/ed25519"
	"crypto/rand"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"golang.org/x/crypto/ssh"
	"golang.org/x/crypto/ssh/knownhosts"
)

// An SFTP server saved with Save anyway has an empty pinned-key file. The check rclone runs on a
// known_hosts_file (knownhosts.New) refuses every key from it as unknown: the first real
// connection asks about the key (the app notes "key is unknown"), never trusts it silently.
// TestSSHKey proves the same through the engine against a running server.
func TestEmptyPinnedKeyFileRefusesEveryKey(t *testing.T) {
	kh := filepath.Join(t.TempDir(), "known_hosts")
	if err := os.WriteFile(kh, nil, 0o600); err != nil {
		t.Fatal(err)
	}
	check, err := knownhosts.New(kh)
	if err != nil {
		t.Fatal(err)
	}
	for _, addr := range []string{"nas.example:22", "[nas.example]:2222"} {
		pub, _, err := ed25519.GenerateKey(rand.Reader)
		if err != nil {
			t.Fatal(err)
		}
		k, err := ssh.NewPublicKey(pub)
		if err != nil {
			t.Fatal(err)
		}
		err = check(addr, &net.TCPAddr{IP: net.ParseIP("192.0.2.1"), Port: 22}, k)
		if err == nil || !strings.Contains(err.Error(), "knownhosts: key is unknown") {
			t.Fatalf("%s: an empty pinned-key file gave %v, want key is unknown", addr, err)
		}
	}
}
