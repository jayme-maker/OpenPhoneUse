# DESIGN — agent-desktop의 컴퓨터-유즈 규율을 안드로이드에

상태: S1 설계. 브랜치 `jayme-maker/agent-desktop-android`(main 불변). 증거 형식은 아래 [증거 형식].

## 방향 (한 문장)

OpenPhoneUse 본체(에이전트 루프·SoM 스크린샷·ToolModule·RiskGuard·벤치·멀티 프로바이더) 위에
agent-desktop의 컴퓨터-유즈 규율(스냅샷-refs → JSON 엔벨로프 → 엄격 해결 → 헤드리스 액션 → 트레이스 →
MCP 표면 → 버전 맞은 스킬텍스트)을 얹고, 폰 위에서 그 규율로 작동시킨다.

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
- 액션이 자격 ref를 받으면 strict resolution: `relocate`(windowId+path+label) 재사용 →
  0개=STALE_REF(`not_delivered`,`safe`), 2개 이상=AMBIGUOUS_TARGET, 값·경계는 매칭에 쓰지 않음.
- 단위 테스트: `FakeDeviceController`의 페이크 화면 2장 — 성공/스탈/모호 3경로; `ToolSpecsPinTest` 갱신.
- 규칙: ToolModule 5단계, `tr(en,ko)` 이중 언어, RiskGuard/ConfirmPolicyGate/taint/SecretBox 우회 금지,
  AgentLoop/ModelBackend 재작성 금지, 엔벨로프·스냅샷 스키마는 additive만, 동작 변경마다 테스트.

## 버전 보존

- 브랜치에서 작업, 커밋+태그: v0.1-design → v0.2-builds → v0.3-\<슬라이스명\> → v0.4-works.
  force-push/rebase/reset/amend 금지. 초록(빌드+테스트)마다 `git push -u origin <브랜치>`. 태그마다 CHANGELOG 한 줄.
- versionCode/versionName: 지금 10/0.0.10. 결정: S1~S2는 유지, v0.4-works에서 versionName 0.1.0·versionCode 11
  로 올림(태그와 설치본의 어긋남 방지; versionCode는 내려가지 않는다).
- 라이선스: agent-desktop=Apache-2.0, OpenPhoneUse=MIT. 스키마·스킬텍스트·코드 차용은 파일 헤더와 이 문서에 표기.

## 증거 형식 (단계마다 보고에 그대로)

`명령` · exit code · 핵심 출력 1~2줄 · 산출물 경로(APK, 스크린샷, DESIGN.md, `git tag` 출력).
측정하지 않은 것은 "측정 안 함"이라고 쓴다.

## 게이트 질문 (코디네이터)

1. 형식: A(폰-두뇌) 먼저 → B(폰-타겟)? 둘 다?
2. S2 슬라이스: D1+D2(스냅샷 refs + 엔벨로프 + 스탈/모호 거부)?
3. 기기 증거(S3): 실 폰(현재 `adb devices` 비어 있음) / 에뮬레이터 / APK+설치 가이드?
4. push: origin = github.com/joungminsung/OpenPhoneUse. 브랜치+태그 push 해도 되나?
5. 제외 확정: Rust 코트 JNI/FFI 포팅?