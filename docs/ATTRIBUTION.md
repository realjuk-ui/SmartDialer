# 참고 프로젝트와 코드 출처

확인일: 2026-12-18. 기능 참고, 직접 이식한 코드, 연결 API를 구분해 표시합니다.

## Smart Dialer의 배포 라이선스

Smart Dialer는 [GNU GPL v3.0 (GPL-3.0-only)](../LICENSE)으로 배포합니다. 0.11.46의 자체 코드와 수정분도 포함하며 원본·제3자 저작권 및 라이선스 고지는 그대로 유지합니다. 이 선언은 별도 모델 가중치나 제3자 소프트웨어의 이용 조건을 바꾸지 않습니다. 프로젝트 고지는 [SmartDialer-NOTICE.md](../licenses/SmartDialer-NOTICE.md)를 확인하세요.

## ShizuCallRecorder

- 원본: [kitsumed/ShizuCallRecorder](https://github.com/kitsumed/ShizuCallRecorder)
- 역할: Shizuku의 shell 권한을 활용한 비루팅 통화 녹음 방식의 참고 프로젝트.
- [확인한 라이선스 원문](https://github.com/kitsumed/ShizuCallRecorder/blob/5753bdb7183f885d1d8ee2e4998e45325ea627a0/LICENSE): GPL-3.0 전문 및 Section 7 추가 조건.

현재 Smart Dialer의 녹음은 `platform`의 `DebugUserService`에서 shell context의 `MediaRecorder`와 `VOICE_CALL`을 사용합니다. 확인한 원본의 `AudioRecordCapture` 구현은 `AudioRecord` 기반입니다. 현재 소스와 보관 고지에서는 ShizuCallRecorder 코드의 직접 이식 기록을 확인하지 못했습니다. 이 관찰만으로 과거 모든 코드의 유래를 확정한 것은 아닙니다.

원본의 현재 추가 조건은 상표·브랜드 사용, 수정판의 이름과 패키지 구분, 수정판임을 알리는 표시, 앱 내 출처·원본 저장소 링크 등을 다룹니다. 실제 코드를 이식·배포할 때에는 사용한 버전의 원문과 추가 조건을 함께 확인해야 합니다. 기술 방식의 참고를 코드 복제나 원본의 전체 기능 지원과 동일하게 설명하지 않습니다.

## Pixel IMS

- 원본: [kyujin-cho/pixel-volte-patch](https://github.com/kyujin-cho/pixel-volte-patch)
- 사용 버전: `1.3.2`, commit `0b4b5fef31e4e4904eece60bdb360ea3111ac3aa`.
- 라이선스: [GPL-3.0 원문](https://github.com/kyujin-cho/pixel-volte-patch/blob/0b4b5fef31e4e4904eece60bdb360ea3111ac3aa/LICENSE). 저장소의 [라이선스 전문](../licenses/PixelIMS-GPL-3.0.txt)과 줄바꿈을 정규화해 대조했으며 일치합니다.
- 상세 변경 고지: [PixelIMS-NOTICE.md](../licenses/PixelIMS-NOTICE.md).

직접 이식·수정한 경로:

- `app/src/main/kotlin/kr/smartdialer/app/ims/PixelImsBrokerInstrumentation.kt`
- `platform/src/main/kotlin/kr/smartdialer/platform/shizuku/ImsConfigBroker.kt`

앱 패키지·클래스, 제한된 권한 위임, 허용 설정 키, 비영구 오버라이드, 결과 콜백·시간 제한·권한 회수 등을 Smart Dialer에 맞게 변경했습니다. 원본의 앱 전체를 그대로 이식한 것은 아니며 원본 저작권과 라이선스 고지를 유지합니다.

GPL-3.0은 수정된 결합 저작물의 배포 조건과 대응 소스 제공 등을 규정하므로, 원본 링크를 붙이는 것만으로 모든 배포 조건이 충족되는 것은 아닙니다. 자세한 조건은 포함된 전문의 4·5·6절을 확인하세요.

## Shizuku API와 기타 구성 요소

[Shizuku API](https://github.com/RikkaApps/Shizuku-API)는 MIT 라이선스의 연결 API입니다. ShizuCallRecorder의 라이선스와 별개입니다. 설치된 Shizuku 관리자와의 통신, 관리자 프로그램 자체의 재배포, 녹음 참고 프로젝트의 코드를 구분합니다.

다른 라이브러리·모델의 조건은 [제3자 고지](../THIRD_PARTY_NOTICES.md) 및 [licenses](../licenses/)를 따릅니다. 특히 별도 다운로드하는 모델의 이용 조건을 앱 코드의 라이선스로 대체하지 않습니다. 이 문서는 두 프로젝트의 출처와 확인 결과를 기록하며 전체 의존성의 법적 호환성 심사를 완료했다는 선언은 아닙니다.
