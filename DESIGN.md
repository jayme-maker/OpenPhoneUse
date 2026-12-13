# DESIGN — agent-desktop의 컴퓨터-유즈 규율을 안드로이드에

상태: B2 델타(D4 스킬텍스트·D5 diff/드릴·D6 내성). 브랜치 `jayme-maker/agent-desktop-android`(main 불변). 증거 형식은 아래 [증거 형식].

## 방향 (한 문장)

OpenPhoneUse 본체(에이전트 루프·SoM 스크린샷·ToolModule·RiskGuard·벤치·멀티 프로바이더) 위에
agent-desktop의 컴퓨터-유즈 규율(스냅샷-refs → JSON 엔벨로프 → 엄격 해결 → 헤드리스 액션 → 트레이스 →
MCP 표면 → 버전 맞은 스킬텍스트)을 얹고, 폰 위에서 그 규율로 작동시킨다.

형식(확정): 둘 다, A 먼저. S2는 A(앱 안 에이전트 강화)로 시작하고, 엔벨로프+refs 규율이 초록이면
그 다음에 B(폰을 MCP 표면으로 노출)로 확장한다.

## 아키텍처 맵

### 이미 있는 것 (OpenPhoneUse; 경로 = `app/src/main/java/com/phoneuse/`)

| 규율의 조각 | 있는 곳 | 대응 |
|---|---|---|
| 루프·프로바이더·helper | `agent/AgentLoop`, `AgentPrompt`, `app/ModelProviders`·`ModelBackend`, `agent/Helper` | 재작성 금지 |
| 화면 관측 | `screen/{UiNode,TreeCompressor,ScreenBusy,Occlusion}`, `service/AccessibilityTreeReader`·`IdleWaiter`·`MarkPainter`, `ToolExecutor`(SoM 마크·settle·batch·live re-check·speculation) | 그대로 씀 |
| 도구 골격 | `agent/ToolModule`(+`ToolDeps`·`ToolContext`), `ToolRegistry`, `ToolExecutor.ScreenModule`, 모듈 파일들, `ToolSpecsPinTest` | 5단계로 확장 |
| 안전 | `risk/RiskGuard`, `agent/{RiskJudge,RiskCombine}`, `ConfirmPolicyGate`, taint(`userText`), `SecretBox`, `PointRisk` | 우회 금지 |
| 재조회 씨앗 | `UiNode.path`(자식 인덱스 경로), `ToolExecutor.relocate`(windowId+path+label, 실패 시 양쪽에서 유일한 label) | D1의 기반 |
| 부분 관측 | `ScreenSnapshot.truncated`, `TreeCompressor`의 omitted 개수, `CompressedScreen.captureBlocked` | D1의 complete/truncated 재료 |
| MCP 클라이언트 | `mcp/{McpClient,McpRegistry,McpServer}` — `McpServer`는 *연결된* 서버의 모델 | 폰=클라이언트; 서버 표면 없음 |
| 벤치 | `bench/{run.py,score.py,suites/v2.json(33 태스크),reports}` | S3 증거의 척도 |

### 가져올 것 (규율, 코드 아님) — 출처 agent-desktop (Apache-2.0, vercel-labs)

- **스냅샷-refs**: 스냅샷마다 id, 요소마다 자격 ref `@<snap>:e<N>`; refmap에 정체 증거(capture proof) 보관.
- **엄격 해결(fail-closed)**: 라이브 트리에서 predicate(role+stable fields)를 재카운트해 정확 1개만 수락.
  0개=STALE_REF, 2개 이상=AMBIGUOUS_TARGET. 값·경계는 정체성이 아니다.
- **엔벨로프**: `{version, ok, command, data|error{code,message,suggestion,recovery,disposition}}`;
  snapshot의 data는 `complete`/`truncated`/`nodes_observed`/`subtree_truncated`.
- **disposition**: delivery ∈ {not_delivered, delivery_uncertain, delivered_unverified, delivered_verified},
  retry ∈ {safe, unsafe, unknown}; 재시도·대체는 `retry=safe`일 때만.
- **표면**: `--root` 드릴, `--since` diff, 세션+트레이스(JSONL, additive 스키마),
  MCP 표면(모든 커맨드 = `desktop_<command>` 도구), 버전 맞은 스킬텍스트(+`skills get`).
- **내성**: auto-wait, actionability, occlusion, secure-field 마스킹.

### 델타와 형식

| 델타 | 내용 | 순서 | 형식 |
|---|---|---|---|
| D1 | 스냅샷-refs: 자격 ref + 스탈/모호 거부 | S2 | A |
| D2 | JSON 엔벨로프 + disposition(도구 결과·오류) | S2 | A |
| D6 | 내성 카탈로그(occlusion·more-below·captureBlocked는 이미 있음; auto-wait·actionability 남음) | 나중 | A |
| D5 | `--since` diff, `--root` 드릴, 세션/트레이스 | 나중 | A→B |
| D3 | MCP 표면: 폰을 MCP 서버로(바깥 에이전트 구동) | 나중 | B |
| D4 | 버전 맞은 스킬텍스트 동봉 + `skills get` | 나중 | B |

형식: A=폰-두뇌(내부 에이전트 강화), B=폰-타겟(바깥 에이전트 구동). 제안: A 먼저, 그 다음 B(질문 1).
제외: agent-desktop Rust 코트의 JNI/FFI 포팅 — 어댑터가 OS별(AX/UIA/AT-SPI)이고 폰 쪽은
AccessibilityService(Java)라, 코드 재사용이 아니라 규율 재현이 맞다(질문 5).

## S2 슬라이스 (제안): D1+D2

- `ScreenModule`의 `get_screen`(또는 신규 spec)이 스냅샷을 엔벨로프로 감싼다: snapshot id + `@<snap>:e<N>` ref,
  `data.complete`/`truncated`/`nodes_observed`, 오류 `{code, message, suggestion, recovery, disposition}`.
- 액션이 자격 ref를 받으면 strict resolution: 캡처-프루프 = (windowId, class, label); 스냅샷 안에서
  유일한지 보고, 라이브에서 재카운트 → 1개=액션, 0개=STALE_REF, 2개+=AMBIGUOUS_TARGET(둘 다
  `not_delivered`,`safe`, 화면 만지기 전에 거부). 값·경계는 매칭에 쓰지 않음.
- 단위 테스트: `FakeDeviceController`의 페이크 화면 2장 — 성공/스탈/모호 3경로; `ToolSpecsPinTest` 갱신.
- 규칙: ToolModule 5단계, `tr(en,ko)` 이중 언어, RiskGuard/ConfirmPolicyGate/taint/SecretBox 우회 금지,
  AgentLoop/ModelBackend 재작성 금지, 엔벨로프·스냅샷 스키마는 additive만, 동작 변경마다 테스트.

## 내성 카탈로그 (D6) — 도구×동작의 전달 의미

서빙 스펙(`McpSurface.TOOLS`)의 disposition 기본과 표가 같아야 한다: `ResilienceCatalogPinTest`가
DESIGN.md와 스킬텍스트(`skills/phone-use/SKILL.md`)의 표를 `Refs`의 기본 — 액션(`actionData`)·거부
(`error`)·스냅샷(`screenData`) — 과 대조한다. 어휘는 agent-desktop(Apache-2.0): delivery = 전달됐는가,
retry = 다시 해도 되는가. 스킬텍스트에는 같은 표가 실려 있다(핀 테스트가 두 파일을 서로 대조한다).

| 도구 | 동작 | delivery | retry |
|---|---|---|---|
| get_screen | 스냅샷(읽기) | none | safe |
| tap | 배달 | delivered_unverified | unsafe |
| type_text | 배달 | delivered_unverified | unsafe |
| batch | 배달 | delivered_unverified | unsafe |
| wait | 배달 | delivered_unverified | unsafe |
| tap, type_text | 레프 거부 | not_delivered | safe |
| 카드(전송·삭제·민감필드) | 거부 | not_delivered | safe |
| 인터럽트(조작 중 사용자 개입) | 배달 불확정 | delivery_uncertain | unknown |
| 재읽기 검증 | 확인된 배달 | delivered_verified | safe |

- `none` — 읽기는 배달하지 않는다(`screenData`에 disposition 없음): 언제든 다시 읽으면 된다.
- `delivered_unverified` — 손은 댔고(`actionData`) 효과는 미증명: 두 번 누르면 두 번 보내진다.
  재시도 전 라이브 화면을 읽어라.
- `not_delivered` — 거부(`error`): 레프 스탈/모호/문자열, 카드 거부 — 화면 만지기 전에 그쳤다.
- `delivery_uncertain` — 조작 중 인터럽트(배열 중간): 몇 단계가 갔을지 모른다, 재시도도 불확정.
- `delivered_verified` — 재읽기로 확인된 배달: 액션 뒤 새 화면에서 효과가 보이면 확인된 배달(스킬의
  검증 단계). 코드의 기본은 unverified — verified는 증언이 아니라 관찰.

## 버전 보존

- 브랜치에서 작업, 커밋+태그: v0.1-design → v0.2-builds → v0.3-\<슬라이스명\> → v0.4-works.
  force-push/rebase/reset/amend 금지. 초록(빌드+테스트)마다 `git push -u origin <브랜치>`. 태그마다 CHANGELOG 한 줄.
- push: origin=업스트림 joungminsung/OpenPhoneUse(쓰기 거부 403), fork=jayme-maker/OpenPhoneUse(공개 복사본).
  브랜치+태그는 fork로 push하고, 권한 생기면 origin에도 같은 브랜치+태그를 push한다.
- versionCode/versionName: 지금 10/0.0.10. 결정: S1~S2는 유지, v0.4-works에서 versionName 0.1.0·versionCode 11
  로 올림(태그와 설치본의 어긋남 방지; versionCode는 내려가지 않는다).
- 라이선스: agent-desktop=Apache-2.0, OpenPhoneUse=MIT. 스키마·스킬텍스트·코드 차용은 파일 헤더와 이 문서에 표기.

## 증거 형식 (단계마다 보고에 그대로)

`명령` · exit code · 핵심 출력 1~2줄 · 산출물 경로(APK, 스크린샷, DESIGN.md, `git tag` 출력).
측정하지 않은 것은 "측정 안 함"이라고 쓴다.

## 결정 (코디네이터 답)

1. 형식: 둘 다, A 먼저(S2=앱 안 에이전트 강화), 초록이면 B(폰= MCP 표면).
2. S2 슬라이스: D1+D2 확정, 태그 v0.3-\<슬라이스명\>(=v0.3-snapshot-refs).
3. S3 기기 증거: 에뮬레이터 먼저(설치+접근성+작업 1개+전후 adb 체크+스크린샷), 동시에 APK+설치 가이드 산출물;
   실 폰은 오너가 연결하면 재증거. 에뮬레이터가 안 뜨면 이유(시스템 이미지/가속)와 APK+가이드로 증거.
4. push: gh 포크 + remote `fork`로 브랜치+태그; origin은 업스트림 유지, 권한 생기면 origin에도.
5. 제외: Rust 코트 JNI/FFI 포팅. 규율 재현(Kotlin)이 기본길; 캡처-프루프·스냅샷 의미론에서 막히면 그 지점만 물어본다.
6. 엔벨로프는 **모델 사본에만** 앞줄로: `ToolResult.envelope`(새 필드, 기본 null)에 담고 `AgentLoop`(484)·`Helper`(125)가
   모델 입력에서 `envelope + "\n" + 프로즈`로 붙인다. 앱이 로그·카드·벤치에 주는 `output`은 프로즈 그대로 —
   프로즈 못을 박은 테스트 44개가 그대로 서고, "엔벨로프는 additive, 프로즈는 그 아래"가 모델 입력에서 성립한다.
7. ref는 `CompressedScreen.refText`(모델이 읽는 것)에만 붙이고 `text`는 프로즈로 둔다. 해시·지문·settle·`endsWith`
   비교가 ref 때문에 "화면이 바뀌었다"고 오검출하면 콜 수가 늘어난다(측정: AgentLoopTest 2→3, 3→5). 정체성 = 프로즈.
8. 엔벨로프 범위: `get_screen`·`batch`·화면 액션(tap·long_press·type_text·scroll·swipe·pinch·rotate·two_finger_swipe·
   press_key·open_app·open_uri·wait)의 결과와 **ref 거부**만. 일반 `ERROR: …` 프로즈는 감싸지 않는다(14개 테스트 파일이
   못을 박고, "배달됐는가"의 의미도 거부에서 갈린다). 오류 형식은 `{code, message, suggestion, recovery, disposition}`.
9. ref 번호는 줄의 `[n]`과 같은 1-based — `elements`/`fullLabels`의 키도 그렇다(`TreeCompressor`의 `i = idx + 1`).

## S3 기기 증거 (에뮬레이터, 2026-12-13)

- AVD `s3`(pixel_5, 1080x2400@420, `system-images;android-37.0;google_apis;x86_64`) 헤드리스 기동 · WHPX 가속 usable.
  `avdmanager -k`가 시스템 이미지를 못 믿고(`Package path is not valid`) 비어 있는 `list target`을 보였으므로
  `config.ini`를 손으로 씀 — 에뮬레이터가 그것을 읽고 기동했다.
- 설치 → 접근성 바인딩 → `DEBUG_DUMP`이 줄마다 `@s1:eN`을 싣고, `DEBUG_TAP --es text "@s1:e6"`/`"@s1:e9"`로
  화면 대기 시간 30초→2분: `screen_off_timeout` 30000→120000, 피커 스크린샷에 2 minutes 선택.
- 거부도 기기에서: 빈 라벨·없는 스냅샷 = STALE_REF, `@x` = INVALID_ARGS, 셋 다 `not_delivered/safe` 엔벨로프.
- 모델 구동 실행(`DEBUG_RUN`)은 `started=true`까지만 — 서인(키)이 없어 답이 안 온다. 벤치 재실행은 키가 생길 때.
- 버전: versionCode 11 / versionName 0.1.0 (v0.4-works).

## B1 — MCP 표면 (D3, 2026-12-13)

- 서빙은 소비 옆에: `mcp/McpSurface`(JSON-RPC 2.0, 프로토콜 2025-06-18 — `McpClient`가 말하는 것과 동일)와
  `mcp/McpHttp`(127.0.0.1 서버 소켓, 요청당 커넥션, 루프백만). 재사용만: 스펙=`ToolExecutor.specs`의 필터,
  실행=`executor.execute`(엔벨로프 첫 줄+프로즈), 절단=`McpClient.truncate`, isError=엔벨로프 ok=false.
- 표면 도구 다섯: get_screen·tap·type_text·batch·wait(스냅샷/클릭/타입/배치/대기). 모델 목록(`ToolSpecsPinTest`)은
  그대로 — 서빙은 필터일 뿐이라 스펙이 깨질 길 없음. 게이트 우회 없음: 서빙 실행자는 `trustUserAuthorized=false`
  + 오버레이 카드 게이트(전송·삭제·민감필드는 카드를 탐).
- 이미지 콘텐츠: 서빙 실행자는 설정 '모델에 보내는 화면 내용'을 따른다(글자만=스냅 없음, 그 외=마크 슛).
  콘텐츠 = 텍스트 블록(엔벨로프+프로즈, 20,000자 절단 그대로) + 이미지 블록(`type:"image"`·jpeg base64 —
  실행자·모델 사본이 달아 주는 것과 같은 슛). 절단은 별개 규칙(`MAX_IMAGE_CHARS` 1,000,000자): 넘는
  이미지는 잘리지 않고 통째로 제외. 서빙 호출마다 logcat `PhoneUse`에 `MCP_MEASURE`(텍스트 크기·줄 수,
  이미지 상태) 측정 로그.
- 켜짐/꺼짐: `DEBUG_MCP`/`DEBUG_MCP_STOP` 브로드캐스트(DUMP 권한=adb만, `--ei port` 기본 9000)와 설정>폰 조작의
  '폰 표면' 스위치 — 같은 플래그(`SettingsStore.mcpSurface`, 저장)를 토글하고 서빙이 따라 한다(`SurfaceSwitch`:
  켜면 기본 포트, 끄면 정지, 반복 무효). 브로드캐스트도 켜짐/꺼짐 뒤 플래그를 쓴다(거부면 꺼짐 — 스위치가 진실을
  읽음). 실행·카드 중 거부, 정지 때 오버레이 콜백 복원. 게이트 불변.
- 단위 테스트 5개(`McpSurfaceTest`, 한 개씩): 표면 켜짐(진짜 클라이언트+소켓이 도구 봄) · 도구 스펙(서빙=앱
  스펙, tap의 ref 유지) · 레프 거부(스탈 → STALE_REF/not_delivered/safe, 화면 무접촉·심판한 화면은 싣음) ·
  이미지 블록(슛이 텍스트 뒤에, 텍스트 불변·`AQID`) · 별개 상한( 넘는 슛 통째 제외+omitted·측정 줄 핀).
- 다음(B2 후보): 스킬텍스트, `--since` diff·`--root` 드릴, 내성 카탈로그, 설정 토글, 이미지 콘텐츠.