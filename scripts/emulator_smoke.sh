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

wait_list() {
  local endpoint=$1
  for _ in $(seq 1 20); do
    if curl -fsS -u "opencode:$password" "http://127.0.0.1:14096/api/$endpoint" -o "$endpoint.json" 2>/dev/null \
      && grep -q '"data":\[' "$endpoint.json" \
      && ! grep -q '"data":\[\]' "$endpoint.json"; then
      return 0
    fi
    sleep 1
  done
  echo "/api/$endpoint did not return a populated list"
  cat "$endpoint.json" 2>/dev/null || true
  return 1
}
wait_list model
echo "--- /api/model ---"
head -c 400 model.json
echo
wait_list agent
echo "--- /api/agent ---"
head -c 400 agent.json
echo
grep -q '"mode":"primary"' agent.json

adb shell uiautomator dump /sdcard/ui.xml >/dev/null
adb shell cat /sdcard/ui.xml > ui.xml
grep -q 'text="Ponecode"' ui.xml
grep -q 'server lokal: siap' ui.xml
grep -q 'Mau mengerjakan apa?' ui.xml

coords=$(python3 scripts/tap_text.py ui.xml "Atur")
adb shell input tap $coords
sleep 2
adb shell uiautomator dump /sdcard/settings.xml >/dev/null
adb shell cat /sdcard/settings.xml > settings.xml
if ! grep -q 'text="Pengaturan"' settings.xml; then
  echo "settings dialog did not open; dumping UI"
  cat settings.xml
  exit 1
fi
grep -q 'text="Pilih model"' settings.xml
grep -q 'text="Pilih agen"' settings.xml
found=0
for _ in $(seq 1 5); do
  adb shell input swipe 540 1600 540 800 300
  sleep 1
  adb shell uiautomator dump /sdcard/settings-bottom.xml >/dev/null
  adb shell cat /sdcard/settings-bottom.xml > settings-bottom.xml
  if grep -q 'text="Impor JSON"' settings-bottom.xml; then
    found=1
    break
  fi
done
if [ "$found" != "1" ]; then
  echo "import control not reachable; dumping UI"
  cat settings-bottom.xml
  exit 1
fi
echo "emulator smoke passed"
