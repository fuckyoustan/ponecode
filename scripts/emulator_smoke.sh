#!/usr/bin/env bash
set -euo pipefail

apk_path=$(ls -1 apk/*.apk | head -n 1)
echo "installing $apk_path"
adb install -r "$apk_path"

adb logcat -c
adb shell am start -W -n dev.ponecode.app/.MainActivity

ready=0
for _ in $(seq 1 90); do
  if adb logcat -d -s Ponecode:I | grep -q "server siap"; then
    ready=1
    break
  fi
  if adb logcat -d -s Ponecode:I | grep -q "gagal:\|server berhenti\|server tidak merespons"; then
    break
  fi
  sleep 1
done

echo "--- app logcat ---"
adb logcat -d -s Ponecode:I | tail -n 120
if [ "$ready" != "1" ]; then
  echo "server did not become ready on the emulator"
  exit 1
fi

password=$(adb shell run-as dev.ponecode.app cat shared_prefs/ponecode.xml | tr -d '\r' | sed -n 's/.*name="server_password">\([^<]*\)<.*/\1/p')
if [ -z "$password" ]; then
  echo "could not read server password from app preferences"
  exit 1
fi

adb forward tcp:14096 tcp:4096
info=$(curl -fsS -u "opencode:$password" http://127.0.0.1:14096/api/info)
echo "--- /api/info ---"
echo "$info"
echo "$info" | grep -q '"version"'

code=$(curl -s -o session.json -w '%{http_code}' -u "opencode:$password" \
  -H 'content-type: application/json' \
  -d '{"title":"emulator smoke"}' \
  http://127.0.0.1:14096/api/session)
echo "session create HTTP $code"
cat session.json
echo
test "$code" = "200"
grep -q '"id"' session.json

adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb shell cat /sdcard/ui.xml > ui.xml
grep -q 'text="Ponecode"' ui.xml
grep -q 'server lokal: siap' ui.xml
grep -q 'Mau mengerjakan apa?' ui.xml
echo "emulator smoke passed"
