#include <jni.h>
#include <atomic>
#include <climits>
#include <cstdint>
#include <fcntl.h>
#include <sstream>
#include <string>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include "whisper.h"

struct Session { std::atomic_bool cancelled{false}; };
static bool aborted(void * p) { return static_cast<Session *>(p)->cancelled.load(); }
static std::string path(JNIEnv * env, jstring value) {
    const char * raw = env->GetStringUTFChars(value, nullptr);
    std::string result(raw); env->ReleaseStringUTFChars(value, raw); return result;
}
static std::string quoted(const char * raw) {
    std::ostringstream out; out << '"';
    for (const unsigned char c : std::string(raw)) {
        if (c == '"' || c == '\\') out << '\\' << c;
        else if (c < 32) { const char * hex = "0123456789abcdef"; out << "\\u00" << hex[c >> 4] << hex[c & 15]; }
        else out << c;
    }
    out << '"'; return out.str();
}
static jstring string(JNIEnv * env, const std::string & value) {
    jbyteArray bytes = env->NewByteArray(static_cast<jsize>(value.size()));
    env->SetByteArrayRegion(bytes, 0, value.size(), reinterpret_cast<const jbyte *>(value.data()));
    jclass cls = env->FindClass("java/lang/String");
    jmethodID ctor = env->GetMethodID(cls, "<init>", "([BLjava/lang/String;)V");
    jstring utf8 = env->NewStringUTF("UTF-8");
    auto result = static_cast<jstring>(env->NewObject(cls, ctor, bytes, utf8));
    env->DeleteLocalRef(bytes); env->DeleteLocalRef(utf8); env->DeleteLocalRef(cls); return result;
}
extern "C" JNIEXPORT jlong JNICALL Java_kr_smartdialer_platform_ai_WhisperNative_create(JNIEnv *, jobject) {
    return reinterpret_cast<jlong>(new Session());
}
extern "C" JNIEXPORT void JNICALL Java_kr_smartdialer_platform_ai_WhisperNative_cancel(JNIEnv *, jobject, jlong h) {
    reinterpret_cast<Session *>(h)->cancelled.store(true);
}
extern "C" JNIEXPORT void JNICALL Java_kr_smartdialer_platform_ai_WhisperNative_destroy(JNIEnv *, jobject, jlong h) {
    delete reinterpret_cast<Session *>(h);
}
extern "C" JNIEXPORT jstring JNICALL Java_kr_smartdialer_platform_ai_WhisperNative_transcribe(
        JNIEnv * env, jobject, jlong h, jstring model, jstring pcm, jint threads) {
    auto * session = reinterpret_cast<Session *>(h);
    int fd = open(path(env, pcm).c_str(), O_RDONLY);
    struct stat statbuf{};
    if (fd < 0 || fstat(fd, &statbuf) != 0 || statbuf.st_size < 4 || statbuf.st_size % 4 || statbuf.st_size / 4 > INT_MAX) {
        if (fd >= 0) close(fd);
        env->ThrowNew(env->FindClass("java/io/IOException"), "Invalid decoded audio"); return nullptr;
    }
    void * audio = mmap(nullptr, statbuf.st_size, PROT_READ, MAP_PRIVATE, fd, 0); close(fd);
    if (audio == MAP_FAILED) { env->ThrowNew(env->FindClass("java/io/IOException"), "Audio mapping failed"); return nullptr; }
    auto cp = whisper_context_default_params(); cp.use_gpu = false;
    // Suppress native logs: model input and transcript must not enter logcat.
    whisper_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
    auto * ctx = session->cancelled.load() ? nullptr : whisper_init_from_file_with_params(path(env, model).c_str(), cp);
    int status = -1;
    std::ostringstream out; out << '[';
    if (ctx && !session->cancelled.load()) {
        auto params = whisper_full_default_params(WHISPER_SAMPLING_BEAM_SEARCH);
        params.n_threads = threads; params.language = "ko"; params.translate = false;
        params.print_progress = false; params.print_realtime = false; params.print_timestamps = false;
        params.print_special = false; params.suppress_nst = true; params.no_context = true;
        params.beam_search.beam_size = 5;
        params.abort_callback = aborted; params.abort_callback_user_data = session;
        params.encoder_begin_callback = [](whisper_context *, whisper_state *, void * p) { return !aborted(p); };
        params.encoder_begin_callback_user_data = session;
        status = whisper_full(ctx, params, static_cast<const float *>(audio), statbuf.st_size / 4);
        bool first = true;
        if (status == 0 && !session->cancelled.load()) for (int i = 0; i < whisper_full_n_segments(ctx); ++i) {
            if (!first) out << ','; first = false;
            out << "{\"text\":" << quoted(whisper_full_get_segment_text(ctx, i))
                << ",\"start\":" << whisper_full_get_segment_t0(ctx, i) * 10
                << ",\"end\":" << whisper_full_get_segment_t1(ctx, i) * 10 << '}';
        }
    }
    out << ']';
    if (ctx) whisper_free(ctx);
    munmap(audio, statbuf.st_size);
    if (session->cancelled.load() || status != 0) {
        env->ThrowNew(env->FindClass("java/io/IOException"), "Whisper interrupted or failed"); return nullptr;
    }
    return string(env, out.str());
}
