# LOG — S2/S3 증거 (명령 · exit code · 핵심 출력 · 산출물)

작업 트랩: `C:/Users/J/orca/workspaces/OpenPhoneUse/agent-desktop-android`
브랜치 `jayme-maker/agent-desktop-android` (main 불변). 태그마다 CHANGELOG 한 줄.
빌드/테스트 로그는 파일로 받고 테일만 읽는다 (`s2-build.log`, `s3-*.log`).

## 단계 표

| 단계 | 무엇 | 증거 | 태그 |
|---|---|---|---|
| S1 | 도구 설치 + 초록 빌드 + DESIGN/CHANGELOG | (이전 시도) `./gradlew assembleDebug testDebugUnitTest` exit 0, 12m23s/46 tasks, APK 37,056,158B, 테스트 1784/0/4 | v0.1-design, v0.2-builds |
| S2 | D1 스냅샷-refs + D2 엔벨로프/disposition | 아래 | v0.3-snapshot-refs |
| S3 | 에뮬레이터 기기 작동 증거 | 아래 | v0.4-works |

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

## S3 — 계획

에뮬레이터: SDK에 `emulator`·`system-images`·`cmdline-tools`·AVD 모두 없음(`ls $SDK` = build-tools, licenses,
platform-tools, platforms). 네트워크는 됨(`repository2-3.xml` HTTP 200). Hyper-V 요구사항 출력 = "하이퍼바이저가
검색되었습니다" → WHPX 가속 가능 신호.
- 설치: cmdline-tools → `sdkmanager "emulator" "platform-tools" "system-images;android-XX;google_apis;x86_64"` →
  `avdmanager create avd` → `emulator -avd s3 -no-window -no-audio -gpu swiftshader_indirect`.
- 작업 1개(모델 없이도 진짜 경로): `DEBUG_DUMP`(트리+refs) → `DEBUG_TAP --ei index N`(화면 액션) →
  `settings get system screen_off_timeout` 전후 → `DEBUG_SHOT` + `adb pull`.
- ref의 기기 증거: `DEBUG_TAP --es text "@s1:e3"`가 `Refs.resolve`로 자격 ref를 풀어 누르고,
  스탈/모호면 `Refs.refusal`의 JSON을 로그에 남긴다(서비스 `handleDebug`의 ACTION_TAP 분기, ~8줄).
- 모델 구동 실행(`bench/run.py settings-timeout`)은 서인 필요 — 키가 있으면 재증거, 없으면 "측정 안 함"으로 보고.