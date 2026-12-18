# Third-party dependencies

Smart Dialer-specific code and modifications, including version 0.11.46, are distributed under GNU GPL v3.0 only (`GPL-3.0-only`), as authorized by the project owner on 2026-12-18. See the root `LICENSE` and `licenses/SmartDialer-NOTICE.md`. This declaration preserves the original copyright and license notices of the third-party components below and does not relicense separately downloaded model weights.

## Prominent project attribution

- **ShizuCallRecorder** by kitsumed: https://github.com/kitsumed/ShizuCallRecorder — reference project for the non-root, Shizuku/shell-based call-recording approach. No direct source import has been established from the current Smart Dialer tree and retained notices. The reviewed upstream revision `5753bdb7183f885d1d8ee2e4998e45325ea627a0` declares GPL-3.0 with additional Section 7 terms in its LICENSE; do not confuse the reference relationship with a confirmed code fork or with the MIT-licensed Shizuku API.
- **Pixel IMS** by kyujin-cho: https://github.com/kyujin-cho/pixel-volte-patch/tree/1.3.2 — actual adaptation of the instrumentation and CarrierConfig permission/broker flow, commit `0b4b5fef31e4e4904eece60bdb360ea3111ac3aa`. The full GPL-3.0 text and modification notice are retained in `licenses/PixelIMS-GPL-3.0.txt` and `licenses/PixelIMS-NOTICE.md`.

See the public documentation's `docs/ATTRIBUTION.md` for the reviewed scope and upstream links. Reference acknowledgments do not replace the license obligations of imported code.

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
