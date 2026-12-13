#!/usr/bin/env bash
# B4 기기 증거 — 설정 토글의 UI 경로: 설치+접근성 → 앱의 설정 화면에서 '폰 표면' 스위치를 탭으로 켜기
# (브로드캐스트 없이) → forward+tools/list+get_screen 1회 → 스위치로 끄기 → 빈 답.
# 사용: 저장소 루트에서 `bash bench/results/b4/run.sh`. 로그: bench/results/b4/commands.txt.
set -u
export MSYS_NO_PATHCONV=1 # Git Bash가 /sdcard/... 를 바꿔치는 것을 막는다.
export PYTHONUTF8=1 # 더미의 한글·'›'가 cp949 파이프/argv에서 죽지 않게(노드 줄은 json=ascii로 간다).
SDK="C:/Users/J/AppData/Local/Android/Sdk"
ADB="$SDK/platform-tools/adb.exe"
B="bench/results/b4"
URL="http://127.0.0.1:9000/mcp"
LOG="$B/commands.txt"
ts() { date +%T; }
# 한 번에 하나: 다른 run.sh가 살아 있으면 멈춘다(인스턴스 둘이 같은 스위치를 두 번 탭한 게 run1의 재앙).
PIDF="$B/run.pid"
if [ -f "$PIDF" ] && kill -0 "$(cat "$PIDF")" 2>/dev/null; then echo "ANOTHER RUN pid=$(cat "$PIDF")"; exit 2; fi
echo $$ > "$PIDF"; trap 'rm -f "$PIDF"' EXIT
: > "$LOG"

# run "<라벨>" <명령...> — 명령과 exit, 테일 5줄을 commands.txt에.
run() {
  local label="$1"; shift
  local out rc
  out=$("$@" 2>&1); rc=$?
  { echo "### $(ts) $label"; echo "\$ $*"; printf '%s\n' "$out" | tail -5; echo "exit=$rc"; } >> "$LOG"
}
# json "<라벨>" <요청본문> <산출파일> [초] — 요청을 req-<파일>에 넣고, 답을 <파일>에, 테일+서버 쪽 logcat을 로그에.
json() {
  local label="$1" body="$2" out="$3" m="${4:-15}" rc
  printf '%s' "$body" > "$B/req-$out"
  { echo "### $(ts) $label"; echo "\$ curl -s -m $m -X POST $URL -H 'Content-Type: application/json' --data-binary @$B/req-$out"; } >> "$LOG"
  curl -s -m "$m" -X POST "$URL" -H 'Content-Type: application/json' --data-binary "@$B/req-$out" > "$B/$out" 2>"$B/req-$out.err"
  rc=$?
  { printf '%s\n' "$(head -c 300 "$B/$out")"; echo "exit=$rc bytes=$(wc -c < "$B/$out") err=$(head -1 "$B/req-$out.err")"; srv_log; netstat9; } >> "$LOG"
}
# srv_log — logcat의 서빙 흔적(켜짐·멈춤·포트·거부·재기·스탑)만. 전체는 logcat-srv.txt에.
srv_log() { "$ADB" logcat -d -s PhoneUse | grep -E "DEBUG_MCP|serving|serve stopped|taken|refused|MEASURE|STOP" > "$B/logcat-srv.txt"; tail -6 "$B/logcat-srv.txt"; }
# netstat9 — /proc/net/tcp에서 포트 9000(0x2328) 줄: LISTEN의 큐(accept 대기)와 남은 접속(estado).
netstat9() { "$ADB" shell cat /proc/net/tcp | grep -i ":2328" | head -6; }
# text "<산출>" <파일> — 응답 JSON의 content[0].text(엔벨로프+프로즈)를 파일로.
text() {
  python -I -c 'import json,sys;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["content"][0]["text"];open(sys.argv[2],"w",encoding="utf-8").write(t)' "$1" "$2"
}
# dump "<이름>" — 화면 더미(uid.xml)를 pull해 <이름>.xml로, 크기를 로그에.
dump() {
  run "dump $1" "$ADB" shell uiautomator dump /sdcard/uid.xml
  run "pull $1" "$ADB" pull /sdcard/uid.xml "$B/$1.xml"
  { echo "### $(ts) size $1"; wc -c "$B/$1.xml"; } >> "$LOG"
}
# nodes_py <file> — 노드마다 한 줄: (text,desc,checkable,clickable,checked,L,T,R,B)의 repr.
# (PuSwitch: checkable+clickable 노드의 content-desc는 비고, 라벨 노드('Phone surface')는 그 안쪽에 있다.)
nodes_py() {
  python -I -c '
import re,sys,json
x=open(sys.argv[1],encoding="utf-8").read()
for m in re.finditer(r"<node[^>]*>",x):
    tag=m.group(0)
    a=dict(re.findall(r"(text|content-desc|checkable|clickable|checked|bounds)=\"([^\"]*)\"",tag))
    b=re.search(r"bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"",tag)
    if not (a and b): continue
    l,t,r,bt=map(int,b.groups())
    print(json.dumps([a.get("text",""),a.get("content-desc",""),a.get("checkable")=="true",
           a.get("clickable")=="true",a.get("checked")=="true",l,t,r,bt]))' "$1"
}
# tap_text <정규식> <dump파일> — 걸리는 노드, 또는 그 밴드와 겹치는 checkable 노드(스위치) 중
# 가장 오른쪽 중심을 탭한다: 행 제목은 왼쪽, 스위치는 오른쪽 끝이라 스위치가 이긴다.
# (PuSwitch 노드는 checkable만이고 clickable이 아니다 — run1은 그 실수로 'switch: none'을 봤다.)
tap_text() {
  local pat="$1" file="$2" xy
  xy=$(nodes_py "$file" | python -I -c '
import re,sys,json
pat=sys.argv[1]
nodes=[json.loads(l) for l in sys.stdin.read().splitlines() if l.strip()]
hits=[n for n in nodes if re.search(pat,n[0],re.I) or re.search(pat,n[1],re.I)]
cand=list(hits)
for c in nodes:
    if c[2] and hits and any(c[5]<h[7] and c[7]>h[5] and c[6]<h[8] and c[8]>h[6] for h in hits):
        cand.append(c)
best=max(cand,key=lambda n:((n[5]+n[7])//2,(n[6]+n[8])//2)) if cand else None
print((best[5]+best[7])//2,(best[6]+best[8])//2) if best else print(-1,-1)' "$pat")
  set -- $xy
  if [ "$1" = "-1" ]; then { echo "### $(ts) tap $pat: NOT FOUND in $file"; } >> "$LOG"; return; fi
  run "tap $pat @ $1,$2" "$ADB" shell input tap "$1" "$2"
}
# switch_state "<이름>" <dump파일> — 표면 행의 스위치 노드(밴드 겹침)의 checked와 경계를 로그에.
switch_state() {
  local name="$1" file="$2"
  { echo "### $(ts) switch state $name"; nodes_py "$file" | python -I -c '
import re,sys,json
pat=sys.argv[1]
nodes=[json.loads(l) for l in sys.stdin.read().splitlines() if l.strip()]
hits=[n for n in nodes if re.search(pat,n[0],re.I) or re.search(pat,n[1],re.I)]
cand=[c for c in nodes if c[2] and hits and any(c[5]<h[7] and c[7]>h[5] and c[6]<h[8] and c[8]>h[6] for h in hits)]
if hits: print("row hits=%d band=[%d,%d]"%(len(hits),min(h[6] for h in hits),max(h[8] for h in hits)))
for c in cand: print("switch checked=%s bounds=[%d,%d][%d,%d]"%(c[4],c[5],c[6],c[7],c[8]))
if not cand: print("switch: none")' "표면|surface"; } >> "$LOG"
}
found() { grep -qiE "$1" "$2"; }
# serving — 표면이 답할 때까지 기다림(토글 후 서빙은 비동기). 답은 serving-probe.txt, rc와 tcp 줄도 로그에.
serving() { # serving [시행] — 기본 5(켜짐: 답할 때까지), 1(꺼짐: 한 번만 — 매 시행이 adb 한 번씩 먹는다).
  local n="${1:-5}" rc i
  for i in $(seq 1 "$n"); do
    curl -s -m 5 -X POST "$URL" -H 'Content-Type: application/json' --data-binary '{"jsonrpc":"2.0","id":0,"method":"tools/list"}' > "$B/serving-probe.txt" 2>"$B/serving-probe.err"
    rc=$?
    n=$(wc -c < "$B/serving-probe.txt" | tr -d ' \r')
    { echo "### $(ts) serving try $i bytes=$n rc=$rc err=$(head -1 "$B/serving-probe.err")"; netstat9; } >> "$LOG"
    [ "$n" -gt 20 ] && return 0
    sleep 2
  done
  return 1
}

# 부팅 기다림 (에뮬레이터는 백그라운드로 이미 떠 있다, -wipe-data 없이).
for i in $(seq 1 100); do
  b=$("$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
  [ "$b" = "1" ] && break
  sleep 3
done
run "boot" "$ADB" shell getprop sys.boot_completed

# 설치+접근성+깨우기 (B2c와 같은 길, 단 확인은 pidof+Bound: install -r 위는 서비스를 죽이고
# 프로세스는 살아 있을 수 있다 — Bound 줄에 Service[가 빌 때만 붙은 것이고, 죽으면 0→1 토글로 다시 붙인다).
run "install" "$ADB" install -r -g app/build/outputs/apk/debug/app-debug.apk
run "pm path" "$ADB" shell pm path com.phoneuse
{ echo "### $(ts) versionCode"; "$ADB" shell dumpsys package com.phoneuse | grep -m1 versionCode; } >> "$LOG"
run "accessibility" "$ADB" shell settings put secure enabled_accessibility_services com.phoneuse/com.phoneuse.service.PhoneUseAccessibilityService
run "accessibility on" "$ADB" shell settings put secure accessibility_enabled 1
run "settle" "$ADB" shell sleep 2
for i in 1 2 3; do
  s=$("$ADB" shell dumpsys accessibility | tr -d '\r' | grep -i "bound services" | head -1)
  b=$("$ADB" shell pidof com.phoneuse | tr -d '\r')
  { echo "### $(ts) bound check $i pidof=[$b] bound=[$s]"; } >> "$LOG"
  case "$s" in *"Service["*) [ -n "$b" ] && break;; esac
  run "rebind off $i" "$ADB" shell settings put secure accessibility_enabled 0
  run "settle" "$ADB" shell sleep 1
  run "rebind on $i" "$ADB" shell settings put secure accessibility_enabled 1
  run "settle" "$ADB" shell sleep 3
done
run "pidof" "$ADB" shell pidof com.phoneuse
{ echo "### $(ts) bound services"; "$ADB" shell dumpsys accessibility | grep -i "bound services" | head -1; echo "### netstat baseline"; netstat9; } >> "$LOG"
run "logcat clear" "$ADB" logcat -c
run "wake" "$ADB" shell input keyevent WAKEUP
run "dismiss keyguard" "$ADB" shell wm dismiss-keyguard
run "home" "$ADB" shell input keyevent HOME
# 서비스 살아남는 증명: DEBUG_DUMP가 레프 줄을 로그에 남긴다(표면 토글은 브로드캐스트로 안 한다).
run "probe bound" "$ADB" shell am broadcast -a com.phoneuse.DEBUG_DUMP
run "settle" "$ADB" shell sleep 2
{ echo "### $(ts) probe refs"; "$ADB" logcat -d -s PhoneUse | grep '@s' | tail -3; } >> "$LOG"

# 앱 → 메뉴 버튼(대화 목록) → 서랍 → 설정 (UI 경로; DEBUG_MCP 브로드캐스트는 여기 없다).
run "start app" "$ADB" shell am start -n com.phoneuse/.ui.MainActivity
run "settle" "$ADB" shell sleep 3
dump "home"
tap_text "conversations|대화 목록" "$B/home.xml"
run "settle" "$ADB" shell sleep 2
dump "drawer"
tap_text "settings|설정" "$B/drawer.xml"
run "settle" "$ADB" shell sleep 2

# 설정 화면에서 '폰 표면' 행까지 내리면서 찾는다.
n=0
while [ $n -lt 6 ]; do
  n=$((n+1))
  dump "scan$n"
  if found "surface|표면" "$B/scan$n.xml"; then break; fi
  run "scroll $n" "$ADB" shell input swipe 540 1900 540 700 300
  run "settle" "$ADB" shell sleep 1
done

# 켜기: 스위치를 탭한다 — 서빙 줄이 logcat에 떠야 한다 (브로드캐스트가 아니라 토글의 증거).
# 포워딩은 토글 전에 건다 — 서빙 프로브가 쓸다(런3는 포워딩이 늦어 프로브가 낡은 규칙에 붙었다).
# 탭 후 프로브·컬을 먼저: 팬텀 꺾임(토글 몇 초 뒤 플래그가 되돌아감)보다 빨리 받아야 한다(런1 프로브는 이김).
switch_state "scan$n before on" "$B/scan$n.xml"
run "logcat clear" "$ADB" logcat -c
run "forward" "$ADB" forward tcp:9000 tcp:9000
run "forward list" "$ADB" forward --list
tap_text "surface|표면" "$B/scan$n.xml"
run "settle" "$ADB" shell sleep 2
serving
# 컬은 탭 직후: 서빙은 커넥션 하나씩만 받고, 토글 몇 초 뒤 플래그가 되돌아간다(런3 — 탭+4초에
# 'port is taken'이 떴고 그때까지 살아 있던 서버가 함께 닫혔다). 더미·스태시는 답 뒤로.
json "tools/list" '{"jsonrpc":"2.0","id":1,"method":"tools/list"}' curl-tools-list.txt
json "get_screen" '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"get_screen","arguments":{}}}' curl-get-screen.txt 90
[ -s "$B/curl-get-screen.txt" ] && text "$B/curl-get-screen.txt" "$B/screen-get.txt"
{ echo "### $(ts) screen head"; head -2 "$B/screen-get.txt" 2>/dev/null; echo "### measure"; "$ADB" logcat -d -s PhoneUse | grep MCP_MEASURE | tail -2; } >> "$LOG"
body="$B/curl-tools-list.txt"; [ -s "$body" ] || body="$B/serving-probe.txt"
python -I -c 'import json,sys;t=json.load(open(sys.argv[1],encoding="utf-8"))["result"]["tools"];print("n=%d %s"%(len(t)," ".join(x["name"] for x in t)))' "$body" > "$B/tools-names.txt" 2>&1
{ echo "### $(ts) tools names ($body)"; cat "$B/tools-names.txt"; } >> "$LOG"
dump "on-early"
switch_state "on-early (after curls)" "$B/on-early.xml"
dump "on"
switch_state "on (after curls)" "$B/on.xml"
p=$("$ADB" shell pidof com.phoneuse | tr -d '\r'); th=$("$ADB" shell ps -T -p "$p" | tr -d '\r')
{ echo "### $(ts) threads pid=$p n=$(printf '%s\n' "$th" | wc -l)"; printf '%s\n' "$th" | grep -iE "dispatch|Default" | head -6; } >> "$LOG"
{ echo "### logcat on"; "$ADB" logcat -d -s PhoneUse | grep -E "DEBUG_MCP|serving|serve stopped|taken|refused|MEASURE|STOP"; } > "$B/logcat-on.txt" 2>&1
{ echo "### $(ts) logcat on"; cat "$B/logcat-on.txt"; } >> "$LOG"

# 끄기: 같은 스위치를 다시 탭 → 빈 답(포워딩은 남는다). 두 번 탭한다: 첫 탭이 다시 켰다면(플래그가
# 팬텀 꺾임으로 되돌아간 상태) 두 번째 탭이 꺾는다 — 어느 쪽이든 상태와 서빙 줄을 다 남긴다.
dump "offscan"
switch_state "offscan before off" "$B/offscan.xml"
tap_text "surface|표면" "$B/offscan.xml"
run "settle" "$ADB" shell sleep 2
serving 1
{ echo "### logcat off1"; "$ADB" logcat -d -s PhoneUse | grep -E "DEBUG_MCP|serving|serve stopped|taken|refused|MEASURE|STOP"; } > "$B/logcat-off1.txt" 2>&1
{ echo "### $(ts) logcat off1"; cat "$B/logcat-off1.txt"; } >> "$LOG"
json "curl after off1" '{"jsonrpc":"2.0","id":3,"method":"tools/list"}' curl-after-off1.txt
dump "off1"
switch_state "off1 (after first tap)" "$B/off1.xml"
tap_text "surface|표면" "$B/off1.xml"
run "settle" "$ADB" shell sleep 2
dump "off"
switch_state "off (after second tap)" "$B/off.xml"
{ echo "### logcat off"; "$ADB" logcat -d -s PhoneUse | grep -E "DEBUG_MCP|serving|serve stopped|taken|refused|MEASURE|STOP"; } > "$B/logcat-off.txt" 2>&1
{ echo "### $(ts) logcat off"; cat "$B/logcat-off.txt"; } >> "$LOG"
json "curl after off" '{"jsonrpc":"2.0","id":4,"method":"tools/list"}' curl-after-off.txt
run "forward list after off" "$ADB" forward --list
{ echo "### $(ts) netstat end"; netstat9; } >> "$LOG"
"$ADB" logcat -d -s PhoneUse > "$B/logcat-full.txt" 2>&1
{ echo "### $(ts) logcat full tail"; tail -6 "$B/logcat-full.txt"; } >> "$LOG"
echo "RUN-DONE $(ts)" >> "$LOG"