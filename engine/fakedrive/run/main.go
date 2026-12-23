// SPDX-License-Identifier: Apache-2.0

// Command run serves the stand-in for Google Drive to a debug build on an
// emulator (docs/TESTING.md): on -addr over TLS, with a certificate for
// www.googleapis.com signed by a root it writes to -out (ca.pem) with a service
// account key (key.json). GET /state lists the files; POST /fault?kind=K&what=W
// has every request of kind K meet W from then on (see SetFault), until POST
// /fault with neither.
package main

import (
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/pem"
	"flag"
	"fmt"
	"log"
	"math/big"
	"net/http"
	"os"
	"path/filepath"
	"time"

	"github.com/jessejamesjohnston/driveway/engine/fakedrive"
)

func main() {
	addr := flag.String("addr", ":18443", "where to listen")
	out := flag.String("out", ".", "folder for ca.pem and key.json")
	flag.Parse()

	d := fakedrive.New()
	at := time.Now().Add(-time.Hour)
	d.Add(fakedrive.Root, "notes.txt", "text/plain", []byte("old"), at)
	d.Add(fakedrive.Root, "twice.txt", "text/plain", []byte("older"), at)
	d.Add(fakedrive.Root, "twice.txt", "text/plain", []byte("newer"), at.Add(time.Minute))
	d.Add(fakedrive.Root, "Report", fakedrive.Document, []byte("doc"), at)

	write(filepath.Join(*out, "key.json"), []byte(fakedrive.Key()))
	mux := http.NewServeMux()
	mux.Handle("/", d.Handler())
	mux.HandleFunc("/state", func(w http.ResponseWriter, _ *http.Request) {
		for _, f := range append(d.In(fakedrive.Root), d.Trash()...) {
			fmt.Fprintf(w, "%s %q %d bytes, %d earlier, trashed=%v\n", f.ID, f.Name, len(f.Content), len(f.Earlier), f.Trashed)
		}
	})
	mux.HandleFunc("/fault", func(_ http.ResponseWriter, r *http.Request) {
		kind, what := r.FormValue("kind"), r.FormValue("what")
		d.SetFault(func(o fakedrive.Op) string {
			if o.Kind == kind {
				return what
			}
			return ""
		})
	})
	s := &http.Server{Addr: *addr, Handler: mux, TLSConfig: &tls.Config{Certificates: []tls.Certificate{certificate(*out)}}}
	log.Fatal(s.ListenAndServeTLS("", ""))
}

func write(name string, b []byte) {
	if err := os.WriteFile(name, b, 0o600); err != nil {
		log.Fatal(err)
	}
}

// certificate is one for www.googleapis.com, whose root goes to out/ca.pem.
func certificate(out string) tls.Certificate {
	rootKey, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	key, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	root := &x509.Certificate{SerialNumber: big.NewInt(1), Subject: pkix.Name{CommonName: "Driveway test root"},
		NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().AddDate(0, 0, 7),
		IsCA: true, BasicConstraintsValid: true, KeyUsage: x509.KeyUsageCertSign}
	leaf := &x509.Certificate{SerialNumber: big.NewInt(2), Subject: pkix.Name{CommonName: "www.googleapis.com"},
		NotBefore: root.NotBefore, NotAfter: root.NotAfter, DNSNames: []string{"www.googleapis.com"}}
	rootDER, err := x509.CreateCertificate(rand.Reader, root, root, &rootKey.PublicKey, rootKey)
	if err != nil {
		log.Fatal(err)
	}
	leafDER, err := x509.CreateCertificate(rand.Reader, leaf, root, &key.PublicKey, rootKey)
	if err != nil {
		log.Fatal(err)
	}
	write(filepath.Join(out, "ca.pem"), pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: rootDER}))
	return tls.Certificate{Certificate: [][]byte{leafDER}, PrivateKey: key}
}
