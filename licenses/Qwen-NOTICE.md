# llama.cpp / Qwen local summary engine

llama.cpp v1.1.0, upstream release target 074f1f3f730c1d17f34645d62c1859c74bedbdd8.
Source: https://github.com/ggml-org/llama.cpp/tree/v1.1.0
MIT license: Llama-MIT.txt and upstream licenses/ directory in vendored source.
Integration changes are outside upstream source: localai/src/main/cpp/qwen_jni.cpp and CMakeLists.txt.

Qwen3-4B-Instruct-2507, Apache-2.0: Qwen-Apache-2.0.txt.
Original model: https://huggingface.co/Qwen/Qwen3-4B-Instruct-2507
Quantized model: bartowski/Qwen_Qwen3-4B-Instruct-2507-GGUF, revision ae44f08e1392f39c0e474af10c3ff8355c8b6688.
Q4_K_M GGUF, 2497280736 bytes, SHA-256 2fde00ce69dd4899c70d020845e2638353015bba0fdf161b3eb965f2bca4464e.
Weights are excluded from APK/source ZIP. Download is explicitly requested in app settings and verified before use.
