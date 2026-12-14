# 클릭 해체 대응표 — 그들(Miller) vs 우리(OpenPhoneUse)

기준: B23 디컴파일 슬라이스 (`com.trymiller.device.accessibility`+`capture`, 24파일).
우리 쪽은 `app/src/main/java/com/phoneuse/` 현행 코드. 없는 클래스(V2 실행기·devicechat·runtime·voice)는
양쪽 모두 해당 없음으로 표기한다 (그들 쪽 슬라이스에 없음, 우리도 없음).

## 1. 대응표

| 그들의 클래스 | 역할 | 우리 대응 파일 | 차이·평가 |
|---|---|---|---|
| AgentAccessibilityService | 얇은 셸: 이벤트→필터→리비전 기록, 자체 IME 반환 | `service/PhoneUseAccessibilityService.kt` | 우리는 서비스 안에 오버레이 훅·미니뷰·브로드캐스트 수신까지 들어있어 비대. 그들은 셸만 있고 로직은 전부 분리 모듈. 자체 IME는 우리에게 없음 (ACTION_SET_TEXT + IME_ENTER 폴백 사용) |
| n.java RevisionClock | 단조 리비전 카운터 + 페이로드 이중 시퀀스 + 타입별 최신 리비전 | `service/IdleWaiter.kt` (이벤트 기록 부분) | 우리는 이벤트를 streak(연속 발화 구간)로 관리하고 해시 샘플로 안정 판정. 그들은 리비전 수치 하나로 "액션 이후 화면이 움직였는가"를 판정 — 샘플링 없이 싸고 결정적. 대신 이벤트 없는 애니메이션은 못 잡음(그래서 windowMoving 병행) |
| l.java + o.java 윈도우 분류·이벤트 필터 | 자기 오버레이 창 추적(LRU 128), 6-way 무시 판정, 얇은 창 무시 | `IdleWaiter.ownWindowsChanged()` + `AccessibilityTreeReader.OWN_PACKAGE` 필터 | 우리는 자기 창 "변경"만 감지. 그들은 창 종류를 정식 분류해 자기 오버레이발 이벤트를 리비전에서 원천 차단. 자기 오버레이가 스트립으로 상시 뜨는 우리 구조에 오히려 더 필요할 수 있음 |
| f.java SnapshotReader | 활성 앱 창 1개 선택 + MinimalFocus + 라벨 | `service/AccessibilityTreeReader.kt` | 선택 규칙 유사(활성/포커스 우선). 우리는 전 창 순회해 노드 통합 + `MAX_NODES=3000` 단일 상한. 그들은 8000 전체 보존 + 4000 프로젝션 이중 표현 |
| e.java MinimalFocus | 포커스 노드 최소 사본(비밀번호 마스킹, 2000자 절단, 교차 패키지 거부) | 없음 (노드 목록에 포커스 텍스트 포함) | 그들은 클라우드 전송 전제라 개인정보 절단이 타입 수준에서 강제됨. 우리는 로컬 전용이라 불요하나, MCP로 밖으로 나갈 때 같은 절단 규칙은 이식 가치 있음 |
| a.java QuietWait | 마지막 이벤트 100ms 경과 대기 (≤1000ms) | `IdleWaiter.settle()`의 QUIET/CAP | 거의 동형. 우리는 해시 안정(STABLE)·애니메이션 스트릭까지 있어 더 정교한 대신 무겁다 |
| b.java PreCaptureQuietWait | 캡처 전 500ms 정적 대기, 이미 안정이면 즉시 | `IdleWaiter` 샘플링 간격 | 동형. "이미 안정" 숏컷만 그쪽이 명시적 |
| c.java LaunchWait | 런치 후 스플래시 경과 대기, 스플래시 시 상한 연장 | 없음 (일반 settle로 처리) | 스플래시 화면을 "아직 준비 안 됨"으로 보고 더 오래 기다리는 정책. 우리는 런치 직후 settle이 스플래시를 그대로 관찰로 반환할 수 있음 |
| d.java LoadingWait | ProgressBar 소멸 대기 100ms 폴링 | `ScreenSample.busy` 휴리스틱 (IdleWaiter) | 동형 취지, 판정 방식만 다름(클래스명 직접 vs 샘플 busy 플래그) |
| k.java ActionWait | 액션 리비전 이후 반응 + 250ms 레이아웃 정적 + 100ms 최소 + 무응답 1200ms 판정 | `IdleWaiter.settle(waitForChange)` | **가장 이식 가치 큰 부분.** 우리는 해시 변화를 반응 증거로 쓰는데, 그들은 리비전 전진 자체가 증거라 노드 해시 계산 비용이 없음. `no_response`를 별도 상태로 노출하는 것도 우리에 없음 (우리는 CAP로 뭉개짐) |
| i.java / j.java Action·Launch 기록 | (id, revisionBefore, 시각, 런치 여부) 토큰 | `agent/SnapshotRefs.kt`의 SnapshotRef | 정반대 철학: 그들은 리비전 토큰으로 "어느 시점 이후 반응인가"만 묶고, 우리는 스냅샷 내용 증명(window/class/label 또는 bounds)으로 ref를 재해석. 우리 쪽이 stale ref 방어는 강하다. 다만 revisionBefore 토큰은 ActionWait 입력으로 그들만 씀 |
| h.java SingleDelivery | CAS 정확히 한 번 배달 + 취소/데드라인 사유 | `ToolExecutor` 콜백 규약 (암묵) | 명시적 타입 게이트가 없음. 스크린샷·트리 레이스가 있는 우리 구조에서도 이식 여지 |
| m.java ObservationCoordinator | 대기 체인(2500ms 공유 예산) + BaseObservation 조립 + 경고 목록 | `agent/ToolExecutor.kt` + `agent/ScreenToolSpecs.kt` 관찰 경로 | 조립 필드 비교: 그들은 `startedRevision, windowOffDisplay, rotation, protocolNodesTruncated, rootsEmpty, activeApplicationUnreadable, minimal, phoneState, labels`를 구조화해 노출. 우리는 `complete/truncated/omitted` 위주. 경고 코드 체계(`no_active_window` 등 명시 목록)도 그쪽이 체계적 |
| p.java ScreenshotCapture | takeScreenshot + 창 프로브, 적응 JPEG 래더(≤299KB), 오류 코드표 | `service/AccessibilityDeviceController.kt` takeScreenshotOnce | 우리는 타임아웃+1회 재시도, 고정 품질. 그들은 품질 4단 래더 + 스케일다운 + 창 프로브 + `rate_limited/secure_window` 등 오류 분류표. 프로브 촬영(1000ms)은 비용이 커서 이식은 신중히 |
| q.java ScreenshotResult | Captured/Failed(code, reason) | `ShotResult` sealed (Allowed/Error) | 동형. 코드→문자열 매핑표만 그쪽이 풍부 |
| capture/f.java TreeCapture 직렬화 | full_tree_v1 JSON, 이중 표현(8000/4000), owner 바인딩 | 없음 (전송 자체가 없음) | 로컬 MCP 구조라 불요. 단 "전체 보존 vs 모델 투영 분리" 원칙은 우리 스냅샷 3000 단일 상한에 대한 대안으로 검토 가치 |
| capture/b.java FileCache | gz+meta+ready+losses.jsonl, 원자 rename, 고아 sweep | 없음 | 오프라인 큐 자체가 없음. 다만 `.tmp→rename` + 시작 sweep 패턴은 향후 파일 도구 캐시에 재사용 가능 |
| capture/c.java Drain 정책 | SHA-256(token) 핑거프린트로 owner 검증, 불일치 항목 삭제 | 없음 | 자격증명 교체 시 남의 캡처가 섞이지 않게 하는 방어. 우리 MCP 인증(`auth/`)에 핑거프린트 개념 없음 |
| capture/d.java UploadClient | presigned PUT 3단 (upload→PUT→complete) | `mcp/McpHttp.kt` (일반 HTTP) | 프로토콜 자체는 우리 범주 밖. `capture_refused`/`capture_credentials_changed` 오류 명명 규약만 참고 |
| DeviceCaptureUploadWorker | WorkManager 재시도<3 → failure | 없음 | AndroidX WorkManager 자체를 안 씀 |
| (슬라이스에 없음) V2NativeActionExecutor | 제스처/액션 실행 추정 | `AccessibilityDeviceController` dispatchGesture·performAction·ACTION_SET_TEXT·IME_ENTER | **실행기는 우리 코드가 더 구체적이다.** 그들 실행기는 이 디컴파일에 없어 비교 불가 — 후속 해체 과제 |
| (슬라이스에 없음) DeviceChannelConnection | 클라우드 채널 추정 | `mcp/McpSurface.kt` 로컬 MCP 서피스 | 방향이 반대: 그들은 클라우드 업로드 중심, 우리는 로컬 서빙 중심. 채널 프로토콜 비교는 재료 없음 |

## 2. 우리가 흡수할 기법 (조합 가능 목록)

우선순위 순. 전부 우리 기존 구조에 얹는 작은 패치 단위다.

1. **리비전 토큰 대기 (k.ActionWait)** — 액션 직전 리비전 스냅샷을 ToolExecutor에 넘기고,
   "리비전 전진 + 레이아웃 이벤트 250ms 정적 + 최소 100ms"를 settle의 한 조건으로 추가.
   `no_response`(1200ms 무반응)를 CAP와 분리해 모델에 명시하면 헛대기 판별이 쉬워진다.
2. **자기 오버레이 창 정식 분류 (l+o)** — 타이틀/패키지 기준 자기 창 id를 계속 추적해
   자기 이벤트를 리비전·settle 판정에서 원천 제외. 현재 `ownWindowsChanged()`보다 정밀.
3. **스플래시/런치 연장 데드라인 (c/k)** — 화면 클래스가 FrameLayout이거나
   splash|gateway|launcher|router|intro에 걸리면 settle 상한을 3000→6000ms로 연장하고
   상태를 `splash_capped`로 구분 노출.
4. **관찰 예산 공유 (m)** — 액션 대기·로딩 대기·런치 대기를 하나의 observation deadline에서 차감.
   지금은 대기 단계마다 상한이 따로 놀 수 있는 구조라, 총예산 개념 도입이 맞다.
5. **ProgressBar 소멸 대기 명시 상태 (d)** — busy 휴리스틱을 클래스명 판정 + `cleared/none` 상태 노출로 보강.
6. **MinimalFocus 절단 규칙 (e)** — 포커스 텍스트 2000자 절단+`textClipped` 플래그,
   password 텍스트 미노출, 교차 패키지 포커스 거부. MCP로 나가는 관찰에 그대로 적용 가능.
7. **JPEG 적응 래더 (p)** — 품질 [78,65,52,40]으로 299KB 이하까지 낮추는 방식.
   고정 품질 대비 전송 크기 상한 보장이 분명하다. (창 프로브 촬영은 비용 대비 이득 불명 — 보류)
8. **정확히 한 번 배달 게이트 (h)** — 관찰 콜백을 CAS 게이트로 감싸 취소/데드라인 사유를 명시 타입으로.
9. **관찰 경고 코드 체계 (m의 Q)** — `no_active_window`, `hierarchy_truncated`,
   `screenshot_failed` 같은 코드+메시지 쌍 목록을 우리 관찰 응답에도 구조화해 노출.
10. **자체 IME 검토 (AgentAccessibilityService.onCreateInputMethod)** — ACTION_SET_TEXT가
    거부되는 앱들에서 IME 경유 입력이 우회로가 될 수 있다. 구현체는 이 슬라이스에 없어
    후속 해체에서 확인 후 결정.

## 3. 흡수하지 않을 것

- 클라우드 presigned 업로드 + WorkManager 오프라인 큐 (capture/*): 우리는 로컬 MCP가 전제라
  트리 전체를 서버에 올리는 구조 자체가 맞지 않는다. 단 핑거프린트 검증(c)과 원자 rename+고아 sweep(b)은
  로컬 파일 캐시를 도입할 때만 재검토.
- 창 프로브용 추가 스크린샷 (p.S0): 매 관찰마다 1000ms 타임아웃 프로브는 지연 비용이 크다.
- 8000/4000 이중 표현: 우리 3000 단일 상한(모델 토큰 절약)이 의도된 설계이므로,
  전체 보존이 필요해지는 시점(라우트 학습 증거 등)에만 재검토.

## 4. 미확인 (후속 해체 과제)

- V2NativeActionExecutor·V2ActionRequest: 전 덱스 재디컴파일에서 GestureDescription/performAction 참조 추적 필요.
- DeviceChannelConnection: 이 슬라이스에서 HTTP 업로드만 확인됨. 실시간 채널 존재 여부는 미확인.
- 자체 IME(M9.s) 구현 본체와 텍스트 입력 경로.
- `K.f39491a.b(root, maxNodes, maxDepth)` 라벨 생성 헬퍼의 절단 규칙.
