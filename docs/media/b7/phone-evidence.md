# 실폰(23021RAA2Y, Android 15) 최초 연결 증거 — 2026-12-14 19:0x

## 연결
- 무선 디버깅 페어링(39959+코드) → connect 39779 → `192.168.1.133:39779 device` (topaz_global, Android 15, SDK 35)
- 설치: `adb install -r` → 성공(폰에서 MIUI 설치 승인 팝업 허용, -g는 SecurityException이라 미사용)

## 접근성
- `settings put secure`는 **권한 거부**(WRITE_SECURE_SETTINGS 없음 — 무선 셸 제한) — 하지만 Bound services 확인 결과 **OpenPhoneUse 서비스 이미 바인딩됨** (폰에서 수동 켬 또는 앱이 유도)
- `pidof com.phoneuse` = 25986 살아 있음

## MCP 표면 (실기기 첫 동작)
- DEBUG_MCP 브로드캐스트 → logcat `serving on port 9000 (tools get_screen, tap, type_text, batch, wait)`
- `adb forward tcp:9000` + curl:
  - `tools/list` → 5,892B, 도구 다섯 [tap, type_text, wait, batch, get_screen]
  - `get_screen` → 138,396B, 엔벨로프 `{"ok":true,"snapshot":"s1","complete":true,"nodes_observed":48,"app":"com.miui.home","chain":[{...app 40},{...system...}]}`
- MCP_MEASURE: `get_screen text=2838chars lines=51 image=134944chars` — 이미지 블록도 실림

## 에이전트 루프 (실기기 스모크)
- DEBUG_MODEL → P100-1 슬러그(ccs-http-192-168-1-161-8080/inkling-2-mini-sq-15) 확인
- DEBUG_RUN("open_settings") → `started=true`
- step=1: model 45.4s, in=16,946tok, open_app 2,620ms → step=2: model 20.2s, in=18,534tok(cached 16,988), **finish 5ms** — 루프 완주
- 총 2턴, 캐시 히트(cached=16,988/18,534) 확인 — 모델 호출·도구 실행·종료까지 실기기에서 동작

## 함정 (기록용)
- 무선 셸은 WRITE_SECURE_SETTINGS 거부 → 접근성은 adb로 못 켬(에뮬레이터와 다름). 서비스가 바인딩된 상태로 확인됨.
- DEBUG_RUN의 --es text에 한글: MIUI 셸이 쪼개서(띄어쓰기) 전달 실패("pkg=앱을") — ASCII 작업명으로 통과
- install -g: SecurityException(INSTALL_GRANT_RUNTIME_PERMISSIONS) — -r만 사용하고 권한은 앱에서 수동
