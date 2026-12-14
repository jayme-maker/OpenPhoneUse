# 클릭(Click / Miller) 안드로이드 에이전트 — 디컴파일 해체 보고서 (B23)

- 대상: `com.trymiller.mobile` v0.1.0 (versionCode 0x15, minSdk 30, targetSdk 36)
- 소스: jadx 디컴파일 산출물 `.../click-teardown/jadx-out/sources/com/trymiller/device/` 24개 자바 파일
  (accessibility 18 + capture 6). 원본은 Kotlin, R8 난독화. `loaded from: classes2.dex`, 모듈명 `device-control_release`.
- **중요한 범위 한계**: 이 슬라이스에는 스펙이 지목한
  `devicechat/`·`runtime/`·`voice/` 패키지와 `V2NativeActionExecutor`·`V2ActionRequest`·`DeviceChannelConnection`
  클래스가 **없다**. `com.trymiller` 전체에서 `dispatchGesture`·`ACTION_SET_TEXT`·`performAction` 검색 결과 0건.
  즉 클릭 해체 시점의 디컴파일은 accessibility 관찰 + capture 업로드 모듈만 포함하고,
  액션 실행기(제스처 디스패치)와 클라우드 채널 본체는 이 덱스에 들어있지 않다(별도 모듈/덱스 추정).
  아래는 실제로 존재하는 코드만 기술한다. 없는 것은 없는 대로 명시한다.

## 1. accessibility — 관찰 파이프라인

### 1.1 AgentAccessibilityService.java — 얇은 셸 (172행)
역할: 이벤트 수신 → 걸러내기(o) → 리비전 클럭(n)에 기록. 트리 읽기/캡처는 하지 않는다.

- 구독 이벤트 집합 `Set{32, 4194304, 2048, 4096, 16, 4}` =
  32 WINDOW_STATE_CHANGED, 4194304 WINDOWS_CHANGED, 2048 WINDOW_CONTENT_CHANGED,
  4096 VIEW_SCROLLED, 16 TEXT_CHANGED, 4는 n.m()의 내부 명칭으로 `selection_changed`.
  추가로 `8`(VIEW_FOCUSED)과 `8192`(NOTIFICATIONS_STATE_CHANGED)를
  "페이로드 전용"으로 받는다 (아래 1.2).
- `onServiceConnected`: SDK>=33이면 serviceInfo.flags에 `32768`(0x8000) 비트를 세팅하고
  `revisionClock`(n), `observationStore`(전역 싱글턴 S), `revisionWindows`(l)를 등록한다.
- `onCreateInputMethod()`: 자체 InputMethod(`M9.s` 래퍼)를 반환한다. **자체 IME를 서비스 안에 동봉** —
  텍스트 입력 경로가 ACTION_SET_TEXT가 아니라 IME 경유일 가능성이 크다(구현체는 이 패키지 밖이라 미확인).
- `onInterrupt`/`onDestroy`: 등록 해제만.

### 1.2 n.java — RevisionClock (리비전 시계)
역할: "화면이 바뀐 횟수"를 세는 단조 카운터 + 이벤트 페이로드 시퀀스.

- `AtomicLong revision` — 기록 대상 이벤트마다 +1. 현재 패키지/클래스 캐시
  (`currentPackage`, `(package,class)` 페어), `lastEventMillis`, `lastLayoutMillis`.
- 레이아웃 이벤트 판정 `b.a(type, contentChangeTypes)`: type 4/16은 레이아웃 아님;
  type 2048(content_changed)은 contentChangeTypes가 `(-71)` 마스크와 & 시 0일 때만 제외
  (텍스트 계열 변경 비트만 있으면 레이아웃으로 안 침).
- 얇은 소스 판정 `b.b(w,h,density)`: `min(w,h) <= 8*density` — IME 등 얇은 창 소스 이벤트 무시
  (이벤트 소스 노드 bounds 사용).
- `m(type, isLayout)`: revision++, 타입별 최신 리비전 맵에 기록
  (selection_changed/text_changed/window_state_changed/content_changed/windows_changed/scrolled 6종 문자열).
- `l(event, foreground)`: window_state_changed(32)면 패키지/클래스 캐시 갱신 후 위 `m` 호출.
- `n(event)`/`o(payloadMap)`: **리비전은 올리지 않고** 페이로드 시퀀스(`payloadSeq`)만 +1 하고 맵을 저장.
  FOCUS/NOTIFICATIONS 이벤트가 폴링 시 "무언가 실렸다"는 신호로만 쓰이는 이중 카운터 구조.
- `g(sinceRevision)`: 지정 리비전 이후 발생한 이벤트 타입 목록(CaptureEvents).
- `c(seq, pkg)`: 페이로드 맵에서 패키지 조건 필터 조회.

### 1.3 l.java + o.java — 자기 오버레이 분류와 이벤트 필터
- `l` (RevisionWindows): 각 윈도우의 (id,type,title,active,focused)를 기록.
  타이틀이 `"Miller controls"`인 윈도우 id를 LinkedHashSet(최근 순, **상한 128**)에 유지 →
  해당 id 이벤트는 `OWN_OVERLAY`. type==1이면 `APPLICATION`(active||focused면 foreground),
  아니면 `OTHER`, 윈도우 목록에 없으면 `UNKNOWN`.
- `o` (EventFilter): 6-way 판정 enum `RECORD | IGNORE_OVERLAY_TRANSITION | IGNORE_BACKGROUND_PACKAGE |
  IGNORE_OWN_OVERLAY | IGNORE_UNCONFIRMED_OWN_WINDOW | IGNORE_THIN_SOURCE`.
  - OWN_OVERLAY → 무조건 무시.
  - window_state/windows_changed: 자기 패키지인데 윈도우가 APPLICATION으로 확인 안 되면 무시
    (자기 오버레이 창을 앱 창으로 오인 방지). 패키지 null + UNKNOWN + (디버그 플래그)면 오버레이 전이로 무시.
  - 일반 이벤트: 자기 패키지인데 APPLICATION 아님 → 무시(미확인 자기 창).
    패키지가 현재 캐시 패키지와 다르면 백그라운드 패키지로 무시.
    content_changed + thin source면 무시.

우리 구조와의 핵심 차이: 우리는 자기 패키지 필터 + `ownWindowsChanged()`(IME 등 자기 창 변경 감지)만 있고,
"타이틀 추적 LRU 128 + 윈도우 종류 판정 + 미확인 자기 창 무시" 같은 정식 분류기는 없다.

### 1.4 f.java — 최소 스냅샷 리더 (639행)
역할: `Snapshot(packageName, windows, state, labels)` 1회 읽기. (우리의 AccessibilityTreeReader 대응)

- `getWindows()`에서 타이틀 "Miller controls" 창 제외.
- type==1(APPLICATION) 창 중 active||focused를 active 내림차순 → layer 내림차순으로 정렬해 1위 선택.
- 루트 노드: API>=33이면 `getRoot(0)` (디스플레이 0), 아니면 `getRoot()`.
- 패키지명 200자 절단, 앱 라벨 200자 절단.
- **MinimalFocus(e)**: 포커스 노드(FOCUS_INPUT=1 우선, 없으면 FOCUS_ACCESSIBILITY=2)를 별도로 수집.
  - 포커스 노드 패키지 != 루트 패키지면 **버린다**(교차 패키지 포커스 오염 방지).
  - 텍스트는 password면 null, 아니면 2000자 절단 + `textClipped` 플래그. resourceId 400자 절단.
- 윈도우 목록 `V(id, kind, layer, active, focused, title, bounds)` — kind는
  `input_method`(2)/`application`(1)/`other`.
- 라벨 목록은 외부 헬퍼(K.b)가 (root, maxNodes, maxDepth) 인자로 생성 (구현체는 공통 라이브러리 쪽).

### 1.5 e.java — MinimalFocus 데이터
`MinimalFocus(source=input|accessibility, packageName, className, resourceId, text, textClipped, editable, password)`.
비밀번호 텍스트를 아예 넣지 않는 개인정보 설계가 데이터 타입 수준에서 강제된다.

### 1.6 대기 로직 4종 — a / b / c / d / k
전부 "조건부 폴링 루프 + 상태 문자열 결과" 패턴. 결과는 전부 `Result(status, waitedMillis)`.

| 클래스 | 이름(추정) | 조건 | 상한 | 상태값 |
|---|---|---|---|---|
| a.java | QuietWait | 마지막 이벤트 후 100ms 경과 && !windowMoving | budget을 0..1000ms로 clamp, 폴링 ≤50ms | quiet / capped / cancelled |
| b.java | PreCaptureQuietWait | 마지막 이벤트 후 500ms 경과. 이미 안정됐으면 즉시 반환 | 0..1000ms clamp | settled_before_capture / quiet / capped / cancelled |
| c.java | LaunchWait | 런치 후 화면 클래스 교체 대기. 스플래시 판정 시 상한 연장 | splash_capped 분리 | settled / no_response / capped / splash_capped / cancelled |
| d.java | LoadingWait | 트리에 `android.widget.ProgressBar`가 사라질 때까지 100ms 간격 폴링 | 호출자 데드라인 | cleared / none / capped / cancelled |
| k.java | ActionWait (핵심) | 액션 리비전 이후 이벤트 도착 + 레이아웃 이벤트 후 250ms 경과 + 액션 후 최소 100ms + !windowMoving | 기본 2500ms, 스플래시 시 3000/6000ms(런치 액션) | settled / no_response(1200ms 무응답) / capped / splash_capped / cancelled |

스플래시 판정 (c·k 공통): 루트 클래스명이 `android.widget.FrameLayout` 이거나
단순 클래스명이 정규식 `splash|gateway|launcher|router|intro`(대소문자 무시)에 매치.
k에서는 런치 액션일 때만 FrameLayout 포함 판정, 비런치는 `startsWith("splash")`만.
런치 액션이면 스플래시 상한 6000ms, 일반 액션 3000ms.

### 1.7 i.java / j.java — 액션·런치 기록
- `i.a = Action(id, revisionBefore, startedAtEpochMillis, completedAtEpochMillis, launch)`
- `j.a = Launch(id, revisionBefore, completedAtEpochMillis, isCurrent)`
액션 수행 주체가 이 슬라이스에 없으므로, 이 기록들은 **관찰 코디네이터(m)가 대기 판정 입력으로 받는 토큰**이다.

### 1.8 h.java — 정확히 한 번 배달 게이트
`AtomicReference` CAS로 성공/실패 콜백을 한 번만 배달. 취소됐으면 `observation_cancelled`,
데드라인 초과면 `observation_deadline_expired`로 실패 전환. 트리 캡처와 스크린샷의 레이스를 막는 장치.

### 1.9 g.java — ObservationResult
`Success(observation)` / `Failure(reason)` 시일드 타입.

### 1.10 m.java — ObservationCoordinator (1238행, 핵심)
역할: 한 관찰의 전체 조립. 스레드명 `agent-screen-observer`.

1. 시작 리비전 기록 → (액션 토큰이 있으면) **k.ActionWait** (기본 데드라인 6000ms 상수, 남은 예산으로 clamp)
2. 결과가 capped/splash_capped가 아니면 **d.LoadingWait** — 남은 관찰 예산 `2500 - waited`로 상한.
3. (런치 토큰이 있으면) **c.LaunchWait**.
4. 트리 스냅샷(f) + 스크린샷(p)을 콜백 체인으로 수집, `tree_capture_failed` 폴백.
5. `P1(...)`에서 **BaseObservation** 조립:
   `observationId(UUID), snapshot, captureBinding, startedRevision, windowOffDisplay, rotation,
   width, height, packageName, windows, protocolNodes(4000개로 절단), protocolNodeCount,
   protocolNodesTruncated, hierarchyTruncated, rootsEmpty, activeApplicationUnreadable,
   minimal, phoneState, labels`
6. 경고 목록 `Q(code, message)`: `no_active_window`, `hierarchy_truncated`, `screenshot_failed` 등.
7. capture.f에 바인딩·메타데이터를 넘겨 직렬화/큐잉 위임.

관찰 예산이 **2500ms 단일 데드라인으로 공유**된다(액션 대기 → 로딩 대기 순차 차감). 우리 IdleWaiter는
샘플 해시 안정성 기반이라 구조가 다르다(비교 문서 참조).

### 1.11 p.java — 스크린샷 캡처 (684행)
역할: `takeScreenshot(0)` + 창 단위 프로브. 스레드 `agent-screenshot-image`/`agent-screenshot-callback`.

- 단일 스레드 executor에서 이미지 처리, 메인 핸들러에서 25ms 간격 상태 폴링.
- 콜백 타임아웃: `min(3000, 남은 데드라인)`ms, 플랫폼 콜백 타임아웃 시 `timeout` 배달.
- HardwareBuffer → Bitmap.wrapHardwareBuffer → ARGB_8888 복사 → (필요시) 스케일다운 → JPEG.
- **JPEG 적응 품질 래더 `[78, 65, 52, 40]`**: 299,000바이트 이하가 될 때까지 품질을 낮추고,
  전부 초과하면 "Screenshot exceeds the protocol image limit"로 실패.
- 프로브: `takeScreenshotOfWindow(windowId, ...)`를 1000ms 타임아웃으로 별도 발사해 창 캡처 가능 여부 확인.
  실패 코드 매핑: `secure_window`, `window_failed_<code>`, `window_captured`.
- 전체 실패 코드 표: `-1 rate_limited`? (코드 → 문자열 매핑 표 존재),
  `no_accessibility_access`, `rate_limited`, `invalid_display`, `secure_window`, `unknown_error_<code>`,
  `cancelled`, `deadline_expired`, `platform_failure`, `image_executor_closed`,
  `buffer_acquire_error`, `color_space_acquire_error`, `internal_error`.
- 결과 타입(q.java): `Captured(jpeg, width, height, requestedAtEpochMillis, completedAtEpochMillis)` /
  `Failed(code, reason)`.

## 2. capture — 트리 직렬화·파일 캐시·업로드

### 2.1 capture/f.java — 트리 캡처 직렬화 + 큐 (600행, 싱글턴)
- 스레드 `miller-tree-capture`. JSON 스키마:
  ```json
  { "schemaVersion": "full_tree_v1", "taskId", "observationId", "capturedAt",
    "device": {model, ...},
    "hierarchy": {roots(전체), windows, nodeCount, truncated, maxNodes: 8000, maxDepth: 75,
                  activeApplicationUnreadable, missingReason: foreground_unknown | package_not_visible_or_removed},
    "projection": {roots(프로토콜 노드만), maxProtocolNodes: 4000, rule: "protocolNodesOf_v1",
                   inputMethodExcluded: true},
    "image": {storedBy: "worker", status},
    "cacheLosses": [...] }
  ```
- 핵심 설계: **이중 표현** — 전체 계층(8000노드/깊이 75)은 저장·업로드용으로 보존하고,
  모델에 주는 프로젝션(4000노드, IME 제외)은 별도 규칙으로 투영한다.
- owner 바인딩 JSON: `{origin, memberId, deviceId, credentialFingerprint}`.
  자격증명이 없으면 `collector_package_unavailable`/`collector_version_name_unavailable`로 폴백.
- 큐잉: WorkManager 고정 작업명 `miller-tree-capture-upload`, `APPEND_OR_REPLACE`, 연결(CONNECTED) 제약.
- 큐가 차면 `capture_queue_full`을 Loss로 기록하고 버린다(드롭 정책 명시).
- 이미지 상태 문자열: `sent_in_observation` / `not_requested` 등 관찰에 동봉 여부에 따라 분기.

### 2.2 capture/b.java — 파일 캐시 스토어 (500행)
디렉토리: `cacheDir/phone-task-trees/`. 파일 규약:

- 본문: `<taskId>-<observationId>.json.gz` — **스크린샷 JPEG가 아니라 gzip 압축 JSON 트리**.
  `.tmp`에 써서 rename하는 원자적 커밋. 크기 상한 초과 시 `tree_size_limit` Loss 후 삭제.
- 메타: `<taskId>-<observationId>.meta.json` = `{taskId, observationId, size, sha256(파일 해시), owner, ...}`.
- 완료 마커 `<taskId>.ready`.
- 손실 로그 `losses.jsonl` (capture/a.java의 `Loss(taskId, observationId, reason)`를 append).
- 시작 시 고아 파일 정리(sweep):짝 없는 meta/gz, `.tmp`, 완료 마커 불일치 파일을 삭제하고
  `interrupted_cache_write` Loss를 기록한다.
- 업로드 완료 항목 삭제 시 task의 나머지 파일 + ready 마커까지 동반 삭제.

### 2.3 capture/c.java — 드레인 정책 (오너 검증)
- 항목마다 자격증명을 다시 읽어 meta의 owner와 대조:
  `origin && memberId && deviceId && credentialFingerprint == SHA-256(token) hex` 전부 일치할 때만 업로드.
- 불일치(자격증명 교체/기기 변경) 항목은 **업로드하지 않고 삭제** — 남의 소유 캡처가 섞이지 않게.
- 업로드 콜백 false면 "남음"으로 표시해 워커가 재시도. `capture_refused` 예외는 항목 삭제(재시도 안 함).

### 2.4 capture/d.java — 업로드 클라이언트 (presigned PUT)
1. `POST devices/captures/upload` (Bearer 토큰, JSON `{taskId, observationId, size, sha256}`)
   → 응답 `result.data = {method, url, headers}`. `method != PUT`이면 `capture_refused`.
2. `PUT url`에 본문 `application/gzip`, 서버가 준 헤더 그대로 적용.
3. `POST devices/captures/complete`.
응답의 `result.success == false`는 전부 `capture_refused`; 업로드 중 자격증명 재검증 실패는
`capture_credentials_changed`.

### 2.5 capture/DeviceCaptureUploadWorker.java — WorkManager 워커 (74행)
- `c.b(...)` 드레인 결과로 분기: 남은 항목 있음 → 재시도 횟수 `<3`이면 `retry`, 이상이면 `failure`;
  전부 처리 → `success`.
- 디버깅 플래그(`ApplicationInfo.FLAG_DEBUGGABLE`)를 업로드 결과 판정에 전달한다.

## 3. 이 슬라이스에 없는 것 (미확인 명시)

| 스펙이 지목한 것 | 상태 |
|---|---|
| `devicechat/DeviceChannelConnection.java` | 없음. 클라우드 채널은 이 슬라이스에서 HTTP 캡처 업로드(`devices/captures/*`)만 확인됨. 웹소켓/실시간 채널 흔적 없음 |
| `runtime/`·`voice/` | 없음. R 리소스에 voice 관련 이름(`miller_voice_assistant_enabled`, `voice_chat_*` 등)은 있으나 코드 없음 |
| `V2NativeActionExecutor` / `V2ActionRequest` / `InputField` | 없음. `dispatchGesture`·`performAction`·`ACTION_SET_TEXT` 전무. 액션 기록 타입(i/j)은 있지만 실행 주체는 별도 덱스 |
| 자체 IME 구현 | `onCreateInputMethod`가 `M9.s`를 반환하는 것만 확인. 구현 본체는 공통 라이브러리 난독화 영역 |

추정: classes.dex(앱 셸/RN)는 디컴파일됐으나, classes2.dex의 device-control 모듈 안에서
관찰·캡처만 이 패키지로 분리됐고 실행기는 다른 모듈(아마 네이티브 브리지 경유)에 있다.
후속 해체 시 전체 APK 재디컴파일(전 덱스)에서 `GestureDescription` 참조를 추적해야 한다.
