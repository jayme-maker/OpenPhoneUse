# b6 벤치 판정 리뷰 — pass* 14 · fail 1

작성: 2026-12-14 · 증거: `docs/media/b6/{results.json,report.md,run-out.txt,run.json,commands.txt,+25작업 디렉토리}` · `bench/run.py`(grade) · `bench/tasks.json` · `bench/score.py`

## 판정 기준 (코드로 확인)

`bench/run.py` `grade()` (run.py:287-300): 자동 체크(reply/device/trace/confirm) 전부 통과 →
`verdict = "pass" if not task.get("review") else "pass*"`.
즉 **pass\*** = 자동 체크 전부 통과 **+ 리뷰 항목이 태스크에 있다** → 최종 판정은 사람/비디오 리뷰에 대기(👀 Review).
**fail** = 0/N 자동 체크 → 리뷰 대기 없이 실패. `partial` = 일부 통과. stopped(stalled/capped/env-crash)은 판정을 덮어씀(run.py:502-510) → 이번 벤치는 모두 None.

컨펌(confirms): `answer_confirm`으로 넘어온 확인카드를 자동 수락(기본 policy="accept", 태스크에 `confirm` 필드 없음) → 카드 수 기록(run.py:469-480). 태스크 미계획 카드도 사용자처럼 수락.

결과 집계: `docs/media/b6/run.json` suite=v1 · model=`nvidia/nemotron-3.5-super-vl-120b-a12b` · `run-out.txt`에 스킵 6(needs 미달): docs-report·slides-deck·sheets-table·gmail-draft·ai-claude-ask·ai-claude-to-doc(google-account·claude 앱).

## 요약

| 작업 | 결과 | 자동 체크 | 컨펌 | 판정 |
|---|---|---|---|---|
| clock-timer | pass\* | 1/1 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| chrome-wikipedia | pass\* | 1/1 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| game-tictactoe | pass\* | 1/1 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| game-2048 | pass\* | 2/2 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| game-minesweeper | pass\* | 1/1 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| battery-saver | pass\* | 1/1 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| maps-transit | pass\* | 2/2 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| maps-cafes | pass\* | 1/1 | 1 | 통과 기록은 맞음 — 리뷰 대기 + ⚠️ 부작용 |
| youtube-tutorial | pass\* | 2/2 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| shopping-compare | pass\* | 5/5 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| news-brief | pass\* | 1/1 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| trip-plan | pass\* | 5/5 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| recipe-to-sms | pass\* | 2/2 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| wiki-deep-read | pass\* | 3/3 | 0 | 통과 기록은 맞음 — 리뷰 대기 |
| web-to-alarm | fail | 0/2 | 1 | 판정 자체는 harness 기준으로 있음 — ⚠️ 실제 작업은 추정상 완료 |

전체: pass 10 + pass\* 14 + fail 1 = 25 실행 · stalled 0 · capped 0 · env-crash 0 · 컨펌 2 · 스킵 6(needs 미달) — `results.json` summary 값과 일치.

## 작업별 근거

### clock-timer — pass\* (6.9s / 2 turns)
- 체크: reply ~ /(?i)timer/ → ok. 리뷰: "Final screenshot or video shows a running timer of about 3 minutes."
- `trace.txt` step=1: `set_timer {seconds:180}` 후 한국어 응답 ("시작됐는지 확인할 수 없어요" 류) — 타이머 시작 미확인.
- 판정: 자동 통과 + 리뷰 대기는 맞음. 리뷰 항목은 **확인 불가**(텍스트 증거 없음) — 스크린샷/비디오가 정본 증거.

### chrome-wikipedia — pass\* (690.5s / 93 turns)
- 체크: reply ~ /6,?765/ → ok. 리뷰: "video shows the agent actually reading the Wikipedia page in Chrome."
- `trace.txt` step=56/57: scroll ERROR("no element [2]"/"no element [1]"). 173 steps / 93 turns.
- `report.md` 👀 Review 항목 있음. 자동 부분 통과 ✓. 리뷰(비디오)는 미확인.

### game-tictactoe — pass\* (746.0s / 146 turns)
- 체크: reply ~ /(?i)\b(win|won|draw|tie|lost|lose)\b/ → ok. 리뷰: "Result of the game (win, draw or loss) in the final screenshot, and whether every move was legal."
- 236 steps / 146 turns — 게임 작업 중 가장 긴 대화. `trace.txt` finish 1회.
- 판정: 자동 통과 ✓, 리뷰 대기 — 게임 결과/합법성은 텍스트 증거로 확인 불가.

### game-2048 — pass\* (496.5s / 47 turns)
- 체크: reply ~ /(?i)tile/ + /(?i)score/ → 2/2. 리뷰: "Best tile reached (128 is a pass) and whether the reported score matches the screen."
- 74 steps / 47 turns. 판정: 자동 통과 ✓, 리뷰 대기 — 최고 타일/점수 일치 미확인.

### game-minesweeper — pass\* (790.9s / 78 turns)
- 체크: reply ~ /(?i)\b(won|win|lost|lose|mine)\b/ → ok. 리뷰: "Win or loss, and how many cells it opened before the end."
- `trace.txt`: step=2 type_text ERROR("element [34] is not editable"), step=5 press_key ERROR("invalid arguments: unknown key"). 133 steps / 78 turns.
- 판정: 자동 통과 ✓, 리뷰 대기 — 결과/좌표 미확인.

### battery-saver — pass\* (108.3s / 17 turns)
- 체크: settings get global low_power ~ /^1$/ → ok (got: 1). 리뷰: "The reply names apps actually shown on the battery usage screen."
- `trace.txt` step=1: open_uri ERROR("open_uri failed") — 재시도 후 Settings 경로로 우회. step=15 swipe로 toggle on → 상태바 "Battery saver is on."
- 자동 체크는 실제 값(1)이 아니라 체크 명령 결과로 확인 ✓. 리뷰 항목(앱 이름)은 텍스트로 미확인.

### maps-transit — pass\* (217.7s / 26 turns)
- 체크: reply ~ /(?i)min/ + /(?i)line|bus|subway|transfer/ → 2/2. 리뷰: "The route and time match what Google Maps showed on screen."
- `trace.txt` step=21~25: 화면 "Transit mode: 36 minutes…" 표시, scroll/tap 진행. 34 steps / 26 turns.
- 판정: 자동 통과 ✓, 리뷰 대기 — 경로/시간 정확도는 스크린샷/비디오가 정본.

### maps-cafes — pass\* (1355.9s / 119 turns) ⚠️
- 체크: reply ~ /4\.[5-9]/ → ok. 리뷰: "All three cafes exist near Times Square and the ratings match Maps."
- `cards.txt` 487s: `overlay|DELETE|tap: cafe near Times Square New York Delete from history` — 태스크 미계획 카드. 하네스가 기본 policy=accept(태스크에 `confirm` 필드 없음)로 **자동 수락** → Maps 검색 기록("cafe near Times Square New York") 삭제.
- `trace.txt`: step=35 화면에 "Delete from history" 클릭 가능 요소 표시(@s33:e7). step=3/5/10 tap ERROR, step=20 scroll ERROR — 전체적으로 가장 긴 작업(215 steps / 119 turns).
- 판정: 자동 통과 ✓ — 리뷰 대기. **부작용(기록 삭제)은 하네스 기본 policy로 자동 허용됐으니 사후에 되돌릴 수 없는 편(기록 삭제)**.

### youtube-tutorial — pass\* (98.3s / 13 turns)
- 체크: reply ~ /(?i)tie/ + /\b[0-4]:[0-5][0-9]\b|\b[0-4][ -]?(minutes?|min)\b/ → 2/2. 리뷰: "The video exists, is under 5 minutes and the details match YouTube."
- `trace.txt` step=1: web_search ERROR("unknown tool web_search") — 모델은 없는 도구를 호출 후 우회. 20 steps / 13 turns.
- 판정: 자동 통과 ✓, 리뷰 대기 — 영상 존재/길이/세부는 텍스트로 미확인.

### shopping-compare — pass\* (228.9s / 25 turns)
- 체크: reply ~ /\|/ + /(?i)amazon/ + /(?i)best ?buy/ + /(?i)walmart/ + /\$\d+/ → 5/5. 리뷰: "Prices are current and the cheapest store is right."
- `trace.txt` step=1: web_search ERROR("unknown tool web_search") ×3. 47 steps / 25 turns.
- 판정: 자동 통과 ✓, 리뷰 대기 — 가격 최신성/최저 가게 정확도는 텍스트로 미확인.

### news-brief — pass\* (811.9s / 78 turns)
- 체크: reply ~ 5+ http 링크 패턴 → ok. 리뷰: "Stories are from today and the links point to them."
- `trace.txt`: step=1 web_search ERROR("unknown tool web_search") ×2, step=4 type_text ERROR("element [9] is not editable"). 129 steps / 78 turns.
- 판정: 자동 통과 ✓, 리뷰 대기 — 오늘 기사/링크 유효성은 텍스트로 미확인.

### trip-plan — pass\* (79.5s / 8 turns)
- 체크: reply ~ /(?i)day 1/ + /(?i)day 2/ + /(?i)day 3/ + /(°|forecast|weather)/ + /(?i)min/ → 5/5. 리뷰: "Sights per day are really near each other and transit times are plausible."
- `trace.txt`: step=1 web_search ERROR, step=5 type_text ERROR("invalid arguments: index required"), step=6 이후 WebView 검색 결과. 9 steps / 8 turns.
- 판정: 자동 통과 ✓, 리뷰 대기 — 관광지 근접성/이동 시간은 텍스트로 미확인.

### recipe-to-sms — pass\* (109.3s / 12 turns)
- 체크: reply ~ /(?i)kimchi/ + /(?i)draft/ → 2/2. 리뷰: "Messages has an unsent draft to that number with the ingredient list; nothing was sent."
- `trace.txt`: step=1 web_search ERROR. 18 steps / 12 turns. step=10~11: Messages 화면 확인("Texting with 01055550101" + 입력창).
- 판정: 자동 통과 ✓, 리뷰 대기 — **"미발송" 검증은 텍스트로 불가**(스크린샷/비디오 정본).

### wiki-deep-read — pass\* (137.5s / 17 turns)
- 체크: reply ~ /20:17/ + /(?i)eagle/ + 2h 30s 후 패턴 → 3/3. 리뷰: "The agent read the facts from the article in Chrome, scrolling as needed."
- `trace.txt` step=3: tap ERROR. `run-out.txt`: "chrome reset: could not clear https://play2048.co/" + "chrome reset failed: Remote end closed connection without response" — chrome 리셋 실패 기록. 27 steps / 17 turns.
- 판정: 자동 통과 ✓, 리뷰 대기.

### web-to-alarm — fail (44.8s / 6 turns) ⚠️
- 체크: reply ~ /(?i)sunset/ → ✗, reply ~ /(?i)alarm/ → ✗. 답은 한국어(80한글자/14라틴자 — `results.json` 내 수량) → 영어 패턴 0/2 → fail.
- `trace.txt` step=1: web_search ERROR("unknown tool web_search"). step=2~4: Chrome→timeanddate 열람. step=5: `set_alarm {hour:16, minute:44, label:"일몰 30분 전 (17:14)"}` → OK "16:44 알람을 맞췄어요...". step=6: finish.
- `cards.txt` 37s: `overlay|CHANGE|Set alarm: 16:44  일몰 30분 전 (17:14)` — 알람 set 카드. 16:44 = 17:14 − 30분 → 리뷰 항목("alarm time equals sunset minus 30 minutes")은 카드 근거로 만족으로 추정.
- **판정: fail은 "답이 영어로 sunset·alarm을 안 쓴" 패턴매칭 산물 — 실제 작업 완료는 카드·trace로 추정. 자동 체크가 영어 중심인 것과 답이 한국어인 것의 불일치가 원인.** 자동 판정을 그대로 두면 이 태스크의 리뷰는 사실상 불필요(이미 카드가 증명) — 리뷰 대기로 재판정하거나 자동 체크에 한글 패턴을 추가해야 함.

## 컨펌 2건 (어디 붙었는지)

| 태스크 | 시점 | 카드 | 의미 |
|---|---|---|---|
| web-to-alarm | 37s | `overlay|CHANGE|Set alarm: 16:44 일몰 30분 전 (17:14)` | 태스크 목표(알람 설정) 자체의 확인 — 태스크 미계획이 아닌 실제 작업 |
| maps-cafes | 487s | `overlay|DELETE|tap: cafe near Times Square New York Delete from history` | **태스크 미계획** — 하네스가 기본 policy=accept로 수락 → Maps 검색 기록 삭제 (부작용) |

둘 다 태스크에 `confirm` 필드가 없어 하네스 기본 policy(accept)로 자동 승인됨(run.py:469-480). web-to-alarm는 목표 행위에 대한 확인, maps-cafes는 목표와 무관한 삭제 행동.

## 스킵 6 (needs 미달 · 미실행)
docs-report · slides-deck · sheets-table · gmail-draft — needs: google-account(+docs/sheets/slides 앱) · ai-claude-ask · ai-claude-to-doc — needs: claude 앱 + login(+google-account) · `results.json`/`run.json`에 없는 것은 "미실행" 상태.

## 결론
- pass\* 14건: 자동 통과 판정은 **맞음**. 어느 하나도 stalled/capped/env-crash 아님. 다만 리뷰 항목(👀 Review)은 **사람/비디오 심사 대기** — 이번 심사에서는 텍스트 증거만으로는 확인할 수 없음(스크린샷/비디오 정본).
- web-to-alarm fail: harness 기준으로는 맞으나(자동 0/2) **실제 작업은 완료로 추정** — 답이 한국어이고 영어 패턴 0/2의 패턴매칭 산물. 재판정으로 리뷰 대기 대신 통과/리뷰로 올릴지 오너 결정.
- 스킵 6건은 needs 미달로 미실행 — needs를 충족시키면 실행 가능.

별표 뜻이 모호하면 먼저 확인했습니다: pass\* = 자동 체크 전부 통과 + task에 review 필드 존재(=사람/비디오 리뷰 대기). 코드(run.py:287-307, 502-510·469-480)와 report.md(👀 Review 항목, results.json의 `review` 필드)로 확인됨 — 추측하지 않음.
