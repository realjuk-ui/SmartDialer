# Smart Dialer

음성·영상통화, 연락처, 통화 녹음과 전사·요약을 한곳에서 사용하는 Android 전화 앱입니다.

**녹음 기능은 [ShizuCallRecorder](https://github.com/kitsumed/ShizuCallRecorder)의 Shizuku 기반 비루팅 통화 녹음 방식을 참고했으며, IMS 설정은 [Pixel IMS 1.3.2](https://github.com/kyujin-cho/pixel-volte-patch/tree/1.3.2)의 권한 위임·broker 코드를 일부 이식했습니다.**

| 참고·기반 프로젝트 | 사용 범위와 출처 |
| --- | --- |
| [ShizuCallRecorder · kitsumed](https://github.com/kitsumed/ShizuCallRecorder) | 비루팅 통화 녹음 방식의 참고 프로젝트. 현재 직접 코드 이식 기록은 확인되지 않아 코드 포크로 표기하지 않습니다. 원본은 GPL-3.0 및 Section 7 추가 조건을 명시합니다. |
| [Pixel IMS · kyujin-cho](https://github.com/kyujin-cho/pixel-volte-patch/tree/1.3.2) | 1.3.2의 instrumentation·권한 위임·CarrierConfig broker 일부 이식. GPL-3.0 전문과 변경 고지를 포함합니다. |
| [Shizuku API · RikkaApps](https://github.com/RikkaApps/Shizuku-API) | 외부 Shizuku의 shell 권한을 사용하는 연결 API. MIT 라이선스. |

[출처·사용 범위와 라이선스 확인](docs/ATTRIBUTION.md)

**현재 배포 버전: 0.11.46 · Android 12(API 31) 이상 · 패키지: `kr.smartdialer.app`**

**라이선스: [GNU GPL v3.0 (GPL-3.0-only)](LICENSE)**

[APK 다운로드 · 최신 릴리즈](https://github.com/realjuk-ui/SmartDialer/releases/latest)

## 주요 기능

| 기능 | 내용 |
| --- | --- |
| 전화·연락처 | 다이얼러, 최근 통화, 초성 검색, 연락처 카드, 즐겨찾기와 단축번호 |
| 수신 화면 | 앱 사용 중에는 전체화면, 다른 앱 사용 중에는 팝업, 잠금·화면 꺼짐에서는 전체화면 |
| 음성·영상통화 | Android Telecom 기반 통화 화면, 영상 화면 회전과 카메라 제어 |
| 녹음 관리 | 통화 녹음, 파일 가져오기, 검색·정렬, 개별·선택 관리 |
| 음성 전사 | Whisper small 및 기기에서 지원하는 Google 전사 엔진 선택 |
| 대화 요약 | 기기 내 요약 엔진 및 사용자 계정으로 연결하는 ChatGPT 요약 |
| IMS 설정 | SIM별 VoLTE·영상통화 설정, User Agent, 접고 펼치는 Expert Mode와 오버라이드 목록 |
| Shizuku 연동 | 외부 Shizuku 연결, 지원 관리자와의 시작·종료 자동화, 디버깅 제어 위젯 |

기능 가용성은 Android 버전, 기기, 통신사, 권한, 외부 관리자와 모델 지원 상태에 따라 달라집니다. IMS 설정 저장이 통신사 등록이나 실제 영상통화 성공을 보장하지는 않습니다.

## 설치

1. 이 저장소의 **Releases**에서 `SmartDialer-0.11.46-release.apk`를 내려받아 설치합니다.
2. 기본 전화 앱으로 Smart Dialer를 선택하고 사용할 기능의 권한을 허용합니다.
3. 녹음·IMS 기능을 사용하려면 앱에서 외부 Shizuku 연결과 필요한 권한을 준비합니다.
4. 전사·요약은 설정에서 원하는 엔진을 준비하고 실행 테스트를 통과한 뒤 선택합니다.

같은 서명의 기존 설치본은 업데이트 설치할 수 있습니다. 직접 빌드한 디버그 APK는 배포 APK와 서명이 다릅니다.

## 최근 변경사항

- **0.11.46:** 전체 수신 화면 위에 같은 전화의 상단 팝업이 겹치던 현상을 방지했습니다. 다른 앱 사용 중에는 기존 팝업을 유지합니다.
- **0.11.45:** Smart Dialer의 메인·설정 화면을 보고 있을 때 수신 전체화면을 바로 열도록 했습니다.
- **0.11.44:** 부재중 통화의 Shizuku 준비 실패가 다음 통화의 준비를 막지 않도록 개선하고, 연결 대기에 시간 제한과 재연결 처리를 추가했습니다.
- **0.11.43:** 잠금 상태에서 음성통화에 응답한 뒤 이름·번호가 함께 사라지던 경로를 수정했습니다.

[변경 이력](CHANGELOG.md) · [사용 안내](docs/USER_GUIDE.md) · [빌드 방법](docs/BUILDING.md) · [검증 범위](docs/VERIFICATION.md) · [데이터 처리](docs/DATA_HANDLING.md)

## 수신 화면 예시

가상 번호를 사용하는 전용 에뮬레이터의 화면입니다.

| 앱 사용 중: 전체 수신 화면 | 다른 앱 사용 중: 수신 팝업 |
| --- | --- |
| ![상단 팝업이 겹치지 않는 전체 수신 화면](docs/images/incoming-fullscreen.png) | ![다른 앱 위의 수신 팝업](docs/images/incoming-popup.png) |

## 개발

Kotlin·Jetpack Compose 기반이며 `app`, `core`, `data`, `platform`, `localai` 모듈로 구성됩니다. 네이티브 전사·요약에 필요한 whisper.cpp와 llama.cpp 소스 및 관련 고지를 포함합니다. 사용자가 다운로드하는 대형 추론 모델 가중치는 포함하지 않습니다. 벤더 소스에는 토크나이저 검사용 어휘 GGUF가 포함될 수 있습니다.

Smart Dialer는 [GNU GPL v3.0 (GPL-3.0-only)](LICENSE)으로 배포합니다. 이 표기는 0.11.46의 Smart Dialer 자체 코드와 변경분에도 적용합니다. 제3자 코드의 저작권·라이선스 고지는 유지하며, 별도로 다운로드하는 모델의 이용 조건을 변경하지 않습니다. 자세한 출처는 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)와 [licenses](licenses/)를 확인하세요.
