#!/usr/bin/env bash
# B1c 기기 증거 — MCP 표면 켜기(3) + 클라이언트 왕복(4) + 정지(5).
# 사용: 저장소 루트에서 `bash bench/results/b1c/run.sh`. 로그는 bench/results/b1c/commands.txt.
set -u
export MSYS_NO_PATHCONV=1 # Git Bash가 /sdcard/... 를 C:/Program Files/Git/... 으로 바꿔치는 것을 막는다.
SDK="C:/Users/J/AppData/Local/Android/Sdk"
ADB="$SDK/platform-tools/adb.exe"
B="bench/results/b1c"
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

run "forward" "$ADB" forward tcp:9000 tcp:9000
run "forward list" "$ADB" forward --list

run "logcat clear" "$ADB" logcat -c
run "mcp on" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_MCP --ei port 9000
{ echo "### logcat mcp on"; "$ADB" shell sleep 3; "$ADB" logcat -d -s PhoneUse; } > "$B/logcat-mcp.txt" 2>&1
{ echo "### logcat mcp on"; cat "$B/logcat-mcp.txt"; } >> "$LOG"

json "tools/list" '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' curl-tools-list.txt
python -I -c 'import json,sys;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["tools"];print("n=%d %s"%(len(t)," ".join(x["name"] for x in t)))' "$B/curl-tools-list.txt" > "$B/tools-names.txt" 2>&1
{ echo "### tools names"; cat "$B/tools-names.txt"; } >> "$LOG"

json "get_screen" '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_screen","arguments":{}}}' curl-get-screen.txt
text "$B/curl-get-screen.txt" "$B/screen-get.txt"
{ echo "### get_screen text (head)"; head -8 "$B/screen-get.txt"; } >> "$LOG"

json "tap stale ref @s9:e1" '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"tap","arguments":{"ref":"@s9:e1"}}}' curl-tap-stale.txt
text "$B/curl-tap-stale.txt" "$B/tap-stale.txt"
{ echo "### tap stale text (head)"; head -3 "$B/tap-stale.txt"; } >> "$LOG"

{ echo "### logcat roundtrip"; "$ADB" logcat -d -s PhoneUse; } > "$B/logcat-roundtrip.txt" 2>&1
{ echo "### logcat roundtrip"; tail -6 "$B/logcat-roundtrip.txt"; } >> "$LOG"

run "shot" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_SHOT
run "shot pull" "$ADB" pull /sdcard/Android/data/com.phoneuse/files/pu_shot.jpg "$B/shot.jpg"

run "mcp stop" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_MCP_STOP
{ echo "### logcat stop"; "$ADB" logcat -d -s PhoneUse; } > "$B/logcat-stop.txt" 2>&1
{ echo "### logcat stop"; tail -4 "$B/logcat-stop.txt"; } >> "$LOG"

json "curl after stop" '{"jsonrpc":"2.0","id":4,"method":"tools/list"}' curl-after-stop.txt
run "forward list after stop" "$ADB" forward --list
echo "RUN-DONE" >> "$LOG"