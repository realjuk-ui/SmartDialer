# Smart Dialer 0.11.46

전체 수신 화면 위에 같은 전화의 상단 팝업이 겹치지 않도록 수정했습니다. 다른 앱을 사용하는 동안에는 기존 수신 팝업을 유지합니다.

## 0.11.43 이후 주요 변경

- 부재중 통화의 Shizuku 준비 실패 이후 새 통화의 준비가 다시 진행될 수 있도록 개선했습니다.
- 권한 서비스의 연결 대기에 시간 제한과 재연결 처리를 추가했습니다.
- Smart Dialer 메인·설정 사용 중 수신하면 전체 수신 화면으로 바로 전환합니다.
- 전체 수신 화면이 표시될 때 상단 팝업의 중복 표시를 방지합니다.

## 다운로드

- `SmartDialer-0.11.46-release.apk` — Android 12 이상, versionCode 79
- `SmartDialer-0.11.46-source-r2.zip` — GPL-3.0 LICENSE와 출처 고지를 보완한 권장 소스 묶음
- `SmartDialer-0.11.46-source.zip` — 최초 게시한 소스 묶음 보관본
- `LICENSE.txt` — GNU GPL v3.0 전문
- `SHA256SUMS.txt` — 배포 파일의 SHA-256

같은 서명의 기존 설치본은 업데이트 설치할 수 있습니다. 자체 빌드 APK는 서명이 다릅니다.

앱 단위 검사 58개, 릴리즈 빌드, 린트, 서명·정렬 검사를 통과했습니다. 전용 에뮬레이터에서 네 가지 수신 화면 상태를 확인했고 Pixel에 업데이트 설치했습니다. Pixel 실통화 수신과 실제 부재중 통화 이후 녹음의 연속 검증은 아직 수행하지 않았습니다.

소스에 제3자 라이선스와 고지를 포함합니다. IMS 설정과 녹음의 실제 가용성은 기기·통신사·권한 조건에 따라 다릅니다.

## 라이선스·출처 고지 보완 — 2026-12-18

Smart Dialer의 자체 코드와 변경분을 GNU GPL v3.0 (GPL-3.0-only)으로 배포합니다. [LICENSE](https://github.com/realjuk-ui/SmartDialer/blob/main/LICENSE) 및 [코드 출처](https://github.com/realjuk-ui/SmartDialer/blob/main/docs/ATTRIBUTION.md)를 확인하세요. 녹음 방식의 참고 프로젝트는 ShizuCallRecorder이며, Pixel IMS 1.3.2의 권한 위임·IMS broker 코드를 일부 이식했습니다.

`source-r2.zip`은 이 고지와 공개 문서를 보완한 소스입니다. 앱 동작 코드, 기존 0.11.46 태그와 APK는 변경하지 않았으며 새로 빌드하거나 실통화를 재검증하지 않았습니다. 최초 소스 ZIP도 보관하고 체크섬 목록에 구분해 제공합니다.
