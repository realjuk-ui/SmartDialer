# Whisper / ggml

Native source: https://github.com/ggml-org/whisper.cpp
Pinned release: v1.9.6, commit 00c1630c14fc8fc187aa4c5ae3975d81ac2e6517.
The include, src, ggml and cmake directories and build metadata are included in platform/src/main/cpp/vendor/whisper. Upstream code is unmodified. Smart Dialer adds a separate CPU-only JNI wrapper with cooperative cancellation, private PCM mapping and transcript log suppression. Upstream optional tools and examples are not shipped.

The MIT license is reproduced in Whisper-MIT.txt and in the vendor directory. This notice and the license are included in APK assets.

User-downloaded multilingual Whisper small Q5_1 model:
https://huggingface.co/ggerganov/whisper.cpp/blob/0b364b566045a405be7225ee1e415a073e04da77/ggml-small-q5_1.bin
190085487 bytes; SHA256 ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb.
Converted OpenAI Whisper weights, MIT: https://github.com/openai/whisper/blob/main/LICENSE
Weights are not included in the APK or source archive. Audio is never sent to the model download server.
