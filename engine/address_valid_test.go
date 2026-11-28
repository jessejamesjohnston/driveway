// SPDX-License-Identifier: Apache-2.0

package engine

// The other direction from address_matrix_test.go: the address rule must not
// refuse a setup people really use. Each row is a realistic address for a
// service, from the service's own documentation or rclone's help, with the
// verdict the check must give. The legitimately ambiguous rows (an @ after a
// port) are refused, and their sentence must give the
// %40 way out (KindsTest checks the wording against the strings).

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"unicode"

	"golang.org/x/text/unicode/norm"

	"github.com/rclone/rclone/fs"
)

type validRow struct {
	backend, setting, value string
	want                    string // "" accepted, or the reason refused
}

func validRows() []validRow {
	var rows []validRow
	add := func(backend, setting, want string, values ...string) {
		for _, v := range values {
			rows = append(rows, validRow{backend, setting, v, want})
		}
	}
	add("webdav", "url", "",
		"https://cloud.example.com/remote.php/dav/files/alice/",
		"https://cloud.example.com/remote.php/dav/files/alice@example.com/",
		"https://cloud.example.com/remote.php/dav/files/alice%40example.com/",
		"https://cloud.example.com:8443/remote.php/dav/files/alice%40example.com/",
		"https://nas.local:5006/alice%40example.com/",
		"https://192.168.1.20/remote.php/webdav/",
		"https://cloud.example.com/nextcloud/remote.php/dav/files/alice/",
		"https://owncloud.example.com/remote.php/dav/files/alice/",
		"https://ocis.example.com/dav/spaces/1284d238-aa92-42ce-bdc4-0b0000009157$alice/",
		"https://contoso.sharepoint.com/sites/My Site/Shared Documents",
		"https://contoso.sharepoint.com/sites/team/Shared%20Documents",
		"https://contoso-my.sharepoint.com/personal/alice_contoso_com/Documents",
		"https://dav.box.example.com/dav",
		"https://webdav.fastmail.com/",
		"https://myfiles.fastmail.com/",
		"http://nas.local:5005/",
		"https://nas.local:5006/homes/alice/",
		"https://nas:5006/",
		"http://localhost:8080/",
		"http://127.0.0.1:8080/dav/",
		"https://[2001:db8::20]:5006/",
		"https://[fe80::1%25wlan0]:5006/",
		"https://[::1]/dav",
		"HTTPS://nas.local/dav",
		"https://bücher.example/dav",
		"https://xn--bcher-kva.example/dav",
		"https://nas-01_backup.example.com./dav",
		"https://seafile.example.com/seafdav",
		"https://dav.example.com/files/a:b@c.txt/",
		"https://dav.example.com/remote.php/dav/files/alice/My Files/",
		"https://cloud.example.com/remote.php/dav/files/alice@example.com/2024/photos/",
		"https://alice:pw@dav.example.com/dav",
		"https://alice@dav.example.com/dav",
		"https://alice%40example.com:pw@cloud.example.com/remote.php/dav/files/alice%40example.com/",
		"https://alice:s3cr%40t%20x@dav.example.com:8443/remote.php/dav/files/alice%40example.com/",
		"https://webdav.yandex.ru/",
		"https://dav.jianguoyun.com/dav/",
		"https://u123456.your-storagebox.de/",
		"https://app.koofr.net/dav/Koofr",
		"https://cloud.example.com/public.php/webdav/?token=abc",
		"https://nas.local:5006/home/Photos 2024/",
	)
	// Ambiguous on purpose: an @ anywhere after a port. Each has a %40
	// twin above that passes.
	add("webdav", "url", reasonAmbiguous,
		"https://cloud.example.com:8443/remote.php/dav/files/alice@example.com/",
		"https://cloud.example.com:8443/remote.php/dav/files/alice@example.com/?x=1",
		"https://alice:s3cr%40t%20x@dav.example.com:8443/remote.php/dav/files/alice@example.com/",
		"https://nas.local:5006/alice@example.com/",
		"http://nas:5005/me@example.com/",
		"http://localhost:8080/me@example.com/",
		"https://nas.local:8443/team@home/x",
	)
	// International host names and folders named in other scripts: the
	// look-alike rule refuses only forms of @ : / ? # and the dot.
	add("webdav", "url", "",
		"https://\u0434\u0430\u0447\u0430.example/dav",
		"https://\u4f8b\u3048.jp/dav/",
		"https://xn--r8jz45g.jp/dav/",
		"https://\u00e9t\u00e9-caf\u00e9.example:8443/remote.php/dav/files/alice/",
		"https://nas.local/\u0424\u043e\u0442\u043e/2024/",
		"https://nas.local:5006/\u5199\u771f/\u65c5\u884c/",
		"https://cloud.example.com/remote.php/dav/files/alice/Gr\u00f6\u00dfe Dateien/",
		"https://cloud.example.com/remote.php/dav/files/alice/Notes\u2026/",
		"https://nas.local/\uff26\uff4f\uff54\uff4f\uff53/",
		"https://nas.local/%E5%86%99%E7%9C%9F/",
		// Folders named with full-width punctuation, and no @.
		"https://nas.local/dav/\u4f1a\u8bae\uff1a2024/",
		"https://nas.local:5006/\u306a\u305c\uff1f/\u7b2c\uff031/\u4e0a\uff0f\u4e0b/",
		"https://nas.local/dav/\u4f1a\u8bae%EF%BC%9A2024/",
	)
	// The same folders with an @ in the address are accepted: after the
	// server part a look-alike moves nothing (a login before the host still
	// ends at the ASCII @, and is moved to its own settings).
	add("webdav", "url", "",
		"https://alice:pw@nas:5006/dav/\u4f1a\u8bae\uff1a2024/",
		"https://nas.local/dav/team@home/\u306a\u305c\uff1f/",
	)
	add("sftp", "host", "", "b\u00fccher.example", "\u0434\u0430\u0447\u0430.example", "\u4f8b\u3048.jp")
	add("s3", "endpoint", "", "https://\u4f8b\u3048.jp", "minio.b\u00fccher.example:9000")
	// A look-alike of @ : / ? # (anywhere) or of the dot (in the host).
	add("webdav", "url", reasonLookalike,
		"https://nas.local:5006/alice\uff20example.com/",
		"https://nas\uff0elocal/dav",
		"https://\u4f8b\u3048\u3002jp/dav",
		"https\uff1a//nas.local/dav",
		"https://nas.local\uff0fdav",
	)
	add("http", "url", "",
		"https://files.example.com/",
		"https://user:pass@files.example.com/pub/",
		"https://downloads.example.com:8443/releases/",
		"http://192.168.1.20:8000/",
		"https://[2001:db8::30]/files/",
		"https://example.com/files/alice@example.com/",
	)
	add("http", "url", reasonAmbiguousEscape, "https://files.example.com:8443/me@example.com/")
	add("s3", "endpoint", "",
		"minio.local:9000", "http://10.0.0.5:9000", "s3.eu-west-1.amazonaws.com",
		"https://s3.eu-west-1.amazonaws.com", "[::1]:9000", "minio:9000", "HTTP://minio:9000",
		"https://s3.us-west-002.backblazeb2.com", "https://storage.googleapis.com",
		"https://nyc3.digitaloceanspaces.com", "https://s3.wasabisys.com",
		"https://0123456789abcdef.r2.cloudflarestorage.com", "https://gateway.storjshare.io",
		"https://objectstorage.us-ashburn-1.oraclecloud.com", "http://minio.local:9000/",
	)
	add("s3", "sts_endpoint", "", "https://sts.amazonaws.com")
	add("azureblob", "endpoint", "", "https://myaccount.blob.core.windows.net", "http://127.0.0.1:10000/devstoreaccount1")
	add("azureblob", "sas_url", "",
		"https://myaccount.blob.core.windows.net/container?sv=2022-11-02&ss=b&srt=co&sp=rl&se=2027-01-01&sig=abc%2Bdef%3D",
		"https://myaccount.blob.core.windows.net/container?sp=r&sig=abc+def=")
	add("azurefiles", "endpoint", "", "https://myaccount.file.core.windows.net")
	add("azurefiles", "sas_url", "", "https://myaccount.file.core.windows.net/share?sv=2022-11-02&sig=abc")
	add("b2", "endpoint", "", "https://api.backblazeb2.com")
	add("b2", "download_url", "", "https://f002.backblazeb2.com", "https://files.example.com")
	add("swift", "auth", "",
		"https://auth.cloud.ovh.net/v3", "https://identity.api.rackspacecloud.com/v2.0",
		"http://192.168.1.30:5000/v3", "https://keystone.example.com:5000/v3/")
	add("swift", "storage_url", "", "https://storage.example.com/v1/AUTH_0123456789abcdef")
	add("seafile", "url", "", "https://cloud.seafile.com", "https://seafile.example.com:8443/", "http://192.168.1.40:8000")
	add("koofr", "endpoint", "", "https://app.koofr.net", "https://storage.rcs-rds.ro")
	add("qingstor", "endpoint", "", "https://qingstor.com:443")
	add("sia", "api_url", "", "http://127.0.0.1:9980", "http://sia.example.lan:9980")
	add("filefabric", "url", "", "https://storagemadeeasy.com", "https://eu.storagemadeeasy.com", "https://yourfabric.smestorage.com")
	add("hidrive", "endpoint", "", "https://api.hidrive.strato.com/2.1")
	add("imagekit", "endpoint", "", "https://ik.imagekit.io/your_imagekit_id")
	add("internetarchive", "endpoint", "", "https://s3.us.archive.org")
	add("internetarchive", "front_endpoint", "", "https://archive.org")
	add("pixeldrain", "api_url", "", "https://pixeldrain.com/api")
	add("doi", "doi_resolver_api_url", "", "https://doi.org/api")
	add("oracleobjectstorage", "endpoint", "", "https://objectstorage.us-phoenix-1.oraclecloud.com")
	add("onedrive", "tenant_url", "", "https://login.microsoftonline.com/contoso.onmicrosoft.com")
	add("google cloud storage", "endpoint", "", "https://storage.googleapis.com", "storage.example.com")
	add("drive", "auth_url", "", "https://accounts.google.com/o/oauth2/auth")
	add("drive", "token_url", "", "https://oauth2.googleapis.com/token")
	add("dropbox", "token_url", "", "https://api.dropboxapi.com/oauth2/token")
	add("sftp", "host", "",
		"nas.local", "192.168.1.10", "nas", "2001:db8::10", "[2001:db8::10]", "fe80::1%wlan0",
		"sftp.example.com", "nas-01.example.com.")
	add("sftp", "host", reasonCredentials, "alice@nas.local")
	add("sftp", "socks_proxy", "", "proxy.example.com:1080", "alice:pw@proxy.example.com:1080")
	add("sftp", "http_proxy", "", "http://proxy.example.com:3128", "http://alice:pw@proxy.example.com:3128")
	add("ftp", "host", "", "ftp.example.com", "192.168.1.11", "nas.local")
	add("ftp", "socks_proxy", "", "proxy.example.com:1080", "alice:pw@proxy.example.com:1080")
	add("ftp", "http_proxy", "", "http://proxy.example.com:3128")
	add("smb", "host", "", "nas.local", "192.168.1.12", "NAS", "[2001:db8::12]")
	add("hdfs", "namenode", "", "namenode-1:8020", "namenode-1:8020,namenode-2:8020", "192.168.1.13:8020")
	add("storj", "satellite_address", "",
		"us1.storj.io", "1MadeUpNodeID0us1@us1.storj.io:7777",
		"1MadeUpNodeID0ap1@ap1.storj.io:7777")
	add("filescom", "site", "", "mysite", "files.example.com")
	add("filescom", "site", reasonHostOnly, "https://mysite.files.com")
	add("quatrix", "host", "", "yourcompany.quatrix.it")
	add("netstorage", "host", "", "example-nsu.akamaihd.net/123456/subdirectory")
	add("mailru", "auth_url", "", "https://o2.mail.ru/token")
	add("zoho", "auth_url", "", "https://accounts.zoho.eu/oauth/v2/auth")
	add("jottacloud", "token_url", "", "https://id.jottacloud.com/auth/realms/jottacloud/protocol/openid-connect/token")
	add("pcloud", "token_url", "", "https://api.pcloud.com/oauth2_token")
	add("box", "token_url", "", "https://api.box.com/oauth2/token")
	add("yandex", "token_url", "", "https://oauth.yandex.com/token")
	add("putio", "auth_url", "", "https://api.put.io/v2/oauth2/authenticate")
	add("premiumizeme", "auth_url", "", "https://www.premiumize.me/authorize")
	add("huaweidrive", "auth_url", "", "https://oauth-login.cloud.huawei.com/oauth2/v3/authorize")
	add("shade", "endpoint", "", "https://fs.shade.inc")
	add("s3", "ibm_iam_endpoint", "", "https://iam.cloud.ibm.com/identity/token")
	add("s3", "download_url", "", "https://cdn.example.com")
	return rows
}

// TestValidAddresses: every realistic address gets its verdict.
func TestValidAddresses(t *testing.T) {
	rows := validRows()
	bad := 0
	for _, r := range rows {
		b, _ := json.Marshal(map[string]string{r.setting: r.value})
		var got struct{ Reason string }
		raw := CheckSettings(r.backend, string(b))
		if err := json.Unmarshal([]byte(raw), &got); err != nil {
			t.Fatal(err)
		}
		if got.Reason != r.want {
			bad++
			t.Errorf("%s.%s %q: got %s, want %q", r.backend, r.setting, r.value, raw, r.want)
		}
	}
	accepted := 0
	for _, r := range rows {
		if r.want == "" {
			accepted++
		}
	}
	t.Logf("%d realistic addresses (%d to accept, %d to refuse): %d as expected", len(rows), accepted, len(rows)-accepted, len(rows)-bad)
	if len(rows) < 150 {
		t.Errorf("only %d rows", len(rows))
	}
	// Every character the look-alike rule names, one by one (lookalike,
	// shapeLookalikes): a form of @ is refused anywhere; a form of : / ? #
	// is refused in the authority, and in a folder only when the address
	// holds an @; a dot form is refused in the authority and accepted in a
	// folder.
	for _, r := range "\uff20\ufe6b" {
		for _, v := range []string{"https://nas.local/a" + string(r) + "b/", "https://nas" + string(r) + "local/", "nas.local/a" + string(r) + "b"} {
			if a := readAddress(v, "url"); a.reason != reasonLookalike {
				t.Errorf("%U in %q: got %q, want lookalike", r, v, a.reason)
			}
		}
	}
	for _, r := range "\uff1a\ufe55\uff0f\uff1f\uff03\ufe56\ufe5f\u2047\u2049\u2048\u2100" +
		"\ua789\u2236\u02f8\u0589\u05c3\u2215\u2044\u29f8" {
		for _, v := range []string{"https://nas" + string(r) + "local/dav", "https://alice" + string(r) + "pw@nas/", "nas" + string(r) + "local"} {
			if a := readAddress(v, "url"); a.reason != reasonLookalike {
				t.Errorf("%U in the authority %q: got %q, want lookalike", r, v, a.reason)
			}
		}
		for _, v := range []string{"https://nas.local/a" + string(r) + "b/", "https://nas.local/a" + string(r) + "b/c@d/",
			"https://alice:pw@nas/a" + string(r) + "b/", "https://nas.local/files/alice@example.com/a" + string(r) + "b/"} {
			if a := readAddress(v, "url"); a.reason != "" {
				t.Errorf("%U in a folder %q: got %q, want accepted", r, v, a.reason)
			}
		}
	}
	// Characters that only look like a colon or a slash and are letters
	// or symbols in ordinary use (the Lisu letter tone mya jeu, the runic
	// multiple punctuation, the box-drawing diagonal): refused in the server
	// part only, and accepted anywhere in a path, with or without an @.
	for _, r := range "\ua4fd\u16ec\u2571" {
		for _, v := range []string{"https://nas" + string(r) + "local/dav", "https://alice" + string(r) + "pw@nas/", "nas" + string(r) + "local"} {
			if a := readAddress(v, "url"); a.reason != reasonLookalike {
				t.Errorf("%U in the authority %q: got %q, want lookalike", r, v, a.reason)
			}
		}
		for _, v := range []string{"https://nas.local/a" + string(r) + "b/", "https://nas.local/a" + string(r) + "b/c@d/",
			"https://alice:pw@nas/a" + string(r) + "b/", "https://nas.local/files/alice@example.com/a" + string(r) + "b/"} {
			if a := readAddress(v, "url"); a.reason != "" {
				t.Errorf("%U in a folder %q: got %q, want accepted", r, v, a.reason)
			}
		}
	}
	for _, r := range "\uff0e\ufe52\u2024\u3002\uff61\u2026" {
		if a := readAddress("https://nas"+string(r)+"local/dav", "url"); a.reason != reasonLookalike {
			t.Errorf("%U in a host: got %q, want lookalike", r, a.reason)
		}
		for _, v := range []string{"https://nas.local/a" + string(r) + "b/", "https://alice:pw@nas/a" + string(r) + "b/"} {
			if a := readAddress(v, "url"); a.reason != "" {
				t.Errorf("%U in a folder %q: got %q, want accepted", r, v, a.reason)
			}
		}
	}
	// The ambiguous sentence's way out is in the strings KindsTest checks;
	// here, that each ambiguous reason is one the app maps.
	for _, r := range rows {
		if strings.HasPrefix(r.want, "ambiguous") && r.want != reasonAmbiguous && r.want != reasonAmbiguousEscape {
			t.Errorf("unknown reason %q", r.want)
		}
	}
}

// TestPercent40OnServer: the way out the refusal gives for an @ in a folder's
// name after a port (write it %40) really reaches that folder. On the WebDAV
// test server, a folder named for an email address is made, a file put in
// it, and a server whose address ends in that folder, written with %40, lists
// the file; the same address with a raw @ is refused.
func TestPercent40OnServer(t *testing.T) {
	if os.Getenv("DRIVEWAY_SERVERS") == "" {
		t.Skip("set DRIVEWAY_SERVERS=1 with test/servers running")
	}
	const root, inside = "pct40-root", "pct40-inside"
	login := `"vendor":"other","user":"driveway","pass":"driveway-test"`
	t.Cleanup(func() {
		_ = Delete(root, "me@example.com")
		RemoveRemote(root)
		RemoveRemote(inside)
	})
	if err := SetRemote(root, "webdav", `{"url":"http://127.0.0.1:8080/",`+login+`}`); err != nil {
		t.Fatal(err)
	}
	if err := Mkdir(root, "me@example.com"); err != nil {
		t.Fatal(err)
	}
	src := filepath.Join(t.TempDir(), "marker.txt")
	if err := os.WriteFile(src, []byte("here"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := Upload(root, "me@example.com/marker.txt", src); err != nil {
		t.Fatal(err)
	}
	if err := SetRemote(inside, "webdav", `{"url":"http://127.0.0.1:8080/me@example.com/",`+login+`}`); err == nil ||
		!strings.Contains(err.Error(), "(ambiguous)") {
		t.Fatalf("a raw @ after the port: %v", err)
	}
	if err := SetRemote(inside, "webdav", `{"url":"http://127.0.0.1:8080/me%40example.com/",`+login+`}`); err != nil {
		t.Fatal(err)
	}
	got, err := List(inside, "")
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(got, "marker.txt") {
		t.Fatalf("the %%40 address lists %s, not the folder's file", got)
	}
}

// TestServerPartOnlyLookalikes: every look-alike of : / ? # (generated:
// separatorLookalikes), which the rule refuses in the server part only, is
// refused there in every address setting, and accepted inside a path in every one of them, with
// and without an @ in the path and with and without a login before the
// host: a folder may be named with any of them.
func TestServerPartOnlyLookalikes(t *testing.T) {
	setup()
	chars := separatorLookalikes()
	if len(chars) < 20 {
		t.Fatalf("only %d look-alikes of : / ? # generated", len(chars))
	}
	settings := genSettings(t)
	refusedN, acceptedN := 0, 0
	for _, r := range chars {
		c := string(r)
		for _, s := range settings {
			if s.hostOnly {
				for _, v := range []string{"nas" + c + "local", "alice" + c + "2024"} {
					if a := readAddress(v, s.name); a.reason != reasonLookalike {
						t.Errorf("%U in %s %q: got %q, want lookalike", r, s, v, a.reason)
					}
					refusedN++
				}
				continue
			}
			for _, v := range []string{"https://nas" + c + "local/dav/", "https://alice" + c + "2024/pw@nas.example/"} {
				if a := readAddress(v, s.name); a.reason != reasonLookalike {
					t.Errorf("%U in the server part of %s %q: got %q, want lookalike", r, s, v, a.reason)
				}
				refusedN++
			}
			for _, folder := range []string{"a" + c + "b", c, "x " + c + " y", "名" + c + "前"} {
				for _, v := range []string{
					"https://nas.example/dav/" + folder + "/",
					"https://nas.example/files/alice@example.com/" + folder + "/",
					"https://nas.example/" + folder + "/c@d/",
					"https://alice:pw@nas.example/" + folder + "/",
				} {
					if a := readAddress(v, s.name); a.reason == reasonLookalike {
						t.Errorf("%U in a folder of %s %q: refused as a look-alike", r, s, v)
					}
					acceptedN++
				}
			}
		}
	}
	t.Logf("%d characters: %d server-part values refused, %d folder values not refused as look-alikes", len(chars), refusedN, acceptedN)
}

// separatorLookalikes: every character that looks like : / ? or # and not
// @, generated from Unicode (each whose NFKC form differs from it and holds
// one of them) and from the rule's own list of those NFKC leaves alone.
func separatorLookalikes() []rune {
	var out []rune
	for r := rune(0x80); r <= unicode.MaxRune; r++ {
		if r >= 0xd800 && r <= 0xdfff {
			continue
		}
		n := norm.NFKC.String(string(r))
		if n != string(r) && strings.ContainsAny(n, ":/?#") && !strings.Contains(n, "@") {
			out = append(out, r)
		}
	}
	for r, shape := range shapeLookalikes {
		if strings.ContainsAny(shape, ":/?#") {
			out = append(out, r)
		}
	}
	return out
}

// TestLoginInFirstFolder: a login typed after a separator, where the server
// part ends before it (https://CORP/alice:pw@nas/), is refused in every
// address setting: generated from user names, every colon and colon
// look-alike, passwords (one with a / that runs past the first folder),
// the separators / ? #, hosts, with and without https://. The other way:
// folder names in many scripts with a colon and no @ after it, with an @
// and no colon, or with both deeper than the first folder, are not read as
// a login, and are accepted as a WebDAV address.
func TestLoginInFirstFolder(t *testing.T) {
	setup()
	colons := []rune{':'}
	for _, r := range separatorLookalikes() {
		if shape := shapeLookalikes[r]; shape == ":" || strings.Contains(norm.NFKC.String(string(r)), ":") {
			colons = append(colons, r)
		}
	}
	settings := genSettings(t)
	refused, values := 0, 0
	for _, colon := range colons {
		for _, user := range []string{"alice", "j.smith", "CORP\\bob"} {
			passes := []string{"QZQpw7", "2024"}
			if colon == ':' {
				// A password with a / runs past the first folder; after a
				// look-alike colon the @ must be in the first folder.
				passes = append(passes, "p/QZQ8")
			}
			for _, pass := range passes {
				for _, sep := range []string{"/", "?", "#"} {
					for _, host := range []string{"CORP", "nas.local", "192.0.2.10"} {
						for _, scheme := range []string{"https://", ""} {
							v := scheme + host + sep + user + string(colon) + pass + "@nas.example/dav"
							if !loginInPath(v) {
								t.Errorf("%q: not read as a login typed after %q", v, sep)
							}
							values++
							for _, s := range settings {
								if s.hostOnly {
									continue
								}
								m := map[string]any{s.name: v}
								if checkSettings(s.ri, m).Reason == "" {
									t.Errorf("%s %q: accepted, the login would be kept in the address", s, v)
								}
								refused++
							}
						}
					}
				}
			}
		}
	}
	accepted := 0
	for _, folder := range []string{
		"notes:2024", "会议：2024", "16:9", "時間:10:30", "Ավարտ։", "סוף׃", "ratio 16∶9", "Ꮳ:Ꮧ",
		"alice@example.com", "team@home", "写真@2024", "사진@여행", "Фото@дача",
		"dav/notes:2024@home", "remote.php/dav/files/alice@example.com/会议：2024", "a/b:c@d", "x/写真：2024@家",
		"写真：2024/alice@example.com", "Ավարտ։/c@d", "16∶9/team@home", "ꓡꓲ ꓟꓲꓽ/a@b",
	} {
		for _, host := range []string{"nas.example", "nas.example:5006", "192.0.2.10"} {
			v := "https://" + host + "/" + folder + "/"
			if loginInPath(v) {
				t.Errorf("%q: read as a login", v)
			}
			ri, _ := fs.Find("webdav")
			m := map[string]any{"url": v}
			if r := checkSettings(ri, m).Reason; r != "" && !(strings.Contains(host, ":") && strings.Contains(folder, "@")) {
				t.Errorf("webdav.url %q: refused (%s)", v, r)
			}
			accepted++
		}
	}
	t.Logf("%d logins typed after a separator, refused in %d setting values; %d folder addresses not read as a login", values, refused, accepted)
}
