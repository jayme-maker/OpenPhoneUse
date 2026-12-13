#!/usr/bin/env bash
# B2c 기기 증거 — since/root 왕복: 표면 켜기 + get_screen(1차) + 화면 바꾸고 since + root 드릴 + 스탈레프 + 정지.
# 사용: 저장소 루트에서 `bash bench/results/b2c/run.sh`. 로그는 bench/results/b2c/commands.txt.
set -u
export MSYS_NO_PATHCONV=1 # Git Bash가 /sdcard/... 를 C:/Program Files/Git/... 으로 바꿔치는 것을 막는다.
SDK="C:/Users/J/AppData/Local/Android/Sdk"
ADB="$SDK/platform-tools/adb.exe"
B="bench/results/b2c"
URL="http://127.0.0.1:9000/mcp"
LOG="$B/commands.txt"
: > "$LOG"

# run "<라벨>" <명령...> — 명령과 exit, 테일 5줄을 commands.txt에.
run() {
  local label="$1"; shift
  local out rc
  out=$("$@" 2>&1); rc=$?
  { echo "### $label"; echo "\$ $*"; printf '%s\n' "$out" | tail -5; echo "exit=$rc"; } >> "$LOG"
}

# json "<라벨>" <요청본문> <산출파일> — 요청을 req-<파일>에 넣고, 답을 <파일>에, 테일을 로그에.
json() {
  local label="$1" body="$2" out="$3" rc
  printf '%s' "$body" > "$B/req-$out"
  { echo "### $label"; echo "\$ curl -s -X POST $URL -H 'Content-Type: application/json' --data-binary @$B/req-$out"; } >> "$LOG"
  curl -s -X POST "$URL" -H 'Content-Type: application/json' --data-binary "@$B/req-$out" > "$B/$out"
  rc=$?
  { printf '%s\n' "$(head -c 300 "$B/$out")"; echo "exit=$rc bytes=$(wc -c < "$B/$out")"; } >> "$LOG"
}

# text "<산출>" <python 식> — 응답 JSON의 content[0].text(엔벨로프+프로즈)를 파일로.
text() {
  python -I -c 'import json,sys;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["content"][0]["text"];open(sys.argv[2],"w",encoding="utf-8").write(t)' "$1" "$2"
}

# 부팅 기다림 (에뮬레이터는 백그라운드로 이미 떠 있다, -wipe-data 없이).
for i in $(seq 1 100); do
  b=$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
  [ "$b" = "1" ] && break
  sleep 3
done
run "boot" "$ADB" shell getprop sys.boot_completed

# 설치+접근성+깨우기 (S3 가이드 1~4).
run "install" "$ADB" install -r -g app/build/outputs/apk/debug/app-debug.apk
run "accessibility" "$ADB" shell settings put secure enabled_accessibility_services com.phoneuse/com.phoneuse.service.PhoneUseAccessibilityService
run "accessibility on" "$ADB" shell settings put secure accessibility_enabled 1
run "settle" "$ADB" shell sleep 2
# install -r 위는 서비스를 죽인다; 같은 값 재기입이 죽은 채 남을 수 있다(이전 시도 전량 exit=52) — 확인하고 토글로 다시 붙인다.
b=$("$ADB" shell pidof com.phoneuse | tr -d '\r')
if [ -z "$b" ]; then
  run "rebind off" "$ADB" shell settings put secure accessibility_enabled 0
  run "settle" "$ADB" shell sleep 1
  run "rebind on" "$ADB" shell settings put secure accessibility_enabled 1
  run "settle" "$ADB" shell sleep 3
fi
run "pidof" "$ADB" shell pidof com.phoneuse
{ echo "### bound services"; "$ADB" shell dumpsys accessibility | grep -i "bound services" | head -1; } >> "$LOG"
run "dumpsys accessibility" "$ADB" shell dumpsys accessibility
run "wake" "$ADB" shell input keyevent WAKEUP
run "dismiss keyguard" "$ADB" shell wm dismiss-keyguard
run "home" "$ADB" shell input keyevent HOME
run "dump verify" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_DUMP
{ echo "### logcat dump (refs)"; "$ADB" shell sleep 2; "$ADB" logcat -d -s PhoneUse | grep '@s' | tail -4; } >> "$LOG" # logcat 줄은 시각으로 시작 — '^\[' 은 절대 안 붙는다.

run "forward" "$ADB" forward tcp:9000 tcp:9000
run "forward list" "$ADB" forward --list
run "logcat clear" "$ADB" logcat -c
run "mcp on" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_MCP --ei port 9000
{ echo "### logcat mcp on"; "$ADB" shell sleep 3; "$ADB" logcat -d -s PhoneUse; } > "$B/logcat-mcp.txt" 2>&1
{ echo "### logcat mcp on"; cat "$B/logcat-mcp.txt"; } >> "$LOG"

json "tools/list" '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' curl-tools-list.txt
python -I -c 'import json,sys;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["tools"];print("n=%d %s"%(len(t)," ".join(x["name"] for x in t)))' "$B/curl-tools-list.txt" > "$B/tools-names.txt" 2>&1
{ echo "### tools names"; cat "$B/tools-names.txt"; } >> "$LOG"

# a) 1차 화면 — 레프 줄을 파일로.
json "get_screen 1st" '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_screen","arguments":{}}}' curl-get-screen.txt
text "$B/curl-get-screen.txt" "$B/screen-get.txt"
SNAP1=$(python -I -c 'import json,sys;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["content"][0]["text"];print(json.loads(t.splitlines()[0])["data"]["snapshot"])' "$B/curl-get-screen.txt")
{ echo "### first snapshot=$SNAP1 lines=$(grep -c '^\[' "$B/screen-get.txt")"; grep '^\[' "$B/screen-get.txt" | head -3; } >> "$LOG"

# b) 화면을 바꾸고(설정 앱) since=1차 → 변화 줄(+/−/~).
run "open settings" "$ADB" shell am start -a android.settings.SETTINGS
{ echo "### settings started"; "$ADB" shell sleep 2; } >> "$LOG"
json "get_screen since=$SNAP1" "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"get_screen\",\"arguments\":{\"since\":\"$SNAP1\"}}}" curl-since.txt
text "$B/curl-since.txt" "$B/since.txt"
{ echo "### since envelope"; head -1 "$B/since.txt"; echo "### since diff"; sed -n '/# Diff/,$p' "$B/since.txt" | head -4; echo "### since markers"; grep -m1 '^~ ' "$B/since.txt"; grep -m1 '^- ' "$B/since.txt"; } >> "$LOG"

# c) 루트 드릴 — since 화면의 컨테이너 줄 레프(없으면 첫 줄)로 서브트리만.
ROOT_REF=$(python -I -c 'import json,sys,re;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["content"][0]["text"];ls=[l for l in t.splitlines() if l.startswith("[")];cs=[l for l in ls if any(k in l for k in ("LinearLayout","FrameLayout","ScrollView","ViewPager"))];print(re.search(r"@s\d+:e\d+",(cs or ls)[0]).group(0))' "$B/curl-since.txt")
json "get_screen root=$ROOT_REF" "{\"jsonrpc\":\"2.0\",\"id\":4,\"method\":\"tools/call\",\"params\":{\"name\":\"get_screen\",\"arguments\":{\"root\":\"$ROOT_REF\"}}}" curl-root.txt
text "$B/curl-root.txt" "$B/root.txt"
{ echo "### root=$ROOT_REF"; cat "$B/root.txt"; echo; } >> "$LOG"

# d) 스탈레프 — 없는 스냅샷의 레프로 루트 → STALE_REF 엔벨로프.
json "get_screen root @s9:e1" '{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"get_screen","arguments":{"root":"@s9:e1"}}}' curl-stale.txt
text "$B/curl-stale.txt" "$B/stale.txt"
{ echo "### stale head"; head -2 "$B/stale.txt"; } >> "$LOG"

{ echo "### logcat roundtrip"; "$ADB" logcat -d -s PhoneUse; } > "$B/logcat-roundtrip.txt" 2>&1
{ echo "### logcat roundtrip"; tail -6 "$B/logcat-roundtrip.txt"; } >> "$LOG"

run "shot rm old" "$ADB" shell rm /sdcard/Android/data/com.phoneuse/files/pu_shot.jpg # 오래된 잔여본이 pull되는 것을 막는다.
run "shot" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_SHOT
run "shot pull" "$ADB" pull /sdcard/Android/data/com.phoneuse/files/pu_shot.jpg "$B/shot.jpg"

run "mcp stop" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_MCP_STOP
{ echo "### logcat stop"; "$ADB" logcat -d -s PhoneUse; } > "$B/logcat-stop.txt" 2>&1
{ echo "### logcat stop"; tail -4 "$B/logcat-stop.txt"; } >> "$LOG"

json "curl after stop" '{"jsonrpc":"2.0","id":6,"method":"tools/list"}' curl-after-stop.txt
run "forward list after stop" "$ADB" forward --list
echo "RUN-DONE" >> "$LOG"