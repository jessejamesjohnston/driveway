// SPDX-License-Identifier: Apache-2.0

package fakedrive

import (
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"encoding/json"
	"encoding/pem"
	"io"
	"net"
	"net/http"
	"sync/atomic"
	"time"
)

// Key is a new service account key, as the Google Cloud console gives one.
// Only its shape matters: Drive checks no signature.
func Key() string {
	k, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		panic(err)
	}
	b, _ := json.Marshal(map[string]string{
		"type": "service_account", "project_id": "fake", "private_key_id": "k1",
		"private_key":  string(pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: x509.MarshalPKCS1PrivateKey(k)})),
		"client_email": "made-up-account", "client_id": "1",
		"token_uri": "https://www.googleapis.com/token",
	})
	return string(b)
}

// Proxy is an HTTP proxy that sends every connection to addr, or to the host
// asked for if addr is "": rclone's Drive backend has Google's addresses built
// in. watch (nil for none) sees how many bytes the client has sent on a
// connection, and says what becomes of it; a deaf one ends after deafFor.
func Proxy(addr string, deafFor time.Duration, watch func(sent int64) Fate) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodConnect {
			http.Error(w, "only CONNECT", http.StatusMethodNotAllowed)
			return
		}
		to := addr
		if to == "" {
			to = r.Host
		}
		up, err := net.Dial("tcp", to)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadGateway)
			return
		}
		defer up.Close()
		down, _, err := w.(http.Hijacker).Hijack()
		if err != nil {
			return
		}
		defer down.Close()
		_, _ = io.WriteString(down, "HTTP/1.1 200 Connection established\r\n\r\n")
		var deaf atomic.Bool
		done := make(chan struct{})
		go func() {
			defer close(done)
			defer func() { _ = up.(*net.TCPConn).CloseWrite() }()
			var sent int64
			b := make([]byte, 32<<10)
			for {
				n, err := down.Read(b)
				if sent += int64(n); watch != nil && n > 0 {
					switch watch(sent) {
					case Cut:
						_, _ = down.Close(), up.Close()
						return
					case Deaf:
						if !deaf.Swap(true) {
							time.AfterFunc(deafFor, func() { _, _ = down.Close(), up.Close() })
						}
					}
				}
				if _, werr := up.Write(b[:n]); err != nil || werr != nil {
					return
				}
			}
		}()
		b := make([]byte, 32<<10)
		for {
			n, err := up.Read(b)
			if n > 0 && !deaf.Load() {
				if _, werr := down.Write(b[:n]); werr != nil {
					break
				}
			}
			if err != nil {
				break
			}
		}
		_ = down.Close()
		<-done
	})
}

// Fate is what becomes of a proxied connection.
type Fate int

const (
	Go   Fate = iota
	Cut       // it ends here
	Deaf      // what is sent arrives, and no answer comes back
)
