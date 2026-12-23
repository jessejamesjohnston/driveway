#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Runs the engine's Google Drive checks (TestDriveRules) on a real account:
# that saving over a file leaves one file, that its earlier version is kept,
# and that a save cut off half way, or whose answer is lost, does no harm.
#
#   tools/drive-check.sh
#
# It says what to do, asks for a one-hour access token that reaches only the
# files the check makes itself, and ends in PASSED (exit status 0) or in NOT
# PASSED and why. The token is given to the check alone, in its environment: it
# is never on a command line, in a file or on the screen. The check works in one
# new folder, "Driveway check ...", which goes to the trash at the end, also
# when the check fails or is stopped.
set -euo pipefail
cd "$(dirname "$(readlink -f "$0")")/../engine"
CACHE=${DRIVEWAY_CACHE:-$HOME/.cache/driveway}
export GOPATH=$CACHE/gopath GOFLAGS=-modcacherw GOTOOLCHAIN=local GOWORK=off PATH=$CACHE/go/bin:$PATH

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
stop() { # what went wrong
  printf '\nNOT PASSED: %s\n' "$1" >&2
  exit 1
}

# Built before the token is asked for: its hour starts when Google gives it.
echo "Building the check. Nothing is sent to Google yet."
command -v go >/dev/null || stop "Go isn't here. Run ./build.sh fetch, then this again."
go test -c -o "$work/check" . || stop "the check didn't build (above). Nothing was sent to Google."

cat <<'STEPS'

Get a token, in a browser signed in to the Google account to check with:
  1. Open https://developers.google.com/oauthplayground
  2. In Step 1, in the box "Input your own scopes" under the list, type
       https://www.googleapis.com/auth/drive.file
     and choose Authorize APIs. Pick the account and allow it.
  3. In Step 2, choose Exchange authorization code for tokens.
  4. Copy what is in the box "Access token" (not "Refresh token"). The page moves
     on to Step 3 after a few seconds: click Step 2 to see the box again.

STEPS
token=
IFS= read -rsp 'Paste the access token (it stays hidden) and press Enter: ' token || true
echo
token=${token//[[:space:]]/}
case $token in
  '') stop "no token was pasted. Nothing was sent to Google." ;;
  1//*) stop "that is the refresh token. Copy the one in the box \"Access token\". Nothing was sent to Google." ;;
  4/*) stop "that is the authorization code. Do step 3, then copy the access token. Nothing was sent to Google." ;;
esac

# check TEST: runs one test on the real account. What it says goes to $work/log,
# which parts are done to the screen, and the token to neither.
check() {
  DRIVEWAY_DRIVE_TOKEN=$token "$work/check" -test.run "^$1\$" -test.v -test.timeout 20m </dev/null 2>&1 |
    while IFS= read -r line; do
      line=${line//"$token"/[token]}
      printf '%s\n' "$line" >>"$work/log"
      case $line in
        "=== RUN "*/*) line=${line#*/} && printf '  checking: %s\n' "${line//_/ }" ;;
        *"--- "*:*/*) line=${line#*--- } && printf '  %s: %s\n' "${line%%:*}" "$(tr _ ' ' <<<"${line#*/}")" ;;
      esac
    done
}

tidy() {
  if check TestDriveRulesTidy >/dev/null && grep -q '^--- PASS: TestDriveRulesTidy' "$work/log"; then
    echo "The folder it worked in is in that Drive's trash."
  else
    echo "Couldn't make sure the check's folder is gone: in Google Drive, look for a folder called" \
      "\"Driveway check\" and some letters, and delete it."
  fi
}

trap 'echo; echo "Stopping."; tidy; stop "it was stopped before the end."' INT TERM
echo "Checking. It takes a few minutes, and the results come at the end."
: >"$work/log"
status=0
check TestDriveRules || status=$?
trap - INT TERM
cp "$work/log" "$work/rules"
if ((status == 0)) && grep -q '^--- PASS: TestDriveRules ' "$work/rules" && ! grep -q -- '--- \(FAIL\|SKIP\)' "$work/rules"; then
  tidy
  printf '\nPASSED: Google Drive keeps the rules that saving in Driveway counts on (%s parts).\n' \
    "$(grep -c '^ *--- PASS: TestDriveRules/' "$work/rules")"
  exit 0
fi
echo "What it said:"
grep -E '^ *([a-z_]+\.go:[0-9]+:|--- FAIL)|^(panic|fatal)' "$work/rules" || tail -20 "$work/rules"
if grep -q 'Google answered 401' "$work/rules"; then
  # Nothing can be tidied with this token either.
  grep -q -- '--- PASS: TestDriveRules/' "$work/rules" && tidy
  stop "Google refused the token. It lasts an hour, so get a new one and run this again."
fi
if ! grep -q -- '--- PASS: TestDriveRules/' "$work/rules"; then
  if grep -q 'Google answered 403' "$work/rules"; then
    stop "Google refused the request (above). If it says the token has insufficient scopes, get one for the address in step 2."
  elif ! grep -q 'Google answered' "$work/rules" && grep -q 'Bad Gateway\|Client.Timeout' "$work/rules"; then
    stop "Google couldn't be reached (above). Nothing was checked."
  fi
fi
tidy
stop "a part failed (FAIL above, with the reason). Don't release Driveway until it is understood."
