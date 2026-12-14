# LOG — S2/S3/B1 증거 (명령 · exit code · 핵심 출력 · 산출물)

작업 트랩: `C:/Users/J/orca/workspaces/OpenPhoneUse/agent-desktop-android`
브랜치 `jayme-maker/agent-desktop-android` (main 불변). 태그마다 CHANGELOG 한 줄.
빌드/테스트 로그는 파일로 받고 테일만 읽는다 (`s2-build.log`, `s3-*.log`, `b1-*.log`).

## 단계 표

| 단계 | 무엇 | 증거 | 태그 |
|---|---|---|---|
| S1 | 도구 설치 + 초록 빌드 + DESIGN/CHANGELOG | (이전 시도) `./gradlew assembleDebug testDebugUnitTest` exit 0, 12m23s/46 tasks, APK 37,056,158B, 테스트 1784/0/4 | v0.1-design, v0.2-builds |
| S2 | D1 스냅샷-refs + D2 엔벨로프/disposition | 빌드3 `exit 0` · `tests=1791 skipped=4 failures=0 errors=0` · APK 37,262,864B · 커밋 5d7bce8 | v0.3-snapshot-refs |
| S3 | 에뮬레이터 기기 작동 증거 | 설치+접근성 바인딩+레프 작업 2개+전후 체크(30000→120000)+거부 3종+스크린샷 | v0.4-works |
| B1 | MCP 표면: 도구 서빙 + 클라이언트 왕복 | 빌드3 `exit 0` · `tests=1794 skipped=4 failures=0 errors=0` · APK 37,326,436B · 커밋 01faa4d · 기기: 아래 표 | v0.5-mcp, v0.5.1-mcp-device |
| B2 | 규율 델타: 스킬텍스트·diff/드릴·내성 | D4 `tests=1795` · D5 `tests=1801` · D6 `tests=1802` | v0.6-skills, v0.7-diff-drill, v0.8-resilience |
| B3 | 스킬텍스트 행 + 프로바이더 배선 스모크 | 스킬텍스트 핀테스트 초록(`d8-skill.log`) · 프록시 `/v1/models`·텍스트·도구·이미지 · 벤치 `pass in 25.6s, 4 model turns` | — |
| B4 | 설정 토글 기기 증거 | 설치+접근성 → 스위치 탭(브로드캐스트 없음) → `serving on port 9000` → `tools/list` 5,803B(`n=5`) → `get_screen` 89,208B+`image=88608chars` → 탭 → 빈 답 · 커밋 6a487dc | v0.9.2-device |
| B5 | 모델 직접 추가: 슬러그 18 + http 개방 → p100-1 | 핀·전체테스트 초록(`test2.log` 52s exit 0) · 시트 슬러그 18행+P100-1 `checked`+칩(`docs/media/b5/`) · 프록시 슬러그 콜 `HTTP=200 1.0s` · 스모크 **pass** 490s turns=4(`210957`) · 재실행 4스톨(220735 채널 동사 · 233924·235546·001206 백엔드 경합) · 6번째(`002600`) fail 1486s(스텝1~3 착지 · 스텝4 읽기시계) | v0.11-models |

## S2 — 상태 (재시작 시점)

이전 시도가 남긴 미커밋 변경(검증 전):
- `SnapshotRefs.kt`(신규): `SnapshotRef`, `RefOutcome`(Found/Ambiguous/Stale/Invalid), `RefRefused`,
  `Refs.{keyOf,countOf,resolve,ok,error,actionData,screenData,refusal}`. 캡처-프루프 = (windowId, className, label),
  값·경계는 정체성에 쓰지 않음.
- `ToolExecutor.kt`: 스냅샷 id `s<N>` + 최근 32개 보관(`snapshots`), `get_screen`/`batch`/화면 액션 결과에
  `Refs.ok(...)` 엔벨로프, `liveTarget`·`type_text`가 `ref` 받음, `RefRefused` → `screenResult(Refs.refusal(...))`
  + `ActionFact.Failed`(화면 만지기 전에 거부).
- `TreeCompressor.kt`: `compress(..., snapshotId)`가 줄 끝 ` @s1:e3`를 붙이고
  `nodesObserved/omitted/truncated`를 싣음.
- `ScreenToolSpecs.kt`: tap/long_press/type_text에 `ref` prop(+설명), `AgentPrompt` 규칙 한 줄.
- 테스트: `RefResolutionTest.kt`(신규, 페이크 화면 2장 — 성공/스탈/모호/잘린 읽기/맨 번호), `ToolSpecsPinTest` 해시 갱신.
- 디버그 잔여물: `ToolExecutor.trace`(제거함), 테스트 `println("TRACE ...")`(제거함).

## S2 — 이번 시도 변경

1. `trace` 디버그 3곳 제거(선언·tap·liveTarget) + 테스트 println 제거.
2. `Refs.error(...)`가 `suggestion`·`recovery`를 받음(DESIGN의 오류 형식 `{code,message,suggestion,recovery,disposition}`);
   `refusal`이 코드별 문구를 분리.
3. `type_text`의 `required`를 `["text"]`로 — `ref`만 주는 호출이 스키마에 막히지 않게. tap/long_press/batch 설명에 ref 언급.
4. 엔벨로프 범위(결정): **화면 액션 결과 + ref 거부**만 엔벨로프. 일반 `ERROR: ...` 프로즈는 그대로 —
   테스트 14개 파일이 `startsWith("ERROR:")`/`assertEquals("ERROR: ...")`으로 못을 박고, 프로즈가 모델이 읽는 문장이라
   감싼다든 말든 이 슬라이스의 값은 "배달됨/안됨"의 disposition뿐이다.

## S2 — 증거

### 빌드 1 (`s2-build.log`, 미커밋 상태 + 위 변경 1~3)
`./gradlew assembleDebug testDebugUnitTest` · exit 1 · `1790 tests completed, 59 failed, 4 skipped` · `BUILD FAILED in 5m 59s`
실패 3개 뿌리:
1. **ref가 1-based인데 0-based로 읽음** — `TreeCompressor`가 `elements[i]`/`fullLabels[i]`를 `i = idx+1`(= 줄의 `[n]`)로
   만들고 `Refs.resolve`는 `keyOf(...toInt() - 1)` → `elements[0]`=null → `keyOf`=null → 항상 STALE_REF.
  catch: `RefResolutionTest > aRefMatchingTwiceIsAmbiguousAndRefused` = `expected:<[AMBIGUOUS_TARGET]> but was:<[STALE_REF]>`.
   고침: `- 1` 제거. (성공 경로는 "운"이어서 통과했음 — 페이크 화면이 라벨 3개인 게 우연히 감췄다.)
2. **ref가 화면 정체리에 새어 들어감** — `screen.text`가 해시·지문·settle·`endsWith` 비교와 모델 출력 양쪽에 쓰이는데
   줄 끝에 ` @s1:e3`가 붙음. 장치측 해시(`AccessibilityDeviceController.textHash`, `liveFingerprint`, `screenHash`)는
   snapshotId 없이 compress하므로 무-ref → "화면이 바뀌었다"로 오검출.
   catch: `AgentLoopTest` 콜 수 `expected:<2> but was:<3>`(modelCallGoesOnWhenScreenStaysTheSame,
   lateScreenChangeAfterWindowIsIgnored), `expected:<3> but was:<5>`(aChangeOnlyInDigitsDoesNotRestartTheModelCall).
   고침: `CompressedScreen.refText` 신설(모델이 읽는 것 = 프로즈+ref), `text`는 프로즈로 유지.
   refText를 쓰는 곳 6: ToolExecutor `screenResult`/`OK head`/`clock.read`×2, Helper `output`/`digested.cut`,
   AgentLoop `elideScreen`, 서비스 `ACTION_DUMP`. 정체성 경합 8곳(exactPrint·fingerprint·textHash·settleQuick·watch)은
   프로즈 그대로 → 장치/실행자 해시가 다시 일치.
3. **엔벨로프가 `output` 앞에 붙음** — 프로즈 못을 박은 테스트 ~44개(`startsWith("OK")`, `assertEquals("CANCELLED by user", out)`,
   `startsWith("1. tap: OK")`). 고침: 엔벨로프를 `ToolResult.envelope`(새 필드, 기본 null)로 떼고 **모델이 읽는 사본에서만**
   `AgentLoop`(484)·`Helper`(125)가 `envelope + "\n" + prose`로 붙임. 앱이 로그·카드·벤치에 주는 `output`은 프로즈 그대로.
   → "엔벨로프는 additive, 프로즈는 그 아래"가 스키마가 아니라 모델 입력에서 성립.
- spec 해시(설명·`required` 변경 후): BARE `40c69dfa38eb4edbd4…`, FULL `e7c79c9e480323ea…`

### 빌드 2 (`s2-build2.log`)
`./gradlew assembleDebug testDebugUnitTest` · exit 1 · `1791 tests completed, 4 failed, 4 skipped` · `BUILD FAILED in 1m 34s`
나머지 4개는 모두 `AgentLoopTest` — 모델 사본이 이제 엔벨로프로 시작하므로 프로즈 못이 밀림
(`outputs.getValue(first.callId).startsWith("OK")`, `third.last().startsWith("OK (no visible change)…")`).
고침: 테스트에 `body(s)`(첫 줄 엔벨로프를 벗김) + `onlyTheLatestScreenIsSentInFull`은 `newest.startsWith("{\"ok\":")`를
추가해 "모델 사본은 엔벨로프가 먼저"를 못으로 박음.

### 빌드 3 (`bench/results/s2/s2-build3.log`)
`./gradlew assembleDebug testDebugUnitTest` · exit 0 · `BUILD SUCCESSFUL in 1m 28s` ·
`tests=1791 skipped=4 failures=0 errors=0`(TEST-*.xml 186개 합) · APK `app/build/outputs/apk/debug/app-debug.apk`
37,262,864B · 테스트 +7(RefResolutionTest: 엔벨로프·줄의 ref·성공·**인덱스 이동 후 재발견**·스탈·모호·맨 번호).

## S3 — 환경 (측정)

- `$SDK` = `C:/Users/J/AppData/Local/Android/Sdk` · 처음에 있는 것: build-tools(36.0.0, 37.0.0), platforms(android-37.0, 37.2),
  platform-tools, licenses. **emulator·system-images·cmdline-tools·AVD 없음.**
- 네트워크: `repository2-3.xml` HTTP 200 · `dl.google.com` 다운로드 성공.
- `emulator -accel-check` · exit 0 · `WHPX(10.0.26300) is installed and usable.` → 가속 가능.
- 설치: `commandlinetools-win-13114758_latest.zip`(143MB) → `sdkmanager "emulator" "system-images;android-37.0;google_apis;x86_64"`
  · 1차 exit 1(시스템 이미지 66%에서 `Warning: Failed to download package!`) · 재시도 exit 0 ·
  `system-images` 5.3G, `emulator` 1.1G, `emulator/emulator.exe` 37.3.10.0.
- `avdmanager create avd -k "system-images;android-37.0;google_apis;x86_64" -d pixel_5` · exit 2 ·
  `Error: Package path is not valid. Valid system image paths are: null` (`avdmanager list target`도 비어 있음) →
  **AVD를 손으로 씀**: `~/.android/avd/s3.ini` + `s3.avd/config.ini`(`image.sysdir.1=system-images/android-37.0/google_apis/x86_64/`,
  `abi.type=x86_64`, `tag.id=google_apis`, `hw.lcd 1080x2400@420`, `hw.device.name=pixel_5`).
  에뮬레이터가 `config.ini`를 다시 써도(=`key = value` 공백) 그것을 찾음 → 손으로 쓴 설정이 읽혔다.
- 기동: `emulator -avd s3 -no-window -no-audio -no-boot-anim -no-snapshot -wipe-data -gpu swiftshader_indirect
  -accel on -memory 2048 -cores 4` · `adb devices` → `emulator-5554 offline` → 부팅 중.

## S3 — 기기 증거 (에뮬레이터)

| 무엇 | 명령 · exit | 핵심 출력 |
|---|---|---|
| 설치 | `adb install -r -g app/build/outputs/apk/debug/app-debug.apk` · 0 | `Success` |
| 접근성 | `settings put secure enabled_accessibility_services com.phoneuse/com.phoneuse.service.PhoneUseAccessibilityService` | `dumpsys accessibility` → `Bound services:{Service[label=OpenPhoneUse,…]}`, `Enabled services:{{com.phoneuse/…}}` |
| 전 체크 | `settings put system screen_off_timeout 30000` + `get` | `BEFORE=30000` |
| 트리+refs | `am broadcast -a com.phoneuse.DEBUG_DUMP` | 26줄이 `@s1:eN`으로 끝남: `[6] LinearLayout "Screen timeout After 30 seconds of inactivity" clickable (540,1053) @s1:e6` |
| 작업① 레프 | `DEBUG_TAP --es text "@s1:e6"` | `DEBUG_REF: @s1:e6 -> tapped=true` → 피커 화면 |
| 작업② 레프 | `DEBUG_TAP --es text "@s1:e9"` | `tapped=true` → `[10] RadioButton "" checked (136,959) @s1:e10` |
| 후 체크 | `settings get system screen_off_timeout` | `AFTER=120000` |
| 거부 | `--es text "@s1:e6"`(빈 라벨) / `"@s9:e1"`(없는 스냅샷) / `"@x"` | `STALE_REF` / `STALE_REF` / `INVALID_ARGS`, 셋 다 `{"ok":false,…,"disposition":{"delivery":"not_delivered","retry":"safe"}}` |
| 스크린샷 | `DEBUG_SHOT` + `adb pull /sdcard/…/pu_shot.jpg` | 24,580B — 피커에 2 minutes 선택 |
| 실행 경로 | `DEBUG_RUN --es text64 <b64("Set the screen timeout to 1 minute")>` | `DEBUG_RUN: started=true`, 25s 동안 로그 0줄, 세팅 120000 불변 → 모델 서인 필요. `DEBUG_STOP`으로 정지 |

산출물(작업 디렉터리): `bench/results/s3/{shot.jpg,logcat-taps.txt,logcat-refusals.txt,logcat-run.txt,dump-picker.txt}`.
커밋본: `docs/media/s3/` (스크린샷 + 로그 3부 + 피커 덤프).
로그 빌드: `bench/results/s2/s2-build{,2,3,4}.log`.
증거 후 에뮬레이터는 백그라운드 한도(50분)로 정지했다(`adb devices` 비어 있음). AVD 상태는 디스크에 남음
(`s3.avd/bootcompleted.ini` 등) — 재기동은 위 기동 명령에서 `-wipe-data`만 빼면 부팅을 이어서 쓴다.

### 설치 가이드 (APK + 명령)

1. 빌드: `./gradlew assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk`(37MB급, versionCode 11 / 0.1.0).
2. 설치: `adb install -r -g app/build/outputs/apk/debug/app-debug.apk`.
3. 접근성: `adb shell settings put secure enabled_accessibility_services com.phoneuse/com.phoneuse.service.PhoneUseAccessibilityService`
   + `adb shell settings put secure accessibility_enabled 1`(설정 > 접근성 > OpenPhoneUse로 켜도 됨).
4. 깨우기: `adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell input keyevent HOME`.
5. 확인: `adb shell am broadcast -a com.phoneuse.DEBUG_DUMP` → logcat 태그 `PhoneUse`에 `[n] … @s1:eN` 줄.
6. 레프로 누르기: `adb shell am broadcast -a com.phoneuse.DEBUG_TAP --es text "@s1:e6"`.
7. 실행: `adb shell am broadcast -a com.phoneuse.DEBUG_RUN --es text64 <base64 프롬프트>` — **모델 서인 필요**
   (앱 설정에서 ChatGPT 플랜 또는 API 키). 서인이 없으면 `started=true`까지만 뜨고 답은 안 온다.
8. 정지: `adb shell am broadcast -a com.phoneuse.DEBUG_STOP`.
9. 실 폰: 같은 명령. 스크린샷은 `DEBUG_SHOT` 후 `adb pull /sdcard/Android/data/com.phoneuse/files/pu_shot.jpg`.
- 벤치 전체(`bench/run.py settings-timeout`)는 서인 + 확인 카드 승인까지 타므로 키가 생길 때 재증거. **측정 안 함.**

## B1 — MCP 표면 (v0.5)

- 서빙은 소비(`mcp/{McpClient,McpRegistry,McpServer}`) 옆에: 신규 `mcp/McpSurface`(JSON-RPC 2.0, 프로토콜
  `2025-06-18` — 클라이언트가 쓰는 것과 동일)와 `mcp/McpHttp`(127.0.0.1 서버 소켓, 요청당 커넥션,
  `Connection: close`). 재사용만: 스펙=`ToolExecutor.specs` 필터, 실행=`executor.execute`, 엔벨로프=
  `ToolResult.envelope`가 콘텐츠 첫 줄(프로즈 아래), 절단=`McpClient.truncate`, isError=엔벨로프 ok=false
  또는 `ERROR:` 프로즈.
- 표면 도구 다섯: `McpSurface.TOOLS` = get_screen·tap·type_text·batch·wait(스냅샷/클릭/타입/배치/대기).
  스펙 복제·변경 없음 — `ToolSpecsPinTest`의 모델 목록이 그대로 서빙된다(갱신 불필요).
- 게이트 우회 없음: 서빙 실행자는 `trustUserAuthorized=false`(바깥 에이전트의 말은 사용자 말이 아님,
  카드-시작 실행과 동일) + 오버레이 게이트(`OverlayUserGate`) — 전송·삭제·민감필드는 카드를 탄다.
  `screenshots=false`(콘텐츠가 텍스트뿐). 켜짐/꺼짐은 `DEBUG_MCP`/`DEBUG_MCP_STOP` 브로드캐스트
  (DUMP 권한=adb만, 포트 `--ei port` 기본 9000), 실행·카드 중에는 거부, 게이트가 잡은 오버레이 콜백은
  정지 때 복원. 버전은 유지(11/0.1.0) — 표면은 디버그 레이어.
- 테스트(`mcp/McpSurfaceTest` 3개, 한 개씩): 표면 켜짐(진짜 `McpClient`+소켓이 도구 다섯을 봄) ·
  도구 스펙(서빙=앱 스펙 그대로, tap의 `ref` 유지) · 레프 거부(스탈 레프 → isError, 엔벨로프
  `STALE_REF`/not_delivered/safe, 화면 무접촉).
- 결정: (1) 표면은 상태 없는 핸들러(세션 id 없음) — 필요하면 클라이언트 세션이 이미 커버. (2) 트랜스포트는
  루프백 HTTP만(`adb forward`), 설정 토글·SSE 스트림·GET/DELETE 없음(405). (3) 본문 20,000자 절단.
  (4) 이미지 콘텐츠는 다음(텍스트+refs로 충분, 측정 후).

### 초록 (빌드 1~3, `bench/results/b1/`)

- 빌드1 `b1-build1.log` · exit 1 · `e: McpSurface.kt:67 No value passed for parameter 'current'` —
  `ToolExecutor.execute`의 `current`에 기본값이 없음 → `execute(call, null)`.
- 빌드2 `b1-build2.log` · exit 1 · `1794 tests completed, 1 failed` — `theServedSpecsAreTheAppsOwn`의 NPE:
  `tools/call` 답이 `reply`로 싸지지 않아(`jsonrpc/id/result` 없음) `["tools"]`가 비었음.
  고침: `call`도 `reply(id, …)`로 되돌리고 테스트는 `["result"]`에서 읽음.
- 빌드3 `b1-build3.log` · exit 0 · `BUILD SUCCESSFUL in 36s` · `tests=1794 skipped=4 failures=0 errors=0`
  (TEST-*.xml 187개 합, +1 파일 +3 테스트) · APK `app/build/outputs/apk/debug/app-debug.apk` 37,326,436B ·
  `McpSurfaceTest` 3/0/0 · 커밋 01faa4d.
- `ToolSpecsPinTest` 갱신 불필요: 서빙은 `ToolExecutor.specs`의 필터일 뿐이라 모델 스펙(BARE/FULL 해시)이
  그대로이고 해시 테스트도 그대로 초록.

### 사용 (adb + 임의 MCP 클라이언트)

1. 빌드·설치·접근성: S3 가이드와 동일(`app-debug.apk`, `settings put secure enabled_accessibility_services …`).
2. 켜짐: `adb shell am broadcast -a com.phoneuse.DEBUG_MCP [--ei port 9000]` → logcat 태그 `PhoneUse`에
   `DEBUG_MCP: serving on port 9000 (tools get_screen, tap, type_text, batch, wait)`.
3. 연결: `adb forward tcp:9000 tcp:9000` 후 MCP 클라이언트(스트리밍 HTTP)를 `http://127.0.0.1:9000/mcp`에 —
   앱의 `McpClient`·인스펙터·데스크톱 에이전트 아무거나. `tools/list`가 앱 도구 다섯을 돌려준다.
   클라이언트는 curl도 된다: `curl -s -X POST http://127.0.0.1:9000/mcp -H 'Content-Type: application/json'
   --data-binary @body.json`(POST 한 번=요청 하나, 답은 `application/json`; 경로는 `/mcp`든 무엇이든 Post만 받음).
4. 호출: `tools/call {name:"get_screen"}` → 엔벨로프 첫 줄 + `@s1:eN` 줄; `{name:"tap",arguments:{ref:"@s1:e1"}}`
   → 스탈/모호면 `STALE_REF`/`AMBIGUOUS_TARGET` 엔벨로프(not_delivered/safe)로 거부, 성공하면 오버레이 카드
   (전송류) 후 실행.
5. 정지: `adb shell am broadcast -a com.phoneuse.DEBUG_MCP_STOP` → `DEBUG_MCP_STOP`.

### 기기 증거 (에뮬레이터, 커밋본 `docs/media/b1c/` — 작업본 `bench/results/b1c/`)

| 무엇 | 명령 · exit | 핵심 출력 |
|---|---|---|
| 재기동 | 기동 줄에서 `-wipe-data`만 빼고 `emulator -avd s3 …` + `adb wait-for-device` · 0 | `BOOT=1 ANDROID=17 SDK=37` · `Boot completed in 53355 ms` · 설치본·접근성 유지(`pm path` 있음, `versionCode=11`) |
| 설치+접근성+깨우기 | `adb install -r -g app-debug.apk` · `settings put secure enabled_accessibility_services com.phoneuse/…` · `accessibility_enabled 1` · `WAKEUP`+`wm dismiss-keyguard`+`HOME` · 0 | `Success` · `dumpsys accessibility` → `Bound services:{Service[label=OpenPhoneUse,…]}` |
| 켜짐 | `am broadcast -a com.phoneuse.DEBUG_MCP --ei port 9000` · 0 | logcat `PhoneUse`: `DEBUG_MCP: serving on port 9000 (tools get_screen, tap, type_text, batch, wait)` |
| 도구 목록 | `adb forward tcp:9000 tcp:9000` + `curl -s -X POST http://127.0.0.1:9000/mcp …@req-tools-list` · 0 · 5,460B | `n=5 tap type_text wait batch get_screen` |
| 화면+레프 | `tools/call get_screen` · 0 · 1,790B | 엔벨로프 첫 줄 `{"ok":true,…,"snapshot":"s1","nodes_observed":27,"ref_form":"@s1:e<N>"}` + 27줄 `@s1:e1…e27`(`[13] TextView "Settings" … @s1:e13`) |
| 레프 거부 | `tools/call tap {"ref":"@s9:e1"}` · 0 · 1,923B | `isError:true` · `{"ok":false,…,"code":"STALE_REF",…,"delivery":"not_delivered","retry":"safe"}` + 그 자리 화면 |
| 정지 | `DEBUG_MCP_STOP` 후 같은 curl · 0 | logcat `DEBUG_MCP_STOP` · curl `exit=52`(빈 답) — 포워딩은 남고 서빙만 끝남 |

- 스크린샷: `DEBUG_SHOT` → `adb pull /sdcard/Android/data/com.phoneuse/files/pu_shot.jpg` 31,123B(`shot.jpg`) —
  위 `get_screen`의 27줄과 같은 화면(7:55, 홈, Gmail/Photos/YouTube, Settings).
- 재현: `bash bench/results/b1c/run.sh`(adb+curl만; 커밋본 `docs/media/b1c/run.sh`) · 명령+exit 전체: `commands.txt`.
- 주의: (1) 에뮬레이터는 백그라운드 한도에서 죽는다(이전도 50분) — `-wipe-data` 없이 재기동하면 부팅을 이어서 쓰고
  설치본·접근성 설정은 디스크에 남는다(이번에 확인). (2) Git Bash는 `adb pull /sdcard/…`를
  `C:/Program Files/Git/sdcard/…`로 바꿔쳐서 첫 시도가 exit 1 — `MSYS_NO_PATHCONV=1`로 고침.
- 증거 후 정지: `adb emu kill`(표면은 `DEBUG_MCP_STOP`으로 이미 꺼짐).

### 마감 (태그·포크)

- 문서 커밋 `30d9f20`(CHANGELOG 한 줄의 태그명 `v0.5-mcp-surface`→`v0.5-mcp`, 단계 표, 버전 줄)에
  태그 `v0.5-mcp`(라이트웨이트 — v0.3/v0.4와 동일 방식).
- 포크 push: `git push fork jayme-maker/agent-desktop-android v0.5-mcp` → exit 0 ·
  `32bc35e..30d9f20` + `* [new tag] v0.5-mcp`(`bench/results/b1/b1-push.log`) ·
  `git ls-remote fork`로 확인(브랜치=로컬 HEAD, `refs/tags/v0.5-mcp`=30d9f20). origin은 403 → 포크만.
- 남은 것: 벤치 재실행(모델 서인 키) · origin push(403) · 실 폰(오너 연결).

## B2 — 규율 델타 (D4 스킬텍스트 · D5 diff/드릴 · D6 내성)

### D4 — 스킬텍스트 (v0.6-skills)

- `skills/phone-use/SKILL.md`(신규): 바깥 에이전트가 폰 표면을 쓰는 법 — 켜고 연결(DEBUG_MCP·adb forward·
  curl), 스냅샷→레프(@s1:e3)→액션→재읽기 검증, 엔벨로프 해석(ok/error.code/suggestion/recovery/disposition),
  스탈레프·모호 거부 해석, 게이트 카드(전송·삭제·민감필드), 다섯 도구와 ref prop, 내성 카탈로그 표.
- 헤더: 출처(agent-desktop 규율, Apache-2.0 / 기반 OpenPhoneUse, MIT) + 버전 줄 `표면: 앱 11/0.1.0`.
- 테스트 `PhoneUseSkillTest`(1개): 파일 존재 + 다섯 도구 이름 + 레프 문법(@s1:e3) + 버전 줄 + 헤더·출처·
  카탈로그 행(핀 스타일).
- 증거: `./gradlew assembleDebug testDebugUnitTest` · exit 0 · `BUILD SUCCESSFUL in 2m 2s` ·
  `tests=1795 skipped=4 failures=0 errors=0`(TEST-*.xml 188개 합, +1 파일 +1 테스트) ·
  APK 37,326,436B(스펙 불변) · 커밋 dfcef72 · 로그 `bench/results/b2/d4-build.log`.

### D5 — diff/드릴 (v0.7-diff-drill)

- `get_screen` props 두 개: `since`(이전 스냅샷 @s1/s1/1 → 변화 줄: 추가 +·사라짐 −·이동 ~, 각 줄은
  레프 싣음)·`root`(드릴 시작 레프 @s1:e3 또는 [n] → 그 서브트리만, 줄·레프 유지).
- 로직: `Refs.diff`(정체=캡처-프루프 (window,class,label); 빈 라벨은 위치가 정체)·`Refs.subtree`(같은
  윈도+path 접두)·`ToolExecutor.getScreen`(엔벨로프 additive: since/added/gone/moved·root/subtree;
  거부 STALE_REF/INVALID_ARGS + 심판하는 화면, not_delivered/safe, 화면 무접촉).
- 스펙+prompt: get_screen props, `AgentPrompt`의 get_screen 줄 한 구절, 스킬텍스트(get_screen 행·
  since/root 불릿·data 행).
- 테스트: `ScreenDiffDrillTest`(6개 — 이동·추가·스탈 거부·레프 드릴·번호 드릴·나쁜 루트 거부,
  페이크 화면, RefResolutionTest 스타일) · `ToolSpecsPinTest` 해시 갱신(BARE `cebfcadf…`,
  FULL `98ac1bb4…`).
- 증거: `./gradlew assembleDebug testDebugUnitTest`(`bench/results/b2/d5-build.log`) · exit 0 ·
  `BUILD SUCCESSFUL in 1m 17s` · `tests=1801 skipped=4 failures=0 errors=0`(+6) ·
  APK 37,704,565B · 커밋 195791d · 필터 빌드 `d5-pin{,2,3,4}.log`(컴파일 2·해시 실패 1 → 갱신).

### D6 — 내성 카탈로그 (v0.8-resilience)

- 표(도구×동작 → delivery×retry): DESIGN.md `## 내성 카탈로그` 섹션 + 스킬텍스트의 같은 표.
  읽기=none/safe · 배달=delivered_unverified/unsafe(`Refs.actionData`) · 레프 거부·카드 거부=
  not_delivered/safe(`Refs.error`) · 인터럽트(배열 중간)=delivery_uncertain/unknown · 재읽기
  검증=delivered_verified/safe.
- 테스트 `ResilienceCatalogPinTest`(1개): 서빙 도구별 행이 `Refs` 기본과 같고, not_delivered 행의
  토큰이 `Refs.error` 기본과 같고, 네 delivery 값×retry 세 값이 나오고, 두 파일의 표가 서로 같다.
- 증거: `./gradlew assembleDebug testDebugUnitTest`(`bench/results/b2/d6-build.log`) · exit 0 ·
  `BUILD SUCCESSFUL in 33s` · `tests=1802 skipped=4 failures=0 errors=0`(+1) ·
  APK 37,704,565B · 커밋 f826037 · 태그 v0.8-resilience(아래 로그 커밋).

### D7 — 설정 토글 (v0.9-settings)

- 플래그 하나, 두 문: `SettingsStore.mcpSurface`(저장, 기본 꺼짐) — 브로드캐스트(`DEBUG_MCP`/`DEBUG_MCP_STOP`)와
  설정 스위치(설정>폰 조작 '폰 표면', tr("en","ko"))가 같은 플래그를 토글. 서빙이 플래그를 따라
  (`SurfaceSwitch`: 켜면 기본 포트·끄면 정지·반복 무효), 서빙은 켜짐/꺼짐 뒤 플래그를 쓴다(거부 3곳 = 꺼짐 —
  스위치가 진실을 읽음). 게이트 불변: 실행자 trustUserAuthorized=false, 카드-시작과 동일.
- 테스트 `SurfaceSwitchTest`(3개 — 토글이 서빙+플래그 켜짐/꺼짐, 브로드캐스트와 같은 상태, 기본 꺼짐;
  `MemoryPrefs` 페이크 스토어, `DictationWaitSettingsTest` 방식).
- 증거: `./gradlew assembleDebug testDebugUnitTest`(`bench/results/b3/d7-build.log`) · exit 0 ·
  `BUILD SUCCESSFUL in 1m 46s` · `tests=1805 skipped=4 failures=0 errors=0`(TEST-*.xml 191개 합, +1 파일 +3 테스트) ·
  APK 37,704,565B · 커밋 fa4eab2 · 태그 v0.9-settings(아래 로그 커밋).

### D8 — 이미지 콘텐츠 (v0.9.1-image)

- 표면이 슛을 싣는다: 서빙 콘텐츠 = 텍스트 블록(엔벨로프+프로즈, 20,000자 절단 그대로) + 이미지 블록
  (`type:"image"`·`mimeType:"image/jpeg"`·실행자가 찍은 마크 슛의 base64 — 모델 사본이 달아 주는 것과 같은 주스).
  절단 규칙은 별개(`McpSurface.MAX_IMAGE_CHARS` 1,000,000자 ≈ 750KB): 넘는 이미지는 잘리지 않고 통째로 제외.
  서빙 실행자는 설정 '모델에 보내는 화면 내용'을 따라(글자만=스냅도 안 찍힘 — serveMcp의 실행자가 플래그를 씀,
  브로드캐스트·스위치 양쪽 문이 같은 실행자). 측정 로그: 서빙 호출마다 `MCP_MEASURE: <도구> text=<n>chars
  lines=<n> image=<n>chars|none|<n>chars omitted` 가 logcat 태그 `PhoneUse`로.
- 테스트 `McpSurfaceTest`(+2, 스탈레프 1개 보강): 슛이 텍스트 뒤 이미지 블록으로 싣힘(텍스트 블록 불변·
  base64 `AQID`), 상한 넘는 슛(750,001B→1,000,004자)은 통째로 제외+omitted 기록, 측정 줄(크기·줄 수) 핀,
  레프 거부도 심판한 화면을 싣음(content 2블록). `text()` 헬퍼는 텍스트 블록만 모은다.
- 증거: `./gradlew assembleDebug testDebugUnitTest`(`bench/results/b3/d8-build.log`) · exit 0 ·
  `BUILD SUCCESSFUL in 34s` · `tests=1807 skipped=4 failures=0 errors=0`(TEST-*.xml 191개 합, +2 테스트) ·
  APK 37,704,565B · 커밋 6e60a3a · 태그 v0.9.1-image(아래 로그 커밋) · 실패 로그 두 개:
  `d8-pin.log`(컴파일 — `first` 임포트 빠짐) · `d8-test1.log`(1807 중 1 실패 — 글자만 비교가 보호앱 경로로감).
- 남은 것: 스킬텍스트 행(토글·이미지) · 벤치 스모크 · origin push(403) · 실 폰 · 이미지의 기기 증거.

### 스킬텍스트·스모크 (토글·이미지 행, 프록시→벤치 — 커밋본 `docs/media/b3d8/`)

- 스킬텍스트: `skills/phone-use/SKILL.md`에 토글 행(켜고 연결 2 — 스위치도 같은 플래그)·이미지 행
  (콘텐츠=텍스트+이미지 블록, 별개 상한 1,000,000자, 글자만 설정, `MCP_MEASURE` 줄) — 버전 줄
  (`표면: 앱 11/0.1.0`) 그대로, 핀테스트 초록(`bench/results/b3/d8-skill.log`, BUILD SUCCESSFUL 5s) ·
  커밋 99c1dc2.
- 프로바이더 배선: 프록시(127.0.0.1:15721)가 `/v1/models`·텍스트 콜·도구 콜을 받는다(수 초). 이미지는
  **비전 모델만** — `z-ai/glm-5.3-flash`는 이미지 블록에서 행(`HTTP=000`, 45s), `nemotron-3.5-super-vl`은
  슛을 읽어 답함. 앱 쪽은 DataStore 파일(`files/datastore/settings.preferences_pb`)을 프로세스 정지 후
  직접 씀: `auth_mode=COMPATIBLE`·`compatible_base_url=http://10.0.2.2:15721/`·`model_compatible` —
  켠 뒤 serializer 재쓰기(엔트리 보존+`notifications_asked` 추가)로 파싱 확인. 키는 비움(로컬 서버는
  헤더 없음).
- 벤치 1작업(`settings-timeout` — 화면 대기 30초→2분): 1차 glm은 `step=1 open_uri` 후 슛이 실린
  2모델콜에서 행 → 스톨 탐지(300s)로 `DEBUG_STOP`(모델 콜에 타임아웃이 없어 무음 대기 — 벤치 스톨이 받침).
  2차 크래시: 락 파일(1차 pid)의 `tasklist` 출력이 코드페이지(UTF-8 디코드 실패) — 락을 지우고 재실행.
  3차 nemotron-vl+`--no-video`(ffmpeg 없음): **`pass in 25.6s, 4 model turns`** · 컨펌 0 ·
  `screen_off_timeout` 30000→120000(체크 ✓, 클린업 30000) · 리포트 `bench/results/20261213-133638/report.md`.

| 무엇 | 명령 · exit | 핵심 출력 |
|---|---|---|
| 프록시 | `curl /v1/models` · `chat/completions`(텍스트·도구·이미지) · 0 | 모델 열거 · 텍스트 `ok` · `tool_calls` · 이미지: glm `HTTP=000` 45s / vl이 슛 설명 |
| 프로바이더 | pb 쓰기+재기동 · `DEBUG_MODEL` · 0 | `DEBUG_MODEL: nvidia/nemotron-3.5-super-vl-120b-a12b` · pb 엔트리 보존( serializer 재쓰기) |
| 서빙 이미지 | `DEBUG_MCP`+`curl tools/call get_screen` · 0 · 45,098B | `MCP_MEASURE: get_screen text=370chars lines=7 image=44552chars` · 블록 2: 텍스트(첫 줄 `{"ok":true,…`) + 이미지 `image/jpeg`(`ffd8ff`) · 슛 33,413B(`served-shot.jpg`) |
| 벤치 | `run.py settings-timeout --model <vl> --no-video` · 0 | `pass in 25.6s, 4 model turns` · 평균/턴 model 3936ms ttfb 846 first_out 3340 tool 1822 settle 896 read 14 · `in=20056→20469tok`(이미지 토큰 실림) |

- 측정 로그: `d8-proxy.log`(프록시 프로브) · `d8-bench.log`(1차) · `d8-bench2.log`(3차) ·
  `d8-served.json`/`d8-served.txt`(서빙 답) · `d8-pin.log`/`d8-test1.log`(코드 단계 실패) ·
  슛 `docs/media/b3d8/served-shot.jpg` · DESIGN.md B1(표면 이미지 행·테스트 5개).
- 정지: `DEBUG_MCP_STOP`(표면+플래그 꺼짐) · `adb emu kill` · 락 파일 제거. 디스크는 프록시 배선 유지
  (`auth_mode=COMPATIBLE`·모델=vl·화면 내용=ALL) — 재개 시 배선 불필요.
- 남은 것: 벤치 재실행(다른 모델·스위트) · origin push(403) · 실 폰(오너 연결) · 이미지 블록을 소비
  클라이언트에서 걸치는 쪽(표면 밖).

### 기기 증거 (에뮬레이터, 커밋본 `docs/media/b2c/` — 작업본 `bench/results/b2c/`)

| 무엇 | 명령 · exit | 핵심 출력 |
|---|---|---|
| 재기동 | 기동 줄에서 `-wipe-data`만 빼고 `emulator -avd s3 …` · 0 | `BOOT=1`(`Boot completed in 48966 ms`) · 설치본·접근성 설정은 디스크에 유지 |
| 설치+접근성+깨우기 | `install -r -g` · `settings put secure enabled_accessibility_services com.phoneuse/…` · `accessibility_enabled 1` · `pidof`+`Bound services` 확인(죽었으면 `accessibility_enabled` 0→1 토글) · `WAKEUP`+`wm dismiss-keyguard`+`HOME` · 0 | `Success` · `pidof` 4070 · `dumpsys accessibility` → `Bound services:{Service[label=OpenPhoneUse,…]}` · `DEBUG_DUMP` 레프 줄 `…@s1:e27` |
| 켜짐 | `am broadcast -a com.phoneuse.DEBUG_MCP --ei port 9000` · 0 | logcat `PhoneUse`: `DEBUG_MCP: serving on port 9000 (tools get_screen, tap, type_text, batch, wait)` |
| 도구 목록 | `adb forward tcp:9000` + `curl …tools/list` · 0 · 5,803B | `n=5 tap type_text wait batch get_screen` |
| 1차 화면 | `tools/call get_screen` · 0 · 1,790B | 엔벨로프 `snapshot:"s1"` + 홈 27줄 `@s1:e1…e27`(logcat `DEBUG_DUMP`의 레프 줄과 같은 화면) |
| since 왕복 | 설정 앱 연 뒤 `get_screen since=s1` · 0 · 4,388B | `added:12 gone:22 moved:5` · 변화 줄(레프 싣음): `+ [1] LinearLayout "Search Settings" … @s2:e1` · `~ [13] FrameLayout "location in use." … was @s1:e23` · `- [1] ScrollView … @s1:e1` |
| 루트 드릴 | `get_screen root=@s2:e1` · 0 · 461B | 서브트리만: `root:"@s2:e1","subtree":1` + 3줄(`[1] LinearLayout "Search Settings" … @s2:e1`) — 줄·레프 유지 |
| 스탈레프 | `get_screen root=@s9:e1` · 0 · 1,811B | `isError:true` · `code:"STALE_REF"` + `delivery:"not_delivered","retry:"safe"` + 심판하는 화면 |
| 정지 | `DEBUG_MCP_STOP` 후 같은 curl · 0 | logcat `DEBUG_MCP_STOP` · curl `exit=52`(빈 답) — 포워딩은 남고 서빙만 끝 |

- 스크린샷: `DEBUG_SHOT` → `adb pull …/pu_shot.jpg` 52,266B(`shot.jpg`) — 설정 화면(since/root의 그 화면).
  오래된 잔여본이 pull되지 않게 `rm`으로 먼저 비움.
- 재현: `bash bench/results/b2c/run.sh`(adb+curl만; 커밋본 `docs/media/b2c/run.sh`) · 명령+exit 전체: `commands.txt`(push+ls-remote 포함).
- 주의: (1) `install -r` 위는 접근성 서비스를 죽인다 — 같은 값 재기입만으로는 안 붙을 수 있어(이전 시도가 전량
  `exit=52`) 스크립트가 `pidof`+`Bound services`로 확인하고 죽으면 `accessibility_enabled` 0→1 토글로 다시 붙인다.
  (2) logcat 줄은 시각으로 시작(`12-13 11:55 …`) — `grep '^\['`은 절대 안 붙고 `grep '@s'`(레프 줄 끝)이 붙는다.
  (3) 에뮬레이터 백그라운드 한도·`MSYS_NO_PATHCONV`·재기동 방식(−wipe-data)은 B1과 동일.
- 남은 것: 벤치 재실행(모델 서인 키) · origin push(403) · 실 폰(오너 연결) · 이미지 콘텐츠.
- 증거 후 정지: `adb emu kill`(표면은 `DEBUG_MCP_STOP`으로 이미 꺼짐).

### 기기 증거 — 설정 토글 (에뮬레이터, 커밋본 `docs/media/b4/` — 작업본 `bench/results/b4/`)

- 경로: 설치+접근성 → 앱 → 메뉴 버튼 → 서랍 → 설정 → '표면' 행까지 내리면서 `scan1..4` → **스위치 탭**
  (`input tap 938 1065`). `DEBUG_MCP` 브로드캐스트는 여기 없다 — 탭이 유일한 켜 손이다.

| 무엇 | 명령 · exit | 핵심 출력 |
|---|---|---|
| 재기동 | 기동 줄에서 `-wipe-data`만 빼고 `emulator -avd s3 …`(데타시) · 0 | `Boot completed in 46559 ms` · `sys.boot_completed=1` · 설치본·접근성 설정은 디스크에 유지 |
| 설치+접근성+깨우기 | `install -r -g` · `settings put secure enabled_accessibility_services com.phoneuse/…` · `accessibility_enabled 1` · `pidof`+`Bound services` 확인(죽으면 `accessibility_enabled` 0→1 토글) · `WAKEUP`+`wm dismiss-keyguard`+`HOME` · 0 | `Success` · `versionCode=11` · 첫 확인 `Bound services:{}`(죽음) → 0→1 토글 후 `Bound services:{Service[label=OpenPhoneUse,…]}` · `DEBUG_DUMP` 레프 줄 `…@s1:e27`(홈 27줄) |
| UI 경로 | 앱 → 메뉴 → 서랍 → 설정 → 내리면서 `scan1..4` · 0 | `scan4`에 행·스위치(`checkable` 3개, 세 번째 `checked=false`, 밴드 `[939,1099]`) |
| 켜짐 | 설정 화면 스위치 탭 · 0 | logcat `DEBUG_MCP: serving on port 9000 (tools get_screen, tap, type_text, batch, wait)` · 더미 `scan4→on-early`에서 스위치가 `checked=false→true`(md5도 달라짐) |
| 도구 목록 | `adb forward tcp:9000` + `curl …tools/list` · 0 · 5,803B | `n=5 tap type_text wait batch get_screen` |
| 서빙 화면 | `tools/call get_screen` · 0 · 89,208B | 블록 2개 — 텍스트 421자(`{"ok":true,…,"snapshot":"s1"…}`+`# Screen` 8줄, `screen-get.txt`) + 이미지 `image/jpeg` 88,608자 · `MCP_MEASURE: get_screen text=421chars lines=8 image=88608chars` · 슛 66,455B(`served-shot.jpg`, `ff d8 ff`) |
| 꺼짐 | 스위치로 탭 후 같은 curl · 0 | logcat `DEBUG_MCP: port 9000 is taken` + `bind failed: EADDRINUSE` · curl `exit=28 bytes=0`(두 번) · `/proc/net/tcp`에 `:2328`(9000) 줄 하나도 없음 · 포워딩은 남음(`forward --list` → `emulator-5554 tcp:9000 tcp:9000`) |

- 주의: (1) **켜짐이 유지되지 않는다** — 탭 후 약 6초(`16:30:44.025 serving` → `16:30:50.248 taken`)에
  플래그가 되돌아가고(`on-early checked=true` → `on checked=false`) 그때 재바인드가 `EADDRINUSE`로 막힌다.
  `serveMcp`가 `mcpSurface` 컬렉터로 재진입하면서 `stopMcp()`+재바인드가 `mcp = http` 할당과 경쟁한다(2단계 몫).
  그래서 **컬은 탭 직후에 받는다** — 더미·스태시를 앞에 두면(런3) 탭+4초의 꺾임에 답을 다 잃었다.
  (2) `get_screen`은 슛을 찍어 느리다 — `-m 15`면 빈 답(런3), `-m 90`이면 89,208B.
  (3) 서빙은 커넥션 하나씩만 받고 `BACKLOG=1`이라, 프로브가 한 번 먹은 뒤의 adb 명령이 ~137초씩 늘기도 했다(런3).
  (4) 끄기의 `exit=28`(타임아웃·빈 답) — B2c의 `DEBUG_MCP_STOP`은 `exit=52`(빈 답)이었다. 증빙은 `bytes=0`과
  `/proc/net/tcp`의 무(無)줄이고, exit 코드는 어느 쪽이든 답이 없다는 뜻이다.
  (5) 에뮬레이터 데타시는 `cmd //c start`로 안 된다 — MSYS가 `//c`를 바꿔쳐 에뮬레이터가 안 뜨고 `emu.log`에
  cmd 배너만 남는다. PowerShell `Start-Process`로 띄운다(`-PassThru`로 pid, `-RedirectStandardOutput`로 log).
  (6) `install -r` 위는 접근성을 죽이고 재기입만으로는 안 붙는다(0→1 토글) · logcat 줄은 시각으로 시작 ·
  `MSYS_NO_PATHCONV=1` · `adb shell cat`는 `\n`→`\r\n` · `-gpu host` — B1/B2c와 동일.
- 재현: `bash bench/results/b4/run.sh`(adb+curl만; 커밋본 `docs/media/b4/run.sh`) · 명령+exit 전체: `commands.txt`.
  실패한 앞 세 번은 `commands-run1..3.txt`·`emu2.log`·`emu3.log`·`after-toolslist.xml`에 그대로 있다.
- 남은 것: 재바인드 경쟁(서피스 코드, 2단계 워커) · 트레이스+스킬 행 · 벤치 전체 · origin push(403) · 실 폰.

### 재바인드 경쟁 (2단계 코드 — 커밋 `The serve in flight owns the surface…`)

- 원인: 탭-켬 후 `serveMcp`가 `mcpSurface` 컬렉터로 재진입한다. 컬렉터의 `set(true)`가 진행 중 서빙
  (`mcp == null`, 잡은 열기 중) 위에서 `stopMcp()`+재바인드를 다시 타서 `mcp = http` 할당과 경쟁하고,
  재바인드는 `EADDRINUSE`로 막히며(1단계 증거: 탭+6초 `serving`→`taken`) 살아 있던 서버까지 닫힌다.
  그래서 플래그가 되돌아갔다.
- 고침(단일 소유자): `SurfaceSwitch`가 `serveMcp`의 잡을 `inFlight`로 들고 — 켜짐 재진입은 무효(서빙이
  상태를 갖는다), 꺼짐은 잡을 취소하고 정지(`stopServing`), 브로드캐스트 문(`serveOn`/`stopServing`)도 같은
  소유자. `serveMcp`는 `Job?`을 돌려주고 리시버는 스위치 문을 탄다. 잡의 꼬리(`open`→`mcp = http`→
  `setSurface`)는 메인에서 원자라 취소점(`first()`) 하나면 충분하다.
- 테스트: `SurfaceSwitchTest`(+3, 총 6) — 재진입 무효(서빙 1회·정지 0·플래그 유지) · 브로드캐스트 문=토글 문
  상태 · flight 중 꺼짐이 취소(다시 켜면 1회 더 봄).
- 증거: `./gradlew :app:testDebugUnitTest --tests com.phoneuse.service.SurfaceSwitchTest`(`bench/results/b5/s1-switch.log`)
  · exit 0 · `BUILD SUCCESSFUL in 46s` · `tests=6 failures=0 errors=0`(TEST-*.xml) · 커밋(아래 로그 커밋의 앞).
- 남은 것(2단계): 서빙 트리(앱 트리 71노드) · 기기 증거 · 스킬 행 · 태그·push.

### 서빙 트리 (2단계 코드 — 커밋 `The served screen is the app's own tree…`)

- 원인: `AccessibilityTreeReader.snapshot`이 `OWN_PACKAGE`(com.phoneuse) 창을 통째로 건너뛴다 — 모델 사본은
  자기 앱 창을 보지 않는다. 서빙 호출의 화면이 바로 그 앱 화면(설정 토글)이라 서빙 트리는 상태바만
  (5노드, app:null — 1단계 증거 `text=421chars lines=8`), 슛은 온화면이었다.
- 고침: 리더에 `includeOwn`(기본 false — 모델 사본 불변), 컨트롤러에 `snapshotServed()`(새 읽기, 창 전부
  포함, shown 등록), 서빙 실행자는 `servedDevice(controller) { controller.snapshotServed() }` 래퍼 —
  스냅샷만 교체하고 나머지는 위임. 리시브 문(브로드캐스트)도 같은 실행자.
- 테스트: `McpSurfaceTest.theServedScreenIsTheAppsOwnTree` — 서빙 트리가 서빙 트리 그대로(확인/취소/저장
  싣고 홈/설정 안 싣음, 라이브의 `snapshot()`은 안 탐).
- 증거: `./gradlew :app:testDebugUnitTest`(`bench/results/b5/s2-test.log`) · exit 0 ·
  `BUILD SUCCESSFUL in 54s` · `tests=1811 failures=0 errors=0`(TEST-*.xml 합, +4) · 커밋(로그 커밋의 앞).

### 서피스·트레이스+스킬 행 (2·3단계 코드 — 커밋 `The envelope carries the session…`)

- 무엇: `get_screen` 엔벨로프가 세션을 싣는다 — 포그라운드 앱(`app`), 창 체인(`chain`: 창 루트 하나에 행
  하나 — `id`, `type`(app/system), `nodes`(그 행에 실린 요소 수)), 세션 스냅샷 트레이스(`trace`: 새 읽기
  한 세그먼트 — `id`, 첫 읽기 이후 `ms`, 직전 대비 `change{added,gone,moved}`). 위는 스냅샷 자기 키 위에
  additive — 스키마·호환 그대로. 트레이스 8칸 상한, 첫 칸의 변화는 화면 전체가 뜬 것(`emptyRef`).
- 체인 출처: `TreeCompressor.compress`가 `roots`×`systemWindowIds`×`elements.windowId`로 `ChainLink`를
  깎는다 — `CompressedScreen.chain` 기본값 빈 목록이라 모델 사본·기존 호출은 그대로. 서빙 엔벨로프도 같은
  `screenData`를 탐 — 앱·체인·트레이스를 함께 싣는다.
- 테스트: `ScreenDiffDrillTest.theEnvelopeCarriesTheAppChainAndTheSessionTrace`(+1, 총 1812) — 체인
  app/system 행·노드 수, 트레이스 s1/s2·ms·change(첫칸 added=2, 둘째 added=3/gone=1/moved=0).
  `McpSurfaceTest.theServedScreenIsTheAppsOwnTree` — 서빙도 체인(3노드)·트레이스(added=3) 싣음.
  `ToolSpecsPinTest` — get_screen 설명 줄이 바뀌어 해시 둘 갱신(BARE `8e7215…`·FULL `e5785a…`).
- 스킬 행(`skills/phone-use/SKILL.md`): 토글(2 — 스위치 탭 뒤 서빙이 상태: 켜짐 유지, 끄기만 정지) ·
  서피스(항목 2 — 서빙 트리가 앱 자기 화면; 포그라운드 앱+체인이 엔벨로프에) · 트레이스(도구 행·`data`
  해석 — 체인=창들, 트레이스=세그먼트 한 칸/직전 대비). 버전 줄 `표면: 앱 11/0.1.0`·`도구 다섯:` 행
  유지 — `PhoneUseSkillTest` 초록.
- 증거: 첫 런(`bench/results/b5/s4-test.log`) exit 1 · `failures=2`(핀 해시 둘뿐 — `but was`가 실제
  해시) · 외 전 초록. 갱신 후(`s5-test.log`) `./gradlew :app:testDebugUnitTest :app:assembleDebug`
  exit 0 · `BUILD SUCCESSFUL in 1m 12s` · `tests=1812 failures=0 errors=0`(TEST-*.xml 합) ·
  APK `app-debug.apk` 37,452,591B · 태그 `v0.10-surfaces`(가벼움) · owner push 브랜치+태그 후
  `ls-remote` 확인 · origin: 403(미시도).
- 남은 것: 벤치 전체(3단계 워커) · origin push(403) · 실 폰.

### 벤치 전체 (3단계 — 측정: 작업별 결과+리포트)

- 무엇: 태스크 31개 전체 — `bench/run.py --no-video --model nvidia/nemotron-3.5-super-vl-120b-a12b
  --out bench/results/b6`(스위트 v1) · 실행 25 · 스킵 6(`docs-report, slides-deck, sheets-table, gmail-draft,
  ai-claude-ask, ai-claude-to-doc` — needs 미달: 에디터·계정·claude 앱) → **측정 안 함** · 표면 켬
  (브로드캐스트, 도구 다섯)·프록시 15721·설치본 vc=11 APK 37,452,591B · 1차 창이 2h 한도에 킬(21/31) →
  `--resume`(멱등, env-crash만 버림)으로 25/25.
- 성공: **pass 10 + pass\* 14 = 24/25** · fail 1(`web-to-alarm` 44.8s — 답에 `sunset`·`alarm` 둘 다 없음,
  컨펌 1) · stalled 0 · capped 0 · env-crash 0 · 컨펌 2(`web-to-alarm`, `maps-cafes`).
- 시간: 벽 **2h29m**(18:15:37→20:44:55, 두 창: 21작업 2h + 4작업 29m) · 작업당 6.9s(`clock-timer`)~
  1355.9s(`maps-cafes`) · 턴 합 766 · 평균/턴 model 5306ms ttfb 1854 first_out 4604 tool 3110 settle 866
  read 417.
- 크기: APK 37,452,591B · 결과 디렉토리 396M(스톱시트·로그캣 위주, 커밋 안 함) · 커밋본 `docs/media/b6/`
  (리포트·results·run·commands·작업별 result/reply/cards/trace).
- 표(작업별 — 성공·시간·턴·컨펌):

| 작업 | 결과 | 시간 | 턴 | 컨펌 |
|---|---|---|---|---|
| settings-timeout | pass | 42.0s | 6 | 0 |
| settings-dnd | pass | 50.7s | 11 | 0 |
| contact-create | pass | 115.4s | 13 | 0 |
| clock-timer | pass\* | 6.9s | 2 | 0 |
| fact-everest-k2 | pass | 10.9s | 2 | 0 |
| research-multihop | pass | 11.1s | 2 | 0 |
| research-table | pass | 18.4s | 2 | 0 |
| chrome-wikipedia | pass\* | 690.5s | 93 | 0 |
| web-to-alarm | fail | 44.8s | 6 | 1 |
| game-tictactoe | pass\* | 746.0s | 146 | 0 |
| game-2048 | pass\* | 496.5s | 47 | 0 |
| game-minesweeper | pass\* | 790.9s | 78 | 0 |
| bedtime-routine | pass | 82.8s | 12 | 0 |
| battery-saver | pass\* | 108.3s | 17 | 0 |
| bigger-text | pass | 191.2s | 18 | 0 |
| baking-convert | pass | 13.5s | 1 | 0 |
| place-to-contact | pass | 65.5s | 12 | 0 |
| maps-transit | pass\* | 217.7s | 26 | 0 |
| maps-cafes | pass\* | 1355.9s | 119 | 1 |
| youtube-tutorial | pass\* | 98.3s | 13 | 0 |
| shopping-compare | pass\* | 228.9s | 25 | 0 |
| news-brief | pass\* | 811.9s | 78 | 0 |
| trip-plan | pass\* | 79.5s | 8 | 0 |
| recipe-to-sms | pass\* | 109.3s | 12 | 0 |
| wiki-deep-read | pass\* | 137.5s | 17 | 0 |

- 함정: (1) `PYTHONUTF8=1` 전역에서 `tasklist`(`text=True`) 크래시 — 락 확인이 죽는다:
  `env -u PYTHONUTF8 PYTHONIOENCODING=utf-8`로 실행, 락은 rm 후 재실행. (2) `DEBUG_MCP` 레시버는
  **바인딩된 서비스**에 산다 — 미바인드 첫 브로드캐스트는 `result=0`에도 소실(서빙 줄·tcp 없음):
  바인딩 확인 후 재브로드캐스트로 도구 다섯(`tools/list` 5,892B). (3) stdout 블록버퍼가 2h 킬에 날아
  1차 `run-out.txt` 0행 — 진지는 작업별 `results.json`(작업 끝 저장), 리주메는 `python -u`.
  (4) 접근성 바인딩 지연 — 리바인드 3회 빈 `Bound services:{}`(프로세스 2050), 3232로 뜬 뒤 바인딩:
  작업별 리바인드(`wait_service`)가 받침. (5) 모델 콜 타임아웃 없음 — 무이동 300s=`stalled` 판정
  (이번엔 0건), 40분=`capped`(0건). (6) `bench/results/`는 gitignore — 증거는 `docs/media/<step>/`
  복사본으로 커밋.
- 증거: `bench/results/b6/{report.md,results.json,run.json,run-out.txt(28행),commands.txt}` · 커밋본
  `docs/media/b6/`(25작업 디렉토리) · setup 로그(`commands.txt` 1~136행: 부팅·설치·접근성·표면·프록시·
  스크린캡 1,397,618B) · push: 포크+owner 브랜치(태그 불요) 후 `ls-remote` 확인 · origin: 403(미시도).
- 남은 것: 리뷰 항목 심사(pass\* 14 — 판정자 필요) · 스킵 6작업의 needs(에디터·계정·claude 앱) ·
  origin push(403) · 실 폰.

## B5 — 모델 직접 추가 (ccswitch 슬러그 18 · http 개방) → p100-1

- 변경(8파일): `ModelProviders.presets(COMPATIBLE)`=`CCSWITCH_MODELS`(18슬러그) · `CompatibleEndpoints` 프리셋 2(`ccswitch (emulator)` 10.0.2.2 / `ccswitch (LAN)` 192.168.1.217)+`CLEARTEXT_HOSTS` 4(217·161·105·162) · `network_security_config` 도메인 4(주석="우리 빌드"의 개방) · `SettingsScreen` 칩 그룹 "On this phone or the LAN" · 서비스 `DEBUG_BASE_URL` 브로드캐스트 → `setCompatibleBaseUrl` · 테스트 2(`CompatibleEndpointsTest` 호스트4+프리셋2, `ModelProvidersTest` 18슬러그+P100-1) · `bench/run.py` `lock_device` `errors="replace"` — tasklist가 한국어(cp949)로 뽑아 `PYTHONUTF8=1` 셸에서 디코드 크래시(reader thread→stdout None→`in None`), 워커 셸에선 살았음.
- 초록: `./gradlew :app:testDebugUnitTest` exit 0 · `BUILD SUCCESSFUL in 52s`(`test2.log`, 핀테스트 포함) · 핀테스트 단독 `pin.log` exit 0 32s · `build4.log` 9s.
- 메뉴 증거(에뮬레이터, 커밋본 `docs/media/b5/`): 모델 칩 탭 → 시트 — 서빙 `get_screen`(자기 창 포함)에 슬러그 행(`models-menu.txt` 3단: 위 14행 → P100-1 탭 후 `checked` → 스크롤 아래 4개) · 슛 `models-menu.jpg` · 칩 `"Model: ccs-http-192-168-1-161-8080/inkling-2-mini-sq-15"`(`chat-model-chip.txt`) · `DEBUG_BASE_URL: http://10.0.2.2:15721/` 브로드캐스트 로그 · 표면 `serving on port 9000` + `tools/list` 5도구.
- 프록시(127.0.0.1:15721): `/v1/models`=`{"models":[{slug,…}]}`(OpenAI `data`/`id` 아님 — 그래서 직접 추가) · 슬러그 직접 콜 `HTTP=200 TIME=1.0s` `model=inkling-2-mini-sq-15` content=""+`reasoning_content`(리더닝 모델 — 사고가 먼저) · 앱 스텝당 in≈20–22k tok, model 47–162s.
- 스모크(`python bench/run.py settings-timeout --model 'ccs-http-192-168-1-161-8080/inkling-2-mini-sq-15' --no-video`):
  - 21:09 `bench/results/20261213-210957/`: **pass** 490.0s turns=4 steps=3 reply="The screen timeout is now set to **2 minutes** (th…" — 전 경로(벤치→앱→프록시→P100-1→답변) 증명.
  - 22:07 `.../20261213-220735/`: **stalled** 1129.1s turns=0 — 원인은 에뮬레이터 adb 명령 채널 동사(22:19:27~22:26:56): 슛 전부 0B, 체크 got="", `logcat -d`="", adbd 라인 없음 — `adb logcat` 스트림만 생존. 앱은 6스텝 완주(22:08:07~22:21:35), `finish` 요약, `chat.db` id62 ASSISTANT(steps_json 570B)에 답이 산다. 벤치 폴링(reply_after=cat · parse_timings=`logcat -d` · 체크=shell)이 전부 ""/None → turns=0·stalled. 환경(채널)이지 앱·모델·프록시 아님.
  - 재실행 23:39(`.../233924/`): **stalled** 306.8s turns=0 — 스텝1 콜(23:40:02)이 300s+ 무답; 프록시 `/v1/models`는 0.077s로 살는데 chat 경로만 hang(프로브 HTTP=000 60s); 앱 `DEBUG_STOP`(23:45:06)→"Stopped"(id64).
  - 재실행 23:55(`.../235546/`): **stalled** 304.4s turns=0 — 같은 패턴(스텝1 304s 무착지); 업스트림에 161:8080 소켓 없음(프록시→P100-1 콜이 안 나감).
  - 재실행 00:12(`.../001206/`): **stalled** 304.4s turns=0 — 프로브가 16.5s(살음)↔100s(죽음)로 요동; 스톨이 앱 콜을 안 죽여 좀비 클라이언트 3개(끝=claude 세션 3·keep-alive).
  - 진단: 앱(pid 14958 불변, 23:56:03~)·벤치·프록시(cc-switch 14240)·P100-2(0.85s)·P100-3(0.37s)·vl(0.4s) 다 정상 — **P100-1 백엔드(161:8080)를 여러 세션이 공유**(프록시 물린 claude 3개 + netsimd 경유 앱): 스텝1이 실은 **394s**(in≈20k · prefill 245s + 생성 148s · ttfb 0.5s)인데 시계가 300s라 사고 중에 세 번 발했고, 스톨과 함께 앱 콜이 죽어 좀으로 보였을 뿐. 프로브(16~55s)는 슬럼이 빌 때만 새고 콜 중 프로브는 뒤에서 대기 — 직접 `/v1/models`도 25s hang(서버 루트가 prefill에 바쁨). 21:09의 스텝 47~162s는 여유 있었을 때. 크래시·킬·ANR 이벤트 0(`am_proc_died`·`am_kill`·`am_crash`); 로그캣 버퍼는 매 런 클리어.
  - 6번째 00:26(`.../002600/`): `STALL_S` 300→600(리더닝 스텝이 수 분 — 300s가 세 번 사고 중에 발동)으로 재실행 — 스텝1~3 **착지**(open_uri 394s · wait 338s · tap "Screen timeout After 30 seconds" 295s — 모델이 시각 행까지 찾음), 스텝4(2분 고름)는 생성이 120s+ 무음 → 앱 `readTimeout(120s)`가 `ModelFailure.NETWORK`("Couldn't reach the model"·id70 00:51:12) → 채점 **fail**(30000) · wall 1486s. 시계 600이 스톨 대신 자연 종결을 기다림(스텝3 타이밍+428s<600). 스트림 콜은 `callTimeout(0)`·읽기 120s — 앱 시계도 정상.
- 남은 것: 실 폰(192.168.1.217 도달·P100 행 탭) · 벤치 전체 p100-1(스모크 패스 후 오너 판단) · 스모크 재실행(슬럼 여유 때 — 스텝4가 읽기시계에 잘림) · b6 리뷰 심사(pass\* 14).

## 버전

- `v0.3-snapshot-refs` = 5d7bce8 (14 파일) · fork push: 브랜치+태그 ✓, origin: 403.
- `v0.4-works` = debeff4 (이 줄을 쓴 커밋이 그 다음) · versionCode 10→11, versionName 0.0.10→0.1.0.
- `v0.5-mcp` = 이 줄을 쓴 커밋(01faa4d 다음 문서 커밋) · 표면은 디버그 레이어라 버전 유지(11/0.1.0) · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.5.1-mcp-device` = `edad6dd`(기기 증거 커밋; 이 줄을 쓴 커밋은 그 다음) · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.6-skills` = 이 줄을 쓴 커밋(스킬텍스트 커밋 dfcef72 다음) · 스킬텍스트+핀테스트 · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.7-diff-drill` = 이 줄을 쓴 커밋(get_screen 커밋 195791d 다음) · since/root+diff/drill+테스트 · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.8-resilience` = 이 줄을 쓴 커밋(카탈로그 커밋 f826037 다음) · 내성 카탈로그+핀테스트 · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.8.1-device` = `7ac0341`(기기 증거 커밋; 이 줄을 쓴 커밋은 그 다음) · since/root+스탈레프의 기기 증거 · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.9-settings` = 이 줄을 쓴 커밋(토글 커밋 fa4eab2 다음) · 설정 토글+테스트 · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.9.1-image` = 이 줄을 쓴 커밋(이미지 커밋 6e60a3a 다음) · 표면 이미지 블록+별개 상한+측정+테스트 · 포크 push: 브랜치+태그 ✓, origin: 403.
- `v0.9.2-device` = 이 줄을 쓴 커밋(기기 증거 커밋 6a487dc 다음) · 설정 토글의 기기 증거(스위치 탭→서빙→이미지 블록→꺼짐) · 포크/owner push: 브랜치+태그 ✓, origin: 403.
- `v0.10-surfaces` = 이 줄을 쓴 커밋 · 엔벨로프 체인·트레이스+스킬 행+핀해시 · owner push: 브랜치+태그 ✓, origin: 403.
- `v0.11-models` = 이 줄을 쓴 커밋 · 슬러그 18 프리셋+http 4호스트 개방+DEBUG_BASE_URL+벤치 잠금 인코딩+스톨시계 600+메뉴·스모크 증거 · 포크/owner push: 브랜치+태그 ✓, origin: 403.

### 빌드 4 (`bench/results/s2/s2-build4.log`, 버전 업)
`./gradlew assembleDebug` · exit 0 · `BUILD SUCCESSFUL in 36s` · APK `app/build/outputs/apk/debug/app-debug.apk`
37,072,546B · 재설치 `Success` · 기기 `versionCode=11` · 설치 후 `DEBUG_DUMP`+`DEBUG_TAP "@s1:e9"` →
`DEBUG_REF: @s1:e9 -> tapped=true`, `screen_off_timeout=120000` 그대로 — 태그와 설치본이 같은 빌드.
## B9 — 권한 3단계 (보수/자동/full) — 계획·결정 (2026-12-14)

기획서: DESIGN-CLICKPHONE.md §3·§5-a·§5-d·§5-e. 태그 목표: v0.13-perm-modes. 커밋 규칙: 태그+CHANGELOG 한 줄+포크·owner push.

### 결정(코드 지점 확인 후)

1. **모드 enum·정책 테이블 = RiskGuard.kt(risk)**: `PermissionMode{CONSERVATIVE,AUTO,FULL}` + `carded(category, mode, mustAsk, tainted)`:
   - CONSERVATIVE = 오늘 그대로(`mustAsk || category !in {SEND,CHANGE}`) — mustAsk=스위치||taint.
   - AUTO = `{SEND,MONEY,DELETE,SECURITY}` 카드, CHANGE는 taint일 때만 카드(설정 변경 자동), 읽기·타이핑·탐색 자동.
   - FULL = 카드 없음(한도가 잡음). taint=historyTainted||runThirdParty||!trustUserAuthorized||fixedSend(기존 람다에서 스위치만 뺀 것).
2. **ConfirmPolicyGate에 모드·기억·한도·감독**: 생성자 += mode/tainted/memory/limits/watching/pkg/onHandoff. confirm():
   - FULL: 한도 안이면 기록+통과(카드 없음), 밖이면 `inner.confirm`(카드 복귀) — 요약 앞에 한도 밖 표시. watching이면 카드에도 "감독 중" 접두.
   - AUTO: taint·감독 중이 아니고 승인 기억 hit이면 통과. 실제 승인(inner.confirm true)이면 기억에 저장.
   - handToUser(): inner + onHandoff(executor가 runThirdParty=true — 카드 직접입력 takeover의 taint).
   - forClaim이 새 파라미터 전부 복사(ConnectorTools의 forClaim 경로 유지).
3. **승인 기억 = Approvals(agent, 신규)**: key = `pkg|category|요약 첫 줄(타이핑 인용 제외)` — send_sms·전화는 첫 줄이 받는 사람, 화면 탭은 도구+이름+컨텍스트. 범위 `ApprovalScope{TASK,APP,FOREVER}`(설정, 기본 APP):
   - TASK: 실행자 로컬 집합(실행 끝나면 소멸). APP: 전역 맵, **현재 포그라운드 pkg와 같을 때만** hit(앱 나가면 만료=다시 물음). FOREVER: 전역 맵+SharedPreferences("approvals") 영속.
   - 민감 앱: `sensitive[pkg]∈{true,false}`(제안 답, prefs 영속) + `RiskGuard.isSensitivePackage`(payPackages∪socialPackages∪messagePackages∪pkg 힌트 bank/pay/wallet/card/toss/insur/securit).
   - unit test는 appContext=null → 메모리만.
4. **한도 = FullLimits(agent, 신규)**: SEND·MONEY·DELETE 행위로 건수, 요약의 최대 금액(RiskGuard.amountOf)을 더함. 실행당 전송 10·실행당 금액 ₩100,000, 하루 30·하루 ₩300,000(상한은 상수, 오너 조정 여지). 하루는 프로세스 전역+날짜 바뀌면 리셋. **shortcut: 하루 카운터는 프로세스 생존 동안만(재시작 시 리셋) — 영속이 필요하면 DataStore로 올림.** SECURITY는 한도 대상 아님(full=전부 자동, 로그가 잡음).
5. **게이트 우회 경로도 한도**: requiredConfirmation에서 FULL+SEND(user_authorized 스킵)·DELETE(deleteSkips)는 `limits.within` 밖이면 카드로 복귀(요약 먼저 만들어 확인). 게이트 스킵 경로는 게이트가 기록.
6. **도구 allowlist = ScreenToolSpecs**: `AUTO_TOOLS = tap·long_press·type_text·scroll·swipe·pinch·rotate·two_finger_swipe·open_app·open_uri·wait`(오너 답 ⑧; send_sms·삭제 계열·batch·delegate·press_key 제외) + `modeNote(tool, mode)`. ToolExecutor.specs가 모드별 비고를 description에 덧붙임(기본 CONSERVATIVE=무변화 → ToolSpecsPinTest 핀 유지). MCP 표면 specs=executor.specs → 표면·프롬프트 모두 모드 노출.
7. **모듈 배선**: ToolRegistry가 MessagingModule(send_sms·dismiss)·PeopleModule(add_contact)·PhoneModule(asks=전화)에 `d.confirming`을 줌 — 기존 "send_sms는 항상 물어봄"은 SEND&&!claimed 규칙이 유지하고 기억·모드만 추가.
8. **3버튼 바(§2, 이번 단계)**: Confirm 카드(오버레이 CardBody·채팅 CardViews)에 "직접입력" 버튼 3번째. 결과 상수 CONFIRM_TAKEOVER. Overlay/ChatUserGate.confirm: TAKEOVER면 `takeover(summary)`(=executor taint) → handToUser(기존 핸드오프 바) → 카드 재노출(while). UserGate에 `onTakeover(cb)` 기본노피 — Routing/Timed/ConfirmPolicyGate는 위임, Overlay/Chat은 저장+호출.
9. **비밀 필드 자동 노출(답 ⑨)**: type_text가 password/sensitive 필드 만나면 StepFail("use hand_to_user") 대신 `confirming.handToUser("비밀번호 칸 — 직접 입력")` 후 "OK — the user typed it". 탭 경로는 SECURITY 카드의 직접입력 버튼이 경로.
10. **거부 후(답 ⑩)**: cancelled() 문구에 "다른 방법 시도, 못 하면 ask_user로 제안" 한 줄 추가(기존 ask_user 카드=제안 경로). 프로프트에 시도-다른-방법 규칙은 이미 있음.
11. **제안 플로우(답 ⑦)**: AUTO/FULL에서 첫 카드 승인 후, 추정 못 한 앱이면 `ask("이 앱 민감하게 볼까?", [예·민감하게 봐, 아니오, 직접입력])` — 예/아니오는 Approvals.sensitive에 영속, 직접입력은 handToUser. 실행당 앱 1회(suggested 집합).
12. **watch(§5-a)**: executor가 readNow마다 currentPkg 갱신, watching=모드≠CONSERVATIVE&&민감앱. AUTO: 기억 스킵 off+카드에 "감독 중" 접두. FULL: 한도 안이면 자동+로그에 감독 행, 밖이면 카드. 미니 뷰 "감독 중" 표시는 단계 2.
13. **FULL 로그**: ToolExecutor.execute가 `java.util.logging Logger("PhoneUse")`로 액션·fact 기록(UserModule 패턴 — unit test에서 Log.d와 달리 안전, logcat 태그 PhoneUse). 중단 스위치=기존 X·사이드버튼.
14. **설정 UI**: SettingsScreen "폰 조작" 맨 위 ValueRow×2(권한 모드, 승인 기억 범위) — Choice.PERMISSION/APPROVAL_SCOPE + ChoiceDialog. SettingsStore에 flow+setter+prefs.
15. **AgentRunner·MCP 표면**: ToolExecutor에 permissionMode·approvalScope 전달(MCP는 설정에서 읽음).

### 테스트 계획
- carded 매트릭스(3모드×5카테고리×taint) — RiskGuardTest 계열 신규.
- Approvals/FullLimits 단위: 기억 범위 3종·taint 무시·민감 추정·제안 답 영속·한도(밖=카드, 하루 리셋)·금액 파싱.
- ToolExecutor: 모드별 카드(매트릭스), 기억 스킵+재확인, FULL 한도 밖 카드, watch 카드+접두, 제안 플로우 카드, 비밀필드 handToUser, TAKEOVER taint, specs 비고.
- 게이트: ConfirmPolicyGate 단위(모드×claimed×taint).
- 에뮬레이터: 설정 토글로 모드 변경 → 벤치 `settings-timeout` 스모크(AUTO에서 SEND 카드+재확인 생략).
