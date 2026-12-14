# MINIVIEW-STATE — B10 미니 뷰 작업 상태·결정 (2026-12-14)

## 임무
클코폰 단계 2: 반투명 작업 오버레이 미니 뷰 (DESIGN-CLICKPHONE.md §2 그대로).
브랜치 jayme-maker/agent-desktop-android, B9 워커와 동일 워크트랩 병렬 진행.

## B9 격리 (건드리지 않는 파일)
risk/ · agent/ToolExecutor · ConfirmPolicyGate · SettingsStore · SettingsScreen · ScreenToolSpecs
→ 내 몫: overlay/ 패키지 전체(MiniView 신규·OverlayUi·OverlayManager·OverlayUserGate·AgentUiState),
app/AgentEventReducer, app/MiniViewStore(신규), CHANGELOG, 테스트.
커밋은 `git add <내 파일>`만 (절대 -A). 커밋 전 git status 확인. CHANGELOG는 줄 끝 태그가
줄 일부이므로 B9 줄이 섞여도 안전 — 내 줄은 "## [Unreleased]" 아래 맨 위(최신 우선).

## 결정 (팽창 전에 기록)
1. **투명도 65 고정**: `c.surface.copy(alpha = 0.65f)` 단일 상수 MINI_ALPHA (설정 슬라이더 없음).
2. **미니 뷰 = 4번째 창** (OverlayManager.addWindows): WRAP_CONTENT×WRAP_CONTENT,
   TYPE_ACCESSIBILITY_OVERLAY, DOCK_BASE_FLAGS(NOT_TOUCH_MODAL)+NOT_FOCUSABLE+LAYOUT_IN_SCREEN,
   gravity TOP|START, title "PhoneUse mini view"(dumpsys 증거). 자기 영역 터치만, 그 외 통과
   (경계 레프 규칙). blocker 아래이든 위든 터치는 미니 창 안만 잡음.
3. **터치 규칙**: passThrough(starts)에 isInMini 검사 추가 — 에이전트가 미니 뷰 아래를 탭하면
   미니 뷰도 접힘(miniHideDepth, dockHideDepth와 동일 패턴) + awaitFramesCommitted에 mini 포함.
   hiddenForCapture도 mini alpha 처리(썸네일이 자기 자신을 안 담게).
4. **3버튼 바**: `ApprovalButtons`(ㅇㅇ·ㅁㅁ·직접입력) — MiniView와 Dock CardBody(확인 카드) 양쪽.
   결과는 기존 onCardResult(id, result) 경로: ㅇㅇ=CONFIRM_YES("실행"), ㅁㅁ=CONFIRM_NO("취소"),
   직접입력=DIRECT_INPUT("직접입력", 신규 상수). **승인 기억 API는 콜백 인터페이스만**:
   B9가 ToolExecutor/ConfirmPolicyGate에서 결과 문자열+state.card로 붙인다(바 UI는 내 산출물).
   DIRECT_INPUT은 OverlayUserGate.confirm이 handToUser(summary)로 이어게 함(스텝만 거부 아님,
   takeover) — 게이트 안이라 B9 파일 무접촉.
5. **단계 텍스트**: StepInfo(step,total,label) — AgentEventReducer가 Acting(stepId)/PlanUpdated
   (진행 중 항목 idx/전체)에서 채움. "3/7 · 카톡 켜기" = miniStepText. 진행바 = progressOf/percentText.
6. **요약 카드(접힘)**: RunSummary(apps,sent,undo) — DeviceTaskDone(만진 앱·보낸 것),
   Remembered/Forgot(되돌리기 목록). phase==IDLE이면 접힌 상태(SummaryBody). 앱 이름은
   PackageManager 라벨(remember, 실패 시 prettyPackage).
7. **자동 표시**: MiniViewStore(신규, DataStore "miniview", own scope, stateIn Eagerly) —
   autoShow(기본 true), placement(x,y,width). 토글 UI = `AutoShowToggle` — **독(footer, 카드 없을 때)**에
   행 하나. SettingsScreen/SettingsStore가 B9 몫이라 설정 화면 행은 B9 커밋 후 여유 생기면 추가
   (아니면 보고). 토글은 실행 중 항상 도달 가능(독이 매 실행 뜸).
8. **드래그**: 헤더 Row의 detectDragGestures → moveMini(dx,dy)(params x/y += , clamp) →
   dragEnd에서 savePlacement. 기본 위치(기억 없을 때) = 첫 레이아웃 후 오른쪽 위
   (OnLayoutChangeListener 1회). 폭 기억 = widthIn(max=저장폭) — 창은 WRAP_CONTENT 유지
   (투명 터치 띠 방지). 펼침 = content fillMaxWidth + params MATCH_PARENT, x=0.
9. **취소/X**: 헤더 ✕ = 즉시 중단+접기(onStop+miniFolded), 하단 [취소]=StopChip(onStop, 중단 후
   요약 카드가 lingering). 접힌 상태의 하단은 X만. 사이드 버튼 길게는 기존 것.
10. **탭→전체 화면**: 썸네일 행 클릭이 expand 토글. 펼침 = 로그 라인(LogLines 재사용)+카드+토글+썸네일.
11. **썸네일**: shots StateFlow<ByteArray?> — 미니 뷰 composeView의 LaunchedEffect(phase, step,
    expanded)에서 `service.controller.screenshot()`(=기존 screenshot 파이프라인, MAX_EDGE 1280
    JPEG, hiddenForCapture 내장, secure 화면→null). 컴포저블에서 remember로 inSampleSize 다운스케일
    (AttachmentStore.thumbnail 패턴, ImageDownscaler.sampleSize). 주기 = 스텝 바뀔 때만(기존 주기).
12. **테스트**(JVM, compose 런타임 없음 — 순수 함수 위주, 기존 스타일):
    miniStepText·progressOf·percentText·approvalResult·miniWindowHidden·clampMini·hitMini·
    prettyPackage + gate DIRECT_INPUT→handToUser→true + reducer step/summary.
13. **증거**: DEBUG_OVERLAY show/think/confirm(=3버튼 바) + DEBUG_RUN + dumpsys window(창 title/frame)
    + screencap 파일 저장(컨텍스트에 이미지 안 올림). 빌드 백그라운드+tail.
14. **커밋·태그·push**: 커밋마다 태그 — 다음 v0.14-miniview(이후 필요하면 v0.14.1-...).
    포크(fork)+owner 양쪽 push(브랜치+태그). force/rebase/reset/amend 금지. B9 커밋 위 이어서.
    메시지 끝 Co-Authored-By: Claude Code <noreply@anthropic.com>.

## 열림 (나중)
- 설정 화면(Phone control 섹션) 행: SettingsScreen이 깨끗해진 뒤에만.
- 승인 기억(ㅇㅇ→기억) 배선: B9 몫. 바는 결과 문자열로 기다림.
- 미니 뷰 안 터치 지점 표시(§4 "같은 지점 표시"): 스킵 — TouchMarks가 화면 아래에 이미 그림.
- 되돌리기 버튼(요약 카드에서 실행): 목록만(버튼은 후보).

## 단계 표 (보고용)
| 무엇 | 어떻게 | 증거 |
|---|---|---|
| 미니 뷰 창 | OverlayManager 4번째 창 + MiniView.kt | dumpsys·스크린샷 |
| 3버튼 바 | ApprovalButtons(ㅇㅇ·ㅁㅁ·직접입력), 독 확인 카드도 | 테스트·DEBUG_OVERLAY confirm |
| 터치 통과 | isInMini+miniHideDepth+frames | 코드·테스트 |
| 단계·진행바 | StepInfo(reducer) + miniStepText/progressOf | 테스트 |
| 썸네일 | controller.screenshot() 파이프라인 재사용 | 스크린샷 |
| 자동 표시·토글 | MiniViewStore.autoShow + AutoShowToggle(독) | 코드·스토어 |
| 요약 카드 | RunSummary(reducer) + SummaryBody | 테스트 |
| 드래그·기억 | detectDragGestures+clampMini+placement 저장 | 코드 |
| 중단 스위치 | 헤더 ✕(즉시)·취소 칩(중단)·기존 사이드 버튼 | 코드 |