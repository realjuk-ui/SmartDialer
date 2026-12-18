# 소스에서 빌드

## 환경

- JDK 17 이상
- Android SDK Platform 36
- Android NDK `28.2.13676358`
- CMake `3.31.6`
- Gradle Wrapper 사용

Android SDK 경로는 개인 환경의 `local.properties` 또는 `ANDROID_HOME`으로 지정합니다. 첫 빌드에는 Gradle·의존성 다운로드를 위한 네트워크가 필요합니다.

```powershell
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$env:ANDROID_HOME = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
.\gradlew.bat :app:assembleDebug
```

디버그 APK는 `app/build/outputs/apk/debug/`에 생성됩니다. 배포 APK와 서명이 달라 배포 설치본 위에 그대로 업데이트할 수 없습니다.

## 검사

```powershell
.\gradlew.bat :core:test :app:testReleaseUnitTest :app:lintRelease
```

에뮬레이터 결과와 실제 통신망·단말 동작을 구분해서 확인합니다. 이번 공개용 문서·소스 패키징 작업에서 빌드와 실통화 검사를 새로 실행한 것은 아닙니다. 기존 0.11.46 검사 범위는 [검증 기록](VERIFICATION.md)을 참고하세요.

## 릴리즈 서명

서명키와 암호는 공개 소스에 포함하지 않습니다. 자체 릴리즈 빌드를 하려면 자신의 키를 준비하고 다음 로컬 파일을 구성합니다.

- `.local/release/smartdialer-release.jks` — PKCS12 형식의 자체 서명키
- `.local/release/signing.properties` — `storePassword`, `keyAlias`, `keyPassword`

```powershell
.\gradlew.bat :app:assembleRelease
```

이 키로 생성한 APK는 공식 배포본과 서명이 달라 별도로 취급해야 합니다. 서명키·설정 파일은 Git에 추가하지 않습니다.

## 모듈

| 디렉터리 | 역할 |
| --- | --- |
| `app` | Compose 화면, Telecom 서비스, 앱 설정과 작업 연결 |
| `core` | 모델, 자동화 상태와 주요 정책 |
| `data` | 데이터 저장과 작업 처리 |
| `platform` | Android 권한·연락처·통화·Shizuku·전사 연결 |
| `localai` | llama.cpp 기반 로컬 요약 연결 |
| `licenses` | 제3자 라이선스와 변경 고지 |
