
# 초기 세팅 진행 기록 (2026-12-14 20:1x~20:2x)

## 우리 표면으로 한 것 (성공)
1. Google 로그인 — get_screen으로 로그인 버튼 찾고 tap(ref) 2번: "Google로 계속하기"→계정 선택("이준민 ddunddunyy@gmail.com")→온보딩 시작 (계정 선택 화면이 GMS에서 열림)
2. 온보딩 1단계(6단계 중 1) 읽고 "다음" tap
3. 온보딩 2단계(폰 조작 설명) 읽고 "동의하고 설정 열기" tap → MIUI 접근성 설정 화면 도달
4. MIUI 접근성 목록에서 "다운로드한 앱"→"Agentlas 폰 조작"→스위치 tap → **MIUI 위험 경고 다이얼로그** ("저는 일어날 가능성이 있는 위험을 인지하고…") — 체크박스 tap(label 행 e9로)→"확인" tap → **Agentlas 접근성 서비스 바인딩 성공**(enabled_accessibility_services에 둘 다 나옴)
5. Agentlas 온보딩 복귀 → 알림 켜기 tap → 시스템 알림 허용 tap

## 발견된 버그 2개 (우리 하네스)
1. **빈 레이블 노드는 영원히 STALE_REF** — `SnapshotRefs.keyOf`가 label이 비면 null을 반환 → 정체 없음 → resolve 불가. MIUI 다이얼로그의 체크박스(e10, 라벨이 e11에 분리)를 e10으로 tap하면 매번 STALE. **해결: label이 비면 (window, class, text 유무)로 fallback key를 만들거나, 분리 라벨을 병합해야** — 실전에서 흔한 패턴(체크박스+별도 라벨 TextView).
2. **표면 잠금 교착** — "refused while a run or a card uses the overlay"가 DEBUG_STOP 두 번으로도 안 풀림 → 앱 force-stop으로만 해제. 카드가 닫힐 때 잠금 해제 콜백이 누락되는 것으로 보임(스톱 핸들러가 카드 잠금을 안 푸는 듯).

## 교훈 (동시 운영)
- **접근성 설정 서로 충돌**: 두 앱의 서비스를 동시에 켜면 settings put이 서로를 덮어씀(force-stop이 enabled 목록을 null로 만듦). 두 서비스 켜기는 MIUI 설정 UI에서 수동/우리 표면으로 켜고, **셸로는 건드리지 않기**.
- Agentlas 켜자마자 우리 서비스가 enabled 목록에서 사라짐(덮어쓰기) — 다시 켜야 함.
- uiautomator dump는 접근성 서비스 없이도 됨(터치는 못 하지만 관찰은 가능) — 표면이 죽었을 때 fallback.

## 오너에게 필요한 것
- 폰에서 **PhoneUse 접근성 다시 켜기**(설정→다운로드한 앱→OpenPhoneUse) — Agentlas를 켜는 과정에서 우리 서비스가 꺼졌음. (또는 Agentlas 서비스를 끄고 우리만 켜도 됨 — 비교 테스트는 순서대로)
- 그 다음: Agentlas 온보딩 이어서(우리 표면으로) → Agentlas 완료 → 우리 PhoneUse에 같은 작업 시켜서 비교.

# 초기세팅 진행 — 5단계 중 5단계까지 완료 (2026-12-14 20:4x)

## 완료
- 온보딩 3단계(컴퓨터 연결) — 나중에
- 온보딩 4단계(에이전트 이름) — 한글 "클코"는 무선 셸 한글 전송이 깨져(인코딩) → type_text로 "Poko" 입력 성공, 말투 "짧고 간결하게"(기본), "이 이름으로 시작" tap
- 온보딩 5단계(첫 일 데모) — "다음"
- AI 대화 동의 화면 — "동의" tap (Anthropic·예비 OpenAI로 전송 명시)

## 하네스 비교 실측 (우리 것이 더 잘한 것)
- type_text: 우리 도구가 폰에 텍스트를 성공적으로 넣음(delivered_unverified) — 첫 시도 한글은 무선 셸 깨짐이 원인이지 우리 도구 문제 아님(ASCII는 OK)
- STALE_REF 재발: 같은 화면에서 get_screen → tap 사이 화면이 미세하게 변하면(파일럿 애니메이션 등) STALE — 재읽고 바로 tap하면 통과. 엄격 해결이 실전에서 일함(오작동 방지).
- **표면 잠금 버그 재확인**: DEBUG_STOP 두 번→"refused while a run or a card uses the overlay" 유지 → force-stop 필요. **이 버그가 이번 세션에서 3번 반복** — 스톱이 카드 잠금을 안 푸는 것 확정. 최우선 수정 대상.

## 현재 막힌 것
- force-stop 이후 접근성 설정이 통째로 리셋됨(enabled_accessibility_services=null, Bound={}) — MIUI가 force-stop을 두 서비스 모두에 적용한 듯. **셸 put이 SecurityException으로 막힘(무선 셸 권한)** → 수동으로 다시 켜야 함.
- 접근성 설정 화면은 열어 둠(오너가 두 개 켜면 됨).

## 다음
1. 오너: 설정→다운로드한 앱→OpenPhoneUse+Agentlas 둘 다 켜기(한 번에 하나씩, 확인 누를 때마다)
2. 클코: Agentlas 온보딩 마지막(홈 화면 도달) → Agentlas에 작업 시키고 관찰 → 우리 PhoneUse로 같은 작업 비교

# 중단 보고 (2026-12-14 20:5x)

## 상태
- Agentlas 온보딩: 5단계 중 AI 동의 화면까지 완료(동의 tap 전송됨) — 홈 도달만 남음(표면 잠금 버그로 재시작 필요)
- **접근성 두 서비스 모두 꺼진 상태**: force-stop이 MIUI에서 두 서비스 모두 해제시킴. 셸 put은 무선 권한으로 막힘(SecurityException).
- 접근성 설정 화면을 폰에 열어 뒀다.

## 오너가 해야 할 것 (터치 4번)
1. 접근성 설정(열려 있음) → 아래로 스크롤 → "다운로드한 앱"
2. "OpenPhoneUse" → 켜기(위험 확인이 뜨면 체크+확인)
3. 뒤로 → "Agentlas 폰 조작" → 켜기(같은 방식)
4. 끝나면 "둘 다 켰다" 한마디

## 그 다음 클코가 함
- Agentlas 홈 도달(온보딩 마무리) → Agentlas에 실제 작업 하나 시켜보고 관찰(하네스 실측) → 우리 PhoneUse에 같은 작업 시켜서 비교 → 비교 리포트

# 결정적 발견 — 표면 잠금 교착이 순환됨 (2026-12-14 20:58)

- 표면 잠금 버그가 **순환 구조를 만든다**: 카드/런 잠금 유지 → DEBUG_STOP으로 안 풀림 → force-stop → **MIUI가 접근성 서비스 통째 해제** → 수동 재켜기 필요 → 오너 개입 4번/세션.
- Agentlas 동의 화면에서 tap이 성공해도 잠금이 풀리지 않아 다음 get_screen이 막힘. 동의 tap은 아마 전송됨(uiautomator로 화면 확인 — 동의 버튼 아직 있음 = tap이 안 갔거나 화면이 그대로).
- **이 버그가 실전 사용 불가급** — 오너가 "구글 심사 통과한 하네스" 수준을 원한다면 이거부터 고쳐야 한다. STALE_REF(빈 라벨)와 함께 B14 최우선.
- 지금: 접근성 설정 화면 열어둠, 스크롤로 "다운로드한 앱" 못 찾음(화면이 목록 상단만 보여줌 — 오너 손이 필요).

# 중요 발견 (2026-12-14 21:0x) — 서비스 바인딩은 둘이 동시에 못 한다

- 오너가 "둘 다 켜놨다" 했지만 **enabled 목록에는 Agentlas만 있고 바인딩도 Agentlas만**.
- Android의 진실: **enabled_accessibility_services는 설정 값이고, 실제 바인딩은 각 서비스가 시스템에 연결되어야 한다**. MIUI는 force-stop으로 목록에서 지우고, 다시 목록에 넣어도 **앱이 한 번 실행되며 자기 서비스를 재연결해야** 바인딩된다.
- 우리 앱을 열어도 바인딩이 안 됨 → 목록에 아예 없기 때문. **OpenPhoneUse가 목록에서 빠져 있다** — 오너가 Agentlas만 다시 켠 것.
- 결론: **OpenPhoneUse 접근성만 한 번 더 켜면 된다** (설정→다운로드한 앱→OpenPhoneUse→켜기). Agentlas는 이미 바인딩됨.

## 잠금 교착 우회 (force-stop 없이)
- 다음부터는 force-stop을 쓰지 않는다. 표면이 막히면: DEBUG_STOP → 10초 대기 → DEBUG_STOP 재시도. 그래도 안 되면 오너에게 알리고 앱을 수동으로 최근화 스와이프로 종료하게 한다(force-stop 대신 — 스와이프 종료는 접근성을 안 건드린다... 확인 필요).

# Agentlas 온보딩 완료 (2026-12-14 21:1x)
- 오너가 동의 tap → **온보딩 끝, Agentlas 홈 도달**: "Poko의 말: 안녕. 나 Poko / 필요한 건 짧게 바로 도울게 / 뭐라고 부르면 돼? 무슨 일 해?" + 메뉴(에이전트 만들기·프로필·새 대화)
- 모델: "Agentlas 서버의 더 큰 모델"(클라우드) — 자체 Gallimimus는 온디바이스 옵션일 수도.

## 다음 단계
1. Agentlas에 실제 작업 시키기: 무선 셸 터치는 INJECT_EVENTS 거부라 → **우리 표면이 살아 있으면 우리가 폰을 터치해 Agentlas에 목표 입력**, 죽어 있으면 오너가 앱에 직접 타이핑. 관찰은 우리가 get_screen으로.
   테스트 작업 후보: "설정 앱 열어서 블루투스 상태 보여줘" 또는 "계산기 켜서 12 곱하기 7 알려줘"
2. 같은 작업을 우리 PhoneUse로 시켜서 시간·턴·성패 비교.
3. 비교 리포트 → 우리 하네스 반영 목록 확정.
