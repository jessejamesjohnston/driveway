#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Build and sign a Driveway release APK from a clean checkout of a tag, then verify it.
#
#   scripts/release.sh v0.3.0            build, sign and verify
#   scripts/release.sh --verify <apk>    verify an APK only (its recorded commit is not compared)
#   scripts/release.sh --check-tag <tag> check the tag only (as a release does first)
#
# You supply the key, through the environment:
#   DRIVEWAY_KEYSTORE        the keystore file (PKCS12 or JKS). Default: ~/.config/driveway/keystore.jks.
#   DRIVEWAY_KEY_ALIAS       the key's alias. Optional when the keystore holds one key (it is used
#                            whatever its alias), or a key named driveway.
#   DRIVEWAY_KEYSTORE_PASS   the password, used for the store and the key. If unset, the script
#                            asks for it (so it needs a terminal).
#   DRIVEWAY_ALLOWED_SIGNERS an ssh-keygen allowed-signers file listing the release key.
#                            Default: git's gpg.ssh.allowedSignersFile.
#   DRIVEWAY_TAG_KEY         the fingerprint (SHA256:...) of the SSH key that must have signed the
#                            tag. Default: the key that signs the published Driveway tags.
#   DRIVEWAY_EXPECTED_CERT   the SHA-256 of the certificate the APK must be signed with. Default:
#                            the certificate of the published Driveway releases. Set it to your own
#                            certificate when you sign with your own key. Either form printed
#                            for it works: uppercase pairs with colons (keytool) or lowercase
#                            hex with none (apksigner).
#
# The tag must be a tag object made for this tag's own name, carrying an SSH signature by the
# DRIVEWAY_TAG_KEY key that verifies against the allowed-signers file; the script refuses anything
# else (see check_tag below), before it reads the keystore and again just before it writes
# dist/, so a tag moved during the build is refused too.
#
# The release machine and its environment are trusted. The tag check guards against building a
# wrong, unsigned or stranger-signed tag, not against a compromised machine: whoever controls PATH
# or the environment here (a fake grep or sed, the interpreter this script runs under) controls
# the build anyway. git and ssh-keygen are still run by absolute paths and shell functions are
# cleared, so a stray program or function of those names can't pass a tag by mistake.
# The password and the alias are checked against the keystore, and the password must unlock the
# key, before anything is cloned or built, so a wrong one fails at once.
# The tag's commit is fetched into a temporary directory and built there with ./build.sh, so uncommitted
# changes and untracked files in this checkout never reach the release, and the commit recorded
# inside the APK (META-INF/version-control-info.textproto) is the tag's. The password reaches
# build.sh only through the environment: it is never printed, never put on a command line and
# never written to disk. The toolchain comes from ./build.sh fetch, as for any build.
#
# Output in dist/: driveway-<version>.apk and SHA256SUMS. Nothing lands there unless the build
# succeeds and every check passes.
set -euo pipefail

# The SSH key that signs official release tags, by its fingerprint (ssh-keygen -lf).
OFFICIAL_TAG_KEY="SHA256:sxKlr/5ruHyIbd2mZcZCEW4L0hVedAq35LioP5GuUBE"
EXPECTED_TAG_KEY="${DRIVEWAY_TAG_KEY:-$OFFICIAL_TAG_KEY}"
[[ "$EXPECTED_TAG_KEY" =~ ^SHA256:[A-Za-z0-9+/]{43}$ ]] \
    || { echo "release: DRIVEWAY_TAG_KEY is not an SSH key fingerprint (SHA256:... as ssh-keygen -lf prints it)" >&2; exit 1; }
OFFICIAL_CERT="C5:19:F7:89:47:10:A0:7D:A2:F0:18:88:7C:93:9F:A6:55:27:9F:4C:56:B2:39:F3:DB:9F:3F:D0:70:EC:07:9E"
# One form for a certificate digest, whichever was given: uppercase pairs joined by colons.
cert_form() { tr -d ': \t' <<<"$1" | tr 'a-f' 'A-F' | sed 's/../&:/g; s/:$//'; }
EXPECTED_CERT="$(cert_form "${DRIVEWAY_EXPECTED_CERT:-$OFFICIAL_CERT}")"
[[ "$EXPECTED_CERT" =~ ^([0-9A-F]{2}:){31}[0-9A-F]{2}$ ]] \
    || { echo "release: DRIVEWAY_EXPECTED_CERT is not a SHA-256 digest (64 hex digits, with or without colons)" >&2; exit 1; }
VCS_ENTRY=META-INF/version-control-info.textproto

die() { echo "release: $*" >&2; exit 1; }

# No shell function stands in for a command this script runs (an exported function named git or
# ssh-keygen would otherwise run in their place).
unset -f git ssh-keygen grep sed awk tr head tail sort paste mktemp rm cp mkdir ls cat keytool \
    unzip apksigner sha256sum shasum basename dirname
# git and ssh-keygen, which decide whether a signature is good, by absolute paths found once in
# system directories only (type -P looks for a file, never a function or an alias), so a program of
# the same name earlier on PATH is never run for them.
SAFE_PATH=/usr/bin:/bin:/usr/sbin:/sbin
GIT="$(PATH="$SAFE_PATH" type -P git)" && [[ "$GIT" == /* ]] || die "no git in $SAFE_PATH"
SSH_KEYGEN="$(PATH="$SAFE_PATH" type -P ssh-keygen)" && [[ "$SSH_KEYGEN" == /* ]] || die "no ssh-keygen in $SAFE_PATH"

# apksigner: the one on PATH (Debian's apksigner package), else the newest SDK build-tools, the
# same order build.sh uses. Looked up when an APK is verified, so --check-tag needs no SDK.
find_apksigner() {
    local sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
    if command -v apksigner >/dev/null; then
        APKSIGNER="$(command -v apksigner)"
    else
        APKSIGNER="$( (ls -d "$sdk"/build-tools/* 2>/dev/null || true) | sort -V | tail -1)/apksigner"
        [[ -x "$APKSIGNER" ]] || die "no apksigner: sudo apt install apksigner, or set ANDROID_HOME to an SDK with build-tools"
    fi
}

# Every check a release APK must pass. $2, when given, is the commit the APK must record.
# Prints what it checked; returns non-zero on any failure.
verify() {
    local apk="$1" want="${2:-}" fail=0 out rc sha dn rev libs dex found
    [[ -f "$apk" ]] || die "no APK at $apk"
    find_apksigner

    echo "== Signature"
    # One apksigner run: its exit status says whether the signature verifies at all (a modified
    # APK does not), and its output names the signing certificate.
    rc=0
    out="$("$APKSIGNER" verify --verbose --print-certs "$apk" 2>&1)" || rc=$?
    if (( rc != 0 )); then
        echo "  the signature does not verify (the APK was modified after signing, or is not signed)" >&2
        sed -n 's/^ERROR: /  apksigner: /p' <<<"$out" | head -3 >&2
        return 1
    fi
    grep -E "^Verified using|^Verifies" <<<"$out" || true
    sha=$(cert_form "$(sed -n 's/^.*[Ss]igner.* certificate SHA-256 digest: //p' <<<"$out" | head -1)")
    dn=$(sed -n 's/^.*[Ss]igner.* certificate DN: //p' <<<"$out" | head -1)
    echo "Certificate SHA-256: $sha"
    echo "Expected:            $EXPECTED_CERT"
    [[ "$sha" == "$EXPECTED_CERT" ]] || { echo "  not the expected certificate" >&2; fail=1; }
    # build.sh's throwaway test key and Android's debug keys carry these subjects; an APK signed
    # with either must never be published.
    [[ "$dn" != *"CN=Driveway test build"* && "$dn" != *"CN=Android Debug"* ]] \
        || { echo "  signed with a test or debug key ($dn)" >&2; fail=1; }

    echo "== Source commit"
    rev=$(unzip -p "$apk" "$VCS_ENTRY" 2>/dev/null | sed -n 's/^ *revision: "\([0-9a-f]*\)"/\1/p')
    if [[ -z "$rev" ]]; then
        echo "  no $VCS_ENTRY naming a commit" >&2; fail=1
    else
        echo "Recorded: $rev"
        if [[ -n "$want" ]]; then
            echo "Tag:      $want"
            [[ "$rev" == "$want" ]] || { echo "  not the tag's commit" >&2; fail=1; }
        fi
    fi

    echo "== Contents"
    # A release never carries the adb test harness that debug builds add. The dex files are
    # extracted to a file first: piping unzip into grep -q under pipefail reads as "not found"
    # whenever grep stops early and unzip dies of SIGPIPE, so the check would pass on an APK that
    # does carry the harness.
    dex=$(mktemp)
    if ! unzip -p "$apk" 'classes*.dex' > "$dex" 2>/dev/null || [[ ! -s "$dex" ]]; then
        echo "  could not read classes.dex" >&2; fail=1
    else
        grep -aq 'com/merrimentlabs/driveway/Harness;' "$dex" && found=0 || found=$?
        case "$found" in
            0) echo "  the debug-only test harness is in classes.dex" >&2; fail=1 ;;
            1) echo "no test harness" ;;
            *) echo "  could not search classes.dex" >&2; fail=1 ;;
        esac
    fi
    rm -f "$dex"
    libs=$(unzip -Z1 "$apk" 'lib/*' 2>/dev/null | sort | paste -sd' ' -)
    echo "native code: $libs"
    [[ "$libs" == "lib/arm64-v8a/libgojni.so lib/x86_64/libgojni.so" ]] || { echo "  unexpected native code" >&2; fail=1; }

    return "$fail"
}

if [[ "${1:-}" == "--verify" ]]; then
    verify "${2:-}" || die "verification FAILED"
    echo "release: verified"
    exit 0
fi

REPO="$(cd "$(dirname "$0")/.." && pwd)"

# The release-tag check. Builds nothing and reads no keystore; run first, and again just before
# anything is written to dist/. Only a tag signed with the release-tag key passes:
# 1. it is a tag object (a lightweight tag carries no signature);
# 2. the object names this tag, so a signed tag made for another version cannot be moved here;
# 3. its signature is an SSH signature. An OpenPGP or X.509 block anywhere in the tag is refused
#    before git sees it, because git would check one against whatever keyring the releaser has;
# 4. git verify-tag accepts it against the allowed-signers file (DRIVEWAY_ALLOWED_SIGNERS, else
#    git's gpg.ssh.allowedSignersFile). git asks ssh-keygen (-Y find-principals, then -Y verify in
#    the "git" namespace at the tag's own date), so the file is read as ssh-keygen documents it,
#    options such as namespaces="git" included, and the signer is found by its key, never by
#    git's user.email;
# 5. the signing key's fingerprint is EXPECTED_TAG_KEY.
# Prints the key and the principal that signed. Sets TAG_OBJECT and TAG_COMMIT.
check_tag() {
    local text named signers verified good principal key
    # The tag is always named in full (refs/tags/<tag>), and a branch of the same name is refused,
    # so nothing here or in a later checkout can take the branch for the tag.
    "$GIT" -C "$REPO" rev-parse -q --verify "refs/tags/$TAG" >/dev/null || die "no tag $TAG in $REPO"
    ! "$GIT" -C "$REPO" show-ref -q --verify "refs/heads/$TAG" \
        || die "a branch is also named $TAG; rename or delete it, so the tag cannot be mistaken for it"
    TAG_OBJECT="$("$GIT" -C "$REPO" rev-parse -q --verify "refs/tags/$TAG")"
    [[ "$("$GIT" -C "$REPO" cat-file -t "$TAG_OBJECT")" == tag ]] || die "tag $TAG is a lightweight tag, so it carries no signature"
    text="$("$GIT" -C "$REPO" cat-file tag "$TAG_OBJECT")"
    named="$(sed -n '1,/^$/s/^tag //p' <<<"$text")"
    [[ "$named" == "$TAG" ]] || die "the tag object at $TAG was made for another name ($named)"
    ! grep -qE -- '^-----BEGIN (PGP SIGNATURE|PGP MESSAGE|SIGNED MESSAGE)-----' <<<"$text" \
        || die "tag $TAG carries an OpenPGP or X.509 signature, which this script does not accept (only SSH)"
    grep -qx -- '-----BEGIN SSH SIGNATURE-----' <<<"$text" || die "tag $TAG has no SSH signature (it is unsigned)"
    signers="${DRIVEWAY_ALLOWED_SIGNERS:-$("$GIT" -C "$REPO" config --type=path --get gpg.ssh.allowedSignersFile || true)}"
    [[ -n "$signers" && -f "$signers" ]] \
        || die "set gpg.ssh.allowedSignersFile (git config) or DRIVEWAY_ALLOWED_SIGNERS to the file of keys allowed to sign release tags"
    # The verifier is forced to the system's ssh-keygen: a gpg.ssh.program in any git config, or an
    # ssh-keygen earlier on PATH, could otherwise make git use a program that calls every signature
    # good.
    verified="$("$GIT" -C "$REPO" -c gpg.format=ssh -c gpg.ssh.program="$SSH_KEYGEN" \
        -c gpg.ssh.allowedSignersFile="$signers" verify-tag --raw "$TAG_OBJECT" 2>&1)" \
        || die "the SSH signature on tag $TAG does not verify against $signers (a key it does not list, or an altered tag)"
    # ssh-keygen reports: Good "git" signature for <principal> with <TYPE> key SHA256:<fingerprint>
    # (a certificate adds its ID and CA after the fingerprint). Without a listed principal git
    # still reports a good signature, but not "for" anyone, and that is refused.
    good="$(grep -m1 '^Good "git" signature for .* with [^ ]* key SHA256:' <<<"$verified" || true)"
    principal="$(sed -n 's/^Good "git" signature for \(.*\) with [^ ]* key SHA256:.*$/\1/p' <<<"$good")"
    key="$(sed -n 's/^Good "git" signature for .* with [^ ]* key \(SHA256:[A-Za-z0-9+/]*\).*$/\1/p' <<<"$good")"
    [[ -n "$principal" && -n "$key" ]] || die "tag $TAG is signed by a key that $signers does not list"
    [[ "$key" == "$EXPECTED_TAG_KEY" ]] \
        || die "tag $TAG is signed by $key ($principal), not by the release-tag key $EXPECTED_TAG_KEY (set DRIVEWAY_TAG_KEY to build with your own key)"
    TAG_COMMIT="$("$GIT" -C "$REPO" rev-parse "$TAG_OBJECT^{commit}")"
    echo "release: tag $TAG is signed by $key, listed for $principal in $signers"
}

if [[ "${1:-}" == "--check-tag" ]]; then
    TAG="${2:-}"
    [[ -n "$TAG" ]] || { echo "usage: scripts/release.sh --check-tag <tag>" >&2; exit 2; }
    check_tag
    echo "release: tag $TAG passes the release-tag check (commit $TAG_COMMIT)"
    exit 0
fi

TAG="${1:-}"
[[ -n "$TAG" ]] || { echo "usage: scripts/release.sh <tag> | --verify <apk> | --check-tag <tag>" >&2; exit 2; }
check_tag

STORE="${DRIVEWAY_KEYSTORE:-${DRIVEWAY_KEYS:-$HOME/.config/driveway}/keystore.jks}"
[[ -f "$STORE" ]] || die "no keystore at $STORE (set DRIVEWAY_KEYSTORE to your keystore file)"
STORE="$(cd "$(dirname "$STORE")" && pwd)/$(basename "$STORE")"

if [[ -z "${DRIVEWAY_KEYSTORE_PASS:-}" ]]; then
    [[ -t 0 ]] || die "set DRIVEWAY_KEYSTORE_PASS or run this in a terminal"
    read -rsp "Keystore password: " DRIVEWAY_KEYSTORE_PASS; echo >&2
fi
[[ -n "$DRIVEWAY_KEYSTORE_PASS" ]] || die "empty keystore password"
export DRIVEWAY_KEYSTORE_PASS
# Fail before the build if the password or alias is wrong. keytool reads the password from the
# environment, and runs in English so its listing can be parsed the same way everywhere. The
# locale is left alone: Java decodes the password in the locale's character set, as apksigner will
# when it signs, so a password with non-ASCII characters checks out here exactly when it works there.
keytool_en() { keytool -J-Duser.language=en -J-Duser.country=US "$@"; }
KEYS="$(keytool_en -list -keystore "$STORE" -storepass:env DRIVEWAY_KEYSTORE_PASS 2>/dev/null)" \
    || die "the keystore or its password did not check out"
# "alias, date, PrivateKeyEntry," per key. Keystores store aliases in lowercase.
ALIASES="$(sed -n 's/^\([^,]*\),.*PrivateKeyEntry.*/\1/p' <<<"$KEYS")"
[[ -n "$ALIASES" ]] || die "no private key in the keystore"
if [[ -n "${DRIVEWAY_KEY_ALIAS:-}" ]]; then
    ALIAS="$DRIVEWAY_KEY_ALIAS"
    # Keystore lookups ignore case, so MyKey names the key listed as mykey.
    grep -qixF "$ALIAS" <<<"$ALIASES" || die "no key named '$ALIAS' in the keystore (it holds: $(paste -sd, - <<<"$ALIASES"))"
elif [[ "$(grep -c . <<<"$ALIASES")" == 1 ]]; then
    ALIAS="$ALIASES"
elif grep -qixF driveway <<<"$ALIASES"; then
    ALIAS=driveway
else
    die "the keystore holds several keys ($(paste -sd, - <<<"$ALIASES")); set DRIVEWAY_KEY_ALIAS to one"
fi
# The build unlocks the key with the same password. Unlocking the key proves it (the request
# keytool writes is thrown away).
keytool_en -certreq -keystore "$STORE" -alias "$ALIAS" -storepass:env DRIVEWAY_KEYSTORE_PASS \
    -keypass:env DRIVEWAY_KEYSTORE_PASS >/dev/null 2>&1 \
    || die "the password does not unlock the key '$ALIAS' (the key's password must equal the keystore's)"
echo "release: signing with key '$ALIAS'"

WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
# The tag's commit, fetched by its id into an empty repository: cloning a signed (annotated) tag
# with --branch makes git warn that the tag "is not a commit", though it checks out the right one.
git init --quiet "$WORK/src"
"$GIT" -C "$WORK/src" fetch --quiet --no-tags --depth 1 "file://$REPO" "$TAG_COMMIT"
"$GIT" -C "$WORK/src" -c advice.detachedHead=false checkout --quiet FETCH_HEAD
cd "$WORK/src"

VERSION="$(sed -n 's/.*android:versionName="\([^"]*\)".*/\1/p' AndroidManifest.xml)"
[[ "$TAG" == "v$VERSION" ]] || die "tag $TAG does not match versionName $VERSION in AndroidManifest.xml (expected v$VERSION)"

echo "release: building $TAG ($("$GIT" rev-parse --short HEAD))"
DRIVEWAY_KEYSTORE="$STORE" DRIVEWAY_KEY_ALIAS="$ALIAS" DRIVEWAY_TEST_KEY= ./build.sh
unset DRIVEWAY_KEYSTORE_PASS

BUILT_APK=build/Driveway.apk
verify "$BUILT_APK" "$TAG_COMMIT" || die "verification FAILED; dist/ left as it was"
FIRST_OBJECT="$TAG_OBJECT"
check_tag
[[ "$TAG_OBJECT" == "$FIRST_OBJECT" ]] || die "tag $TAG moved during the build; dist/ left as it was"

mkdir -p "$REPO/dist"
APK="driveway-$VERSION.apk"
cp "$BUILT_APK" "$REPO/dist/$APK"
cd "$REPO/dist"
if command -v sha256sum >/dev/null; then sha256sum "$APK" > SHA256SUMS; else shasum -a 256 "$APK" > SHA256SUMS; fi
cat SHA256SUMS
ls -l "$APK" | awk '{printf "%s  %.1f MB\n", $NF, $5/1048576}'
echo "release: wrote dist/$APK and dist/SHA256SUMS"
echo "release: certificate SHA-256: $EXPECTED_CERT"
