#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Checks, on an emulator, where the home screen's Add a server and Open Files are with a server
# list longer than the screen (app-standard consistency rule 6). At phone sizes (360 x 640 dp,
# 412 x 915 dp, and 360 dp at 200% text) both are fully on screen before any scrolling, the list
# is longer than what shows, and scrolled to the end the last card is fully visible above them;
# Add a server starts on the bar's start padding and Open Files ends on its end padding (16 dp).
# At a wide window (1280 x 750 dp) they stay inline after the list, as before: off screen at the
# top, right after the last card at the end. Saves a screenshot of each into OUT. Needs the
# debug build installed; replaces the emulator's servers with made-up ones and puts the display
# size, density and text size back afterwards.
#
#   ANDROID_SERIAL=emulator-5554 tools/pinned-actions.sh OUT
set -uo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
[[ -n ${ANDROID_SERIAL:-} ]] || { echo "set ANDROID_SERIAL to the emulator (never a phone in use)" >&2; exit 2; }
[[ $ANDROID_SERIAL == emulator-* ]] || { echo "ANDROID_SERIAL must be an emulator" >&2; exit 2; }
OUT=${1:?OUT}
mkdir -p "$OUT"
PKG=com.merrimentlabs.driveway
N=16
fail=0
restore() {
  adb shell wm size reset >/dev/null; adb shell wm density reset >/dev/null
  adb shell settings put system font_scale 1.0
}
trap restore EXIT

adb shell pm grant $PKG android.permission.ACCESS_LOCAL_NETWORK 2>/dev/null || true
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS 2>/dev/null || true
WAIT=20 tools/act.sh clear x >/dev/null
WAIT=20 tools/act.sh found x list none >/dev/null
for i in $(seq 1 $N); do
  WAIT=20 tools/act.sh add "s-pin$i" label "Server $i" backend nfs params '{"host":"nas.example","port":"2050","export":"/"}' >/dev/null
done

# name, display size, density, font scale, pinned or inline
SIZES=(
  "phone-360 1080x1920 480 1.0 pinned"
  "phone-412x915 1080x2400 420 1.0 pinned"
  "phone-360-200pct 1080x1920 480 2.0 pinned"
  "wide-1280x750 1920x1200 240 1.0 inline"
)

dump() { adb exec-out uiautomator dump /dev/tty > "$OUT/.dump.xml"; }
judge() { # name mode at(top|end)
  python3 - "$1" "$2" "$3" "$OUT/.dump.xml" "$N" "$DENS" <<'PY'
import re, sys, xml.etree.ElementTree as ET
name, mode, at, path, n, dens = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], int(sys.argv[5]), int(sys.argv[6])
x = open(path, encoding="utf-8").read(); x = x[x.find("<?xml"):x.rfind("</hierarchy>") + 12]
nodes = [m for m in ET.fromstring(x).iter("node") if m.get("package") == "com.merrimentlabs.driveway"]
box = lambda m: tuple(map(int, re.findall(r"\d+", m.get("bounds"))))
screen = box(nodes[0])
dp = dens / 160
def find(text):
    for m in nodes:
        if (m.get("text") or "") == text or (m.get("content-desc") or "") == text:
            return box(m)
def whole(b):  # fully on screen: a button at its full height (40 dp at least), inside the window
    return b is not None and b[3] - b[1] >= 40 * dp and b[1] >= screen[1] and b[3] <= screen[3]
add, files, last = find("Add a server"), find("Open Files"), None
tallest = 0
for m in nodes:
    t = m.get("text") or ""
    if t == "Server %d" % n:
        last = box(m)
    if re.fullmatch(r"Server \d+", t):
        tallest = max(tallest, box(m)[3] - box(m)[1])
# The last card's name at its full height: as tall as the tallest name on screen (a name clipped
# by the scrolling edge is shorter).
full = lambda b: b is not None and tallest > 0 and b[3] - b[1] >= tallest
why = []
margin = round(16 * dp)
if mode == "pinned":
    if not whole(add): why.append("Add a server not fully on screen: %s" % (add,))
    if not whole(files): why.append("Open Files not fully on screen: %s" % (files,))
    if add and abs(add[0] - (screen[0] + margin)) > 2: why.append("Add a server doesn't start on the 16 dp margin (%d)" % add[0])
    if files and abs(files[2] - (screen[2] - margin)) > 2: why.append("Open Files doesn't end on the 16 dp margin (%d, want %d)" % (files[2], screen[2] - margin))
    if at == "top" and full(last):
        why.append("the list is not longer than the screen (the last card shows unscrolled)")
    if at == "end":
        if not full(last): why.append("the last card is not fully on screen at the end: %s" % (last,))
        elif add and last[3] > min(add[1], files[1] if files else add[1]): why.append("the last card (%s) is under the buttons (%s)" % (last, add))
else:
    if at == "top" and whole(add): why.append("Add a server is on screen before scrolling: it moved out of the list")
    if at == "end":
        if not whole(add): why.append("Add a server not on screen at the end of the list")
        elif not full(last) or add[1] < last[3]: why.append("Add a server is not right after the last card (%s, %s)" % (add, last))
        elif files is None or files[0] - add[2] > 24 * dp: why.append("Open Files is not right beside Add a server (%s, %s)" % (add, files))
print(("PASS " if not why else "FAIL ") + name + "/" + at + ("" if not why else ": " + "; ".join(why)))
sys.exit(1 if why else 0)
PY
}

for size in "${SIZES[@]}"; do
  read -r sname disp DENS scale mode <<<"$size"
  adb shell wm size "$disp" >/dev/null
  adb shell wm density "$DENS" >/dev/null
  adb shell settings put system font_scale "$scale"
  adb shell am force-stop $PKG
  adb shell am start -W --user current -n $PKG/.MainActivity >/dev/null
  sleep 3
  dump; adb exec-out screencap -p > "$OUT/$sname-top.png"
  judge "$sname" "$mode" top || fail=1
  W=${disp%x*} H=${disp#*x}
  for _ in 1 2 3 4 5 6 7 8; do adb shell input swipe $((W / 2)) $((H * 6 / 10)) $((W / 2)) $((H * 2 / 10)) 150; done
  sleep 2
  dump; adb exec-out screencap -p > "$OUT/$sname-end.png"
  judge "$sname" "$mode" end || fail=1
done
adb shell am force-stop $PKG
rm -f "$OUT/.dump.xml"
exit $fail
