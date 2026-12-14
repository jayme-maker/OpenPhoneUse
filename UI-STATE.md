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