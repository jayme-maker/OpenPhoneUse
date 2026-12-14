# UI-STATE — B11: 클릭 UX · 아이폰 UI · 데스크톱 2단계 결정 (2026-12-14)

## 작업 A — 아이폰 스타일 UI (v0.14-ios-ui)
- **토큰만 교체**(Theme.kt LightPu/DarkPu) — 전 화면·컨트롤·오버레이가 자동 적용. 화면 구조·컴포저블 재작성 없음.
- primary=accent(파랑 #007AFF/#0A84FF): 버튼·전송/중단 원 채움. 스위치 on=success(초록 #34C759), 손잡이 흰 원+그림자.
- 세그먼트 on 캡슐: 라이트=흰, **다크=#636366** — 흰 캡슐+흰 글자면 안 보임(iOS 다크 세그먼트도 회색 캡슐).
- money=주황(iOS orange), memory=보라(iOS purple), danger/success/secure/스크림 등 iOS 팔레트로.
- 스크림 옅게: light 0x52→0x40, dark 0x8C→0x73.
- 카드/시트 radius: 18/22→16(카드셸 기본값·다이얼로그·드로어·타일·카드 뷰), 도크 26→16, 컴팩트도크 24→16,
  미니뷰 20→16, 모델/음성 시트 28→16. **필은 유지**(입력 필 22, 스탑칩 18, 드로어 필 20, 말풍선 18/4, 컴포저 26).
- 굵기: ui/ 전체 SemiBold→Bold(제목·강조), PuButton 글자 SemiBold. **Theme.kt 폰트 로더 가중치 목록은 제외**
  (Plex Sans KR의 SemiBold 면을 그대로 쓰기 위해 —줄이 폰트 로딩 목록). 자간·타이포그래피 스타일은 손 댐(화면이 명시 사이즈 사용).
- 오버레이: TouchMarks 링·BorderGlow·StatusDot halo = pu.accent(하드코딩 오렌지 제거). 도크 무카드 테두리=accentBorder.
- 위젯(WidgetUi light/dark 스킴+주석), 알림(Notifier), 위젯 프리뷰(colors.xml) 악센트도 파랑.
- 런처 아이콘(브랜드)·말풍선 비대칭·캡슐 필은 의도적 유지.

## 작업 B — 클릭 UX (v0.14.1-click-ux)
- **썸네일 터치 점**: state.touch(showTouch가 기록, 마크가 사라져도 유지) + 화면 크기(LocalConfiguration) +
  `touchInThumb`(ContentScale.Crop 매핑 순수함수 — 테스트). 점=파랑 채움+흰 테.
- **속도 칩**: 기존 ControlSpeed 설정(빠르게/보통/천천히)의 요약카드 지름길 — 탭=다음 값 순환.
  SettleSpeed.scale은 AppGraph가 설정과 동기화하므로 칩 하나면 끝(신규 로직 없음).
- **다시 시도 칩**: AgentEvent.Failed가 state.failed(스텝 라벨, 없으면 메시지)를 남기고 Acting/Thinking이 지움.
  칩 탭=onSteer("다시 시도해 줘: <스텝>") — 실행 중일 때만 먹는 기존 경로(끝난 실행이면 무해하게 실패).
- **터치 설명 한 줄**: 요약 카드에 "터치: 화면의 점과 링은 에이전트가 만 자리예요"(RunSummary 목록은 이미 있음).

## 작업 C — 데스크톱 2단계 (v0.15-desktop-app)
- **공유 소스 shared/**: Tokens(Tokens.kt·toScheme) + Controls + Icons + Lang/tr + ModelSettings(상수·enum) +
  ModelSheet — :app·:desktop 양쪽 kotlin srcDir. 파일은 원래 패키지 유지(임포트 변경 없음).
- 안드로이드 의존은 파라미터로: onManageUsage(인텐트 실행), mono(폰트 패밀리). SettingsStore의
  DEFAULT_MODEL/MODEL_PRESETS/ReasoningEffort는 shared로(SettingsStore는 재참조). Lang.update(LocaleList)는 :app 확장.
- 데스크톱 창: 제목 "PhoneUse", 다크=isSystemInDarkTheme(시스템 따름), 실물 화면=ModelSheet(모델 목록·세그먼트·스위치).
- 스크린샷: shot 모드(ComposeScene 오프스크린 렌더) — 창 없이 PNG. SKIKO_RENDER_API=SOFTWARE로 실행(D3D12 어댑터 실패 회피).
- **결과(B11b)**: shared/ 소스셋 — ModelSettings(상수·enum)·Lang/tr·Icons·Controls·Tokens(Tokens.kt·toScheme)·ModelSheet·modelDisplayName(ModelNames.kt) 이동, 패키지·임포트 유지.
  - 와이어링: :desktop = `kotlin.sourceSets.configureEach`(main에 ../shared). :app = `tasks.withType<KotlinCompile>().source(rootDir/shared)` —
    AGP 내장 코틀린은 소스셋 java 디렉터리를 안 읽음(`sourceSets["main"].java.srcDir`는 무시, 상대·절대 모두).
  - 시트 파라미터: onManageUsage(인텐트 실행), mono(폰트 패밀리). SettingsStore는 ModelSettings 재참조. Lang.update(LocaleList)는 :app 확장(i18n/LangLocales.kt).
  - 데스크톱 창: 제목 "PhoneUse", 다크=시스템, 실물 ModelSheet. shot = ImageComposeScene 오프스크린 → PNG(Enter 시 시트 정착 프레임).
# UI-STATE — B13: 상단 진행 바 + 토스트 (2026-12-14)

## 오너 지시
작동 중 하단 도크가 작업 화면을 가림 → 클릭에이전트처럼 상단에 진행+취소만, 단계 진행 등 이벤트는
폰 알림처럼 떴다 사라지는 토스트로. 입력·목표 변경은 앱으로(도크의 입력창 제거).

## 창 구조 (OverlayManager)
- **도크 창 → 스트립 창**: 같은 창을 위로 올렸다. `WRAP_CONTENT × WRAP_CONTENT`,
  `TOP|CENTER_HORIZONTAL`, `FLAG_LAYOUT_IN_SCREEN` + 컷아웃 ALWAYS, `fitInsetsTypes = 0`
  (y는 [positionStrip]이 상태바 아래로 직접). 손잡이(handoff)도 같은 창 — `setHandoff`는
  gravity/width/flags/cutout을 더 이상 바꾸지 않고 `positionHandoff()`만 부른다.
- 내용 = `[진행 줄] [카드(3버튼·입력) 또는 손잡이 바]` + 그 아래 `[토스트]`.
  카드는 **뜰 때만** 입력 필을 데린다(Ask의 빈 옵션·Confirm의 "다르게 하려면"이 입력으로만 답함).
- 진행 줄 = 점 + `3/7 · 카톡 켜기` + (감독 중 칩) + 셰브론 + 중단 칩. 44dp 내외, 반투명 surface.
  줄 탭 = 작업 뷰 스위치 펼침(`AutoShowToggle` — 도크가 들고 있던 유일한 토글, 미니뷰 펼침에만
  있으면 autoShow 꺼지면 되돌릴 길이 없어 줄에 남김).
- **작업 중 도크 숨김**은 이제 안 함: 줄이 상단이 됐고 카드는 줄 아래로 내려온다.
- 손잡이 중엔 줄이 숨고(`stripLive` false) 손잡이 바만 보인다. `positionHandoff`는
  `stripBodyHeight`(토스트 제외)로 높이를 잡는다 — 토스트가 바를 흔들지 않게.
- **미니 뷰 y 오프셋**: `miniBaseY`(기억/드래그 값) + `stripBodyHeight`. 스트립의 `onBodyHeight`
  콜백이 높이를 알려주면 `applyMiniOffset`이 따라 내린다. 토스트는 몸통 높이에 없으므로 진동 없음.
- `applyState`: 스트립은 `stripLive`일 때만 터치를 받고(`!live && card == null` → 통과),
  알파는 캡처/ 통과/ 음성 시트 때만 0. `stripKey`(phase, card)가 바뀔 때만 SideEffect로 호출 —
  터치 점마다 updateViewLayout이 아니게.

## 상태 (AgentUiState / Reducer)
- `RunToast(text, kind, id)` + `ToastKind{WORK,GOOD,WARN}` + `AgentUiState.toast`.
  `withToast`가 id를 올림(같은 문장도 다시 토스트).
- `toastOf(event)`: Acting·PlanUpdated(진행 중 항목)·Searching·Remembered·Forgot·DeviceTaskDone·
  Finished·Failed·Cancelled 만 알림. Thinking·Log·StepDetail·StepObserved·Usage·Card·TextDelta·
  Sources·DeviceUse·TextReset·Card는 상태만.
- 카드가 뜨면 `OverlayUserGate.request`가 `card.prompt()`(승인 필요/질문/이유)을 토스트.
- 줄 끝 요약: Finished → `✓ 완료: …` 토스트 한 번. 요약 카드는 앱 대화 화면에 그대로.

## 토스트 그리기 (OverlayUi)
- `ToastPill`: `remember(toast)` + `LaunchedEffect` 2400ms 후 hidden, `AnimatedVisibility`
  fadeIn/fadeOut 200ms. 문장 앞 기호 `toastMark` = ⚙/✓/⚠, 색 = text2/success/danger.
- `StripContent(..., onBodyHeight)` — 몸통(줄+카드) 높이만 보고. `hitStrip`은 `hitMini`와 같은 규칙.
- 지운 것: `DockContent`·`CompactDock`·`StatusHeader`·`compactDock()`·`dockCollapsed`(줄 위 한 줄
  도크), 도크의 LogLines·AutoShowToggle·"터치 잠김" 줄, `isInDock`·`dockHideDepth`·`dockFitInsets`.

## 테스트
- `StripTest`(신규): stripLive·toastMark·hitStrip·withToast id·card.prompt.
- `AgentEventReducerTest`: 단계 토스트·결과/실패 토스트·계획의 진행 항목·알림 없는 이벤트.
- `AgentUiStateTest`: compactDock 테스트 삭제.
- `testDebugUnitTest` 1858개·skipped 4·failures 0·errors 0.

## 단계
| # | 단계 | 한 것 |
|---|------|-------|
| 1 | `OverlayManager` | 도크 창 → 스트립 창(`TOP·CENTER_HORIZONTAL`, `fitInsetsTypes=0`, 컷아웃 ALWAYS), 손잡이도 같은 창, `positionStrip`·`topInset`·`applyMiniOffset`, `stripKey` 가드 |
| 2 | `OverlayUi` | `StripBar`(점·진행 문구·감독 칩·셰브론·중단 칩) + `ToastPill`(2400ms, fade 200ms), 카드는 뜰 때만 입력 필, `DockContent`·`CompactDock`·`StatusHeader`·`compactDock()` 삭제 |
| 3 | `AgentEventReducer`·`AgentUiState` | `RunToast`·`ToastKind`·`withToast`·`toastOf`(9개 이벤트), `OverlayUserGate`가 카드 `prompt()`를 토스트 |
| 4 | 미니 뷰 | `miniBaseY + stripBodyHeight` — 추가·배치·드래그·저장·복원 모두 |
| 5 | 테스트 | `StripTest` 5개, `AgentEventReducerTest` 4개 추가 |
| 6 | 증거 | 에뮬레이터 dumpsys 5장 + 스크린샷 7장(아래) |
| 7 | 커밋 | `v0.16.1-topbar` |

## 증거 (에뮬레이터 emulator-5554, 2026-12-14 21:15)
- **창 네 개** (`windows-strip.txt`): `PhoneUse strip` Rect(239,157-841,274)=602×117 · `PhoneUse mini view` (260,285) ·
  `PhoneUse border`·`PhoneUse blocker` 1080×2400. **`PhoneUse dock` 창은 없다.**
- **미니 뷰 오프셋**: 285 = `miniBaseY`(168) + `stripBodyHeight`(117). 스트립 위쪽 157 = 상태바(136)+8dp.
- **토스트** (`windows-heights.txt`, 표본 간격 ~1.1s): 카드+토스트 840×**883** → 2.4s 뒤 카드만 840×**768**.
  줄만인데 232인 표본도 하나 = 117+16(간격)+99(토스트). **미니 뷰는 936에서 표본 내내 안 움직였다.**
- **카드** (`windows-toast.txt`/`-toastgone.txt`): `confirm` 후 840×883(토스트) → 768(토스트 사라짐), 미니 (260,936) 그대로.
- **작동 중** (`windows-run.txt`, `DEBUG_RUN "설정 앱 켜기"`): strip 602×117 · 미니 (260,285) — 20표본(≈22s) 동안 줄만.
- **그림** `docs/media/b13/`: strip-run0(줄) · strip-toast(카드+⚙ 승인 필요) · strip-toast-gone(카드만) ·
  strip-run1·run2(작동 중) · strip·strip-confirm(이전 캡처).
- **logcat**: `DEBUG_RUN: started=true` → `DEBUG_ANSWER` → `DEBUG_OVERLAY: confirm result=false` → `DEBUG_STOP`.

## 클코 메모 (2026-12-14 23:4x) — B16에게
- B15 워커 팽창 죽음 → 남긴 코드(스킬 강화)를 클코가 검증 중: 컴파일 초록(suspend 누락 1곳 고침)+OptIn 추가. testDebugUnitTest 돌리는 중.
- 빌드 경합: 그레들 락 — B16의 build2가 B15 검증 빌드 뒤에 대기 중일 것. 끝나면 진행해도 됨.
- B15 남긴 것은 커밋 안 됨 — B16이 커밋하지 말고 B15 몫과 분리해 커밋(overlay만).

## 클코 메모 2 (2026-12-14 23:5x) — B15 검증 현황
- B15 남긴 코드의 테스트: 내 백그라운드 빌드가 16분 후 FAILED — 실패 6건은 **전부 B15 몫(AgentLoop·StepDescription·ToolSpecsPin)**, overlay(내 몫 B16)는 전부 초록.
- AgentLoopTest XML이 22:08 것(내 수정 전) — 내 빌드가 XML 갱신 못 하고 끝났을 수도. 확정 재검증 필요.
- B16아: B15 몫 실패 6건은 클코가 고친다 — 너는 overlay만 확정하고 계속 진행해도 됨. 내가 B15 고치는 동안 그레들 락 조심(내 빌드 끝나고).

## B24 메모 (2026-12-15) — B18 이어받기 마무리
- steer 창(B18 코드 그대로 검증): 스트립·미니뷰의 인라인 입력 제거 → 별도 `PhoneUse steer` 창(유일하게 focusable, 스트립 아래 y=strip하단). ✎가 카드 유무 무관 토글(`steerInputAfterTap`), placeholder는 카드별(`steerPlaceholder`), 전송 성공 시 GOOD 토스트 "전달됨: …", 거부 시 창에 남고 안내 줄. 에이전트 제스처는 steer 창/IME 밴드에서 시작하면 취소(`inImeBand`+`isInSteer`).
- 증거(에뮬레이터 s3/emulator-5554): `DEBUG_OVERLAY show`(ACTING) → 스트립 Rect(229,157-851,274) · ✎탭 → steer HAS_DRAWN y=274·IME shown → 텍스트 입력 → `docs/media/b24/steer-open.png` · ✎ 재탭 → NO_SURFACE → `steer-closed.png`. `DEBUG_RUN`은 started=true였으나 에뮬레이터에서 모델 진행이 없어 창이 뜨지 않음 — steer 동작은 동일 오버레이 경로(show)로 확인.
- 눈길 브랜딩: README 4개 + strings(en app_name=Nungil·ko 설명 눈길) + RunSteps 문구. 남은 OpenPhoneUse는 저장소 URL/APK 이름뿐.
- `testDebugUnitTest` BUILD SUCCESSFUL (7m41s).
