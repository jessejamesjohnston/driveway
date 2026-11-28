#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Checks, on an emulator, that a refused field's sentence is visible directly under the field, the
# moment it is refused: on leaving the field (Tab) and on Connect (Ctrl+S), at phone, tablet and
# laptop sizes, the laptop ones in a desktop (freeform) window as on a Googlebook, and on a tablet
# in landscape with the on-screen keyboard up (the case must see the keyboard). Saves a
# screenshot of each into OUT. Needs the debug build installed and the emulator's display free to
# resize (it is put back afterwards).
#
#   ANDROID_SERIAL=emulator-5554 tools/refusal-visible.sh OUT
#   ONLY=tablet-landscape-keyboard ANDROID_SERIAL=emulator-5554 tools/refusal-visible.sh OUT   (one size)
#
# Prints PASS/FAIL per case; exit status 1 if any fails. A case passes when the sentence is on
# screen once (one announcement), starts within a few lines below the field it is about, and ends
# above the window's bottom edge and the on-screen keyboard.
set -uo pipefail
cd "$(dirname "$(readlink -f "$0")")/.."
[[ -n ${ANDROID_SERIAL:-} ]] || { echo "set ANDROID_SERIAL to the emulator (never a phone in use)" >&2; exit 2; }
[[ $ANDROID_SERIAL == emulator-* ]] || { echo "ANDROID_SERIAL must be an emulator" >&2; exit 2; }
OUT=${1:?OUT}
mkdir -p "$OUT"
PKG=com.merrimentlabs.driveway
fail=0

read -r SIZE0 < <(adb shell wm size | awk '/Override/ {print $NF; exit} /Physical/ {p=$NF} END {if (p) print p}')
read -r DENSITY0 < <(adb shell wm density | awk '/Override/ {print $NF; exit} /Physical/ {p=$NF} END {if (p) print p}')
restore() { adb shell wm size reset >/dev/null; adb shell wm density reset >/dev/null; }
trap restore EXIT

# size name, display size, density, window bounds (left top right bottom in pixels) or "full",
# and "keyboard" where the on-screen keyboard must be up (a Pixel Tablet in landscape)
SIZES=(
  "phone 1080x2400 420 full"
  "tablet 2560x1600 320 full"
  "tablet-landscape-keyboard 2560x1600 320 full keyboard"
  "laptop-maximized 1920x1200 240 full"
  "laptop-window 1920x1200 240 240,120,1680,1100"
  "laptop-small-window 1920x1200 240 360,180,1440,840"
)
# case name, backend, field label, typed value, sentence
CASES=(
  "webdav-login|webdav|Address|https://CORP/alice:secret@nas.example/|Type the user name and password in User name and Password, not in Address"
  "sftp-login|sftp|Server|alice:secret@nas|Type just the server's name or address here, without the user name or password before the @"
)

open_form() { # backend window
  adb shell am force-stop $PKG
  adb shell am start --windowingMode "$([[ $2 == full ]] && echo 1 || echo 5)" -n $PKG/.MainActivity >/dev/null
  sleep 2
  WAIT=6 tools/act.sh open x screen form backend "$1" label "Refusal check" >/dev/null 2>&1
  sleep 2
  if [[ $2 != full ]]; then
    # The form's own window (act.sh may have brought Driveway forward in a task of its own), at
    # the given bounds, as a person would size it.
    local task
    task=$(adb shell dumpsys activity activities | sed -n "s/.*ActivityRecord{[0-9a-f]* u0 $PKG\/.ServerActivity t\([0-9]*\)}.*/\1/p" | head -1)
    adb shell am task resize "$task" ${2//,/ } >/dev/null
    sleep 3
  fi
}

# The field that follows the label (the label just above it), tapped and typed into.
type_into() { # label value
  local xy
  xy=$(adb exec-out uiautomator dump /dev/tty | python3 -c '
import re, sys, xml.etree.ElementTree as ET
x = sys.stdin.read(); x = x[x.find("<?xml"):x.rfind("</hierarchy>") + 12]
ns = list(ET.fromstring(x).iter("node"))
label = sys.argv[1]
for i, n in enumerate(ns):
    if (n.get("text") or "") == label:
        for m in ns[i + 1:]:
            if m.get("class") == "android.widget.EditText":
                l, t, r, b = map(int, re.findall(r"\d+", m.get("bounds")))
                print((l + r) // 2, (t + b) // 2); sys.exit()
            if m.get("class") == "android.widget.TextView" and m.get("text"):
                break  # a section heading of the same name: another label comes first
' "$1")
  [[ -n $xy ]] || return 1
  adb shell input tap $xy
  adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_A
  adb shell input keyevent KEYCODE_DEL
  adb shell input text "$(printf %s "$2" | sed 's/ /%s/g')"
}

check() { # name value sentence [keyboard]
  local dump ime
  dump=$(adb exec-out uiautomator dump /dev/tty)
  ime=$(adb shell dumpsys window | sed -n 's/.*InsetsSource id=[0-9]* type=ime frame=\[[0-9]*,\([0-9]*\)\]\[[0-9]*,[0-9]*\] visibleFrame=.* visible=true.*/\1/p' | head -1)
  printf %s "$dump" > "$OUT/.dump.xml"
  python3 - "$1" "$2" "$3" "${ime:-}" "$OUT/.dump.xml" "${4:-}" <<'PY'
import re, sys, xml.etree.ElementTree as ET
name, value, sentence, ime, path, keyboard = sys.argv[1:7]
x = open(path, encoding="utf-8").read(); x = x[x.find("<?xml"):x.rfind("</hierarchy>") + 12]
nodes = list(ET.fromstring(x).iter("node"))
box = lambda n: tuple(map(int, re.findall(r"\d+", n.get("bounds"))))
app = [n for n in nodes if n.get("package") == "com.merrimentlabs.driveway"]
window = box(app[0]) if app else (0, 0, 10**6, 10**6)
bottom = min(window[3], int(ime)) if ime else window[3]
field = [n for n in app if n.get("class") == "android.widget.EditText" and (n.get("text") or "").startswith(value[:12])]
said = [n for n in app if (n.get("text") or "") == sentence]
why = []
if keyboard and not ime: why.append("the on-screen keyboard is not up")
if not field: why.append("no field holds the typed value")
if len(said) != 1: why.append("the sentence is on screen %d times" % len(said))
if field and said:
    f, s = box(field[0]), box(said[0])
    gap = s[1] - f[3]
    if gap < -2 or gap > 3 * (f[3] - f[1]): why.append("the sentence is not under its field (field %s, sentence %s)" % (f, s))
    if s[3] > bottom: why.append("the sentence ends at %d, below the visible area (%d)" % (s[3], bottom))
    if s[1] < window[1]: why.append("the sentence starts above the window")
print(("PASS " if not why else "FAIL ") + name + ("" if not why else ": " + "; ".join(why)))
sys.exit(1 if why else 0)
PY
}

for size in "${SIZES[@]}"; do
  read -r sname disp dens win kb <<<"$size"
  [[ -z ${ONLY:-} || $sname == "$ONLY" ]] || continue
  adb shell wm size "$disp" >/dev/null
  adb shell wm density "$dens" >/dev/null
  sleep 2
  for c in "${CASES[@]}"; do
    IFS='|' read -r cname backend label value sentence <<<"$c"
    for action in leave connect; do
      open_form "$backend" "$win"
      if ! type_into "$label" "$value"; then echo "FAIL $sname/$cname/$action: no $label field"; fail=1; continue; fi
      if [[ $action == leave ]]; then adb shell input keyevent TAB; else adb shell input keycombination KEYCODE_CTRL_LEFT KEYCODE_S; fi
      sleep 2
      adb exec-out screencap -p > "$OUT/$sname-$cname-$action.png"
      check "$sname/$cname/$action" "$value" "$sentence" "${kb:-}" || fail=1
    done
  done
done
adb shell am force-stop $PKG
rm -f "$OUT/.dump.xml"
exit $fail
