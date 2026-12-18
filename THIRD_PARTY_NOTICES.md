# Third-party dependencies

The application uses the following libraries through their published artifacts. Their license notices remain applicable to redistributed binaries and source.

| Library | Source / license |
|---|---|
| AndroidX / Jetpack | https://android.googlesource.com/platform/frameworks/support/ — Apache-2.0 |
| Kotlin / kotlinx.coroutines | https://github.com/JetBrains/kotlin — Apache-2.0 |
| Shizuku API | https://github.com/RikkaApps/Shizuku-API — MIT |
| SQLCipher Android 4.10.0 | https://github.com/sqlcipher/sqlcipher-android — upstream SQLCipher license |
| ML Kit GenAI | https://developers.google.com/ml-kit/terms — Google SDK terms; no model weights are bundled by this project |
| whisper.cpp / ggml 1.9.6 | https://github.com/ggml-org/whisper.cpp/tree/v1.9.6 — MIT, pinned native source and complete notice in `licenses/` |
| llama.cpp v1.1.0 | https://github.com/ggml-org/llama.cpp/tree/v1.1.0 — MIT; pinned source in `localai`, complete notices in `licenses/` and vendored source |
| Qwen3-4B-Instruct-2507 Q4_K_M | https://huggingface.co/Qwen/Qwen3-4B-Instruct-2507 — Apache-2.0; quantization from bartowski; weights downloaded only on request, excluded from APK/source ZIP. See `licenses/Qwen-NOTICE.md` |
| Whisper small Q5_1 | https://huggingface.co/ggerganov/whisper.cpp — MIT; downloaded by the user, SHA-256 verified; weights excluded from APK/source ZIP |
| Pixel IMS 1.3.2 broker adaptation | https://github.com/kyujin-cho/pixel-volte-patch/tree/1.3.2 — GPL-3.0; complete license and modifications in `licenses/` and APK assets |
| HiddenApiBypass 6.1 | https://github.com/LSPosed/AndroidHiddenApiBypass — Apache-2.0 |

The embedded ADB/server implementation and its crypto dependencies were removed in 0.9.6. External Shizuku/Next API connectivity and its allowlisted UserService are retained. Starting with 0.9.1, the IMS instrumentation broker is adapted from Pixel IMS 1.3.2; attribution, complete GPL text and modification details are provided in `licenses/`. Carrier settings continue to use Android platform APIs and do not assert successful carrier registration.

## 0.11.0 요약 엔진

ML Kit Summarization API 1.0.0-beta1을 추가했다. HyperCLOVA X SEED와 EXAONE 가중치는 APK에 포함하지 않고 원본 모델 이용 조건을 표시한 후 사용자가 요청할 때만 다운로드한다.

- HyperCLOVA X SEED: https://huggingface.co/naver-hyperclovax/HyperCLOVAX-SEED-Text-Instruct-1.5B/blob/main/LICENSE · kexplo 커뮤니티 GGUF 변환본의 고정 버전과 해시는 docs/AI_MODELS.md 참조.
- EXAONE AI Model License Agreement 1.2 NC: licenses/EXAONE-4.0-LICENSE.txt · https://huggingface.co/LGAI-EXAONE/EXAONE-4.0-1.2B-GGUF/blob/162446400ea4596377a3ce1d3ddffa32971af0a6/LICENSE
