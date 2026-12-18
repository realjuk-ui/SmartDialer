#include <jni.h>
#include "llama.h"
#include <atomic>
#include <mutex>
#include <memory>
#include <unordered_map>
#include <vector>
#include <string>
#include <stdexcept>
#include <algorithm>
struct State { std::atomic<bool> stop{false}; };
static std::mutex lock;
static std::unordered_map<jlong,std::shared_ptr<State>> states;
static std::atomic<jlong> ids{1};
static std::once_flag backend;
static std::shared_ptr<State> state(jlong id) { std::lock_guard<std::mutex> guard(lock); auto it=states.find(id); if(it==states.end()) throw std::runtime_error("LOCAL_AI_HANDLE_CLOSED"); return it->second; }
static bool abort_run(void * data) { return static_cast<State*>(data)->stop.load(); }
static bool progress(float,void *data) { return !abort_run(data); }
static std::string bytes(JNIEnv *env,jbyteArray value) { jsize n=env->GetArrayLength(value); std::string s(n,'\0'); env->GetByteArrayRegion(value,0,n,reinterpret_cast<jbyte*>(s.data())); return s; }
extern "C" JNIEXPORT jlong JNICALL Java_kr_smartdialer_localai_LocalSummaryNative_create(JNIEnv*,jobject) { auto id=ids++; std::lock_guard<std::mutex> guard(lock); states[id]=std::make_shared<State>(); return id; }
extern "C" JNIEXPORT void JNICALL Java_kr_smartdialer_localai_LocalSummaryNative_cancel(JNIEnv*,jobject,jlong id) { try {state(id)->stop=true;} catch(...){} }
extern "C" JNIEXPORT void JNICALL Java_kr_smartdialer_localai_LocalSummaryNative_destroy(JNIEnv*,jobject,jlong id) { std::lock_guard<std::mutex> guard(lock); states.erase(id); }
extern "C" JNIEXPORT jbyteArray JNICALL Java_kr_smartdialer_localai_LocalSummaryNative_generate(JNIEnv *env,jobject,jlong id,jstring path,jbyteArray system,jbyteArray user,jint max_out) {
    try {
        auto run=state(id);
        std::call_once(backend,[]{ llama_log_set([](ggml_log_level,const char*,void*){},nullptr); llama_backend_init(); });
        const char *p=env->GetStringUTFChars(path,nullptr); std::string file(p); env->ReleaseStringUTFChars(path,p);
        auto mp=llama_model_default_params(); mp.n_gpu_layers=0; mp.progress_callback=progress; mp.progress_callback_user_data=run.get();
        std::unique_ptr<llama_model,decltype(&llama_model_free)> model(llama_model_load_from_file(file.c_str(),mp),llama_model_free);
        if(!model) throw std::runtime_error(run->stop?"LOCAL_AI_CANCELLED":"LOCAL_AI_MODEL_LOAD_FAILED");
        std::string sys=bytes(env,system), usr=bytes(env,user);
        llama_chat_message chat[2]={{"system",sys.c_str()},{"user",usr.c_str()}};
        char architecture[64] = {};
        llama_model_meta_val_str(model.get(), "general.architecture", architecture, sizeof(architecture));
        const bool exaone = std::string(architecture) == "exaone4";
        std::string prompt;
        if (exaone) {
            // EXAONE 4 official chat_template.jinja: user end-of-turn and explicit
            // non-reasoning assistant prefix. The builtin legacy renderer omits both.
            prompt = "[|system|]\n" + sys + "[|endofturn|]\n[|user|]\n" + usr +
                "[|endofturn|]\n[|assistant|]\n<think>\n\n</think>\n\n";
        } else {
            const char * tmpl = llama_model_chat_template(model.get(), nullptr);
            if(!tmpl) throw std::runtime_error("MODEL_CHAT_TEMPLATE_MISSING");
            int length=llama_chat_apply_template(tmpl,chat,2,true,nullptr,0);
            if(length<=0) throw std::runtime_error("LOCAL_AI_TEMPLATE_FAILED");
            std::vector<char> formatted(length+1);
            if(llama_chat_apply_template(tmpl,chat,2,true,formatted.data(),formatted.size()) != length)
                throw std::runtime_error("LOCAL_AI_TEMPLATE_FAILED");
            prompt.assign(formatted.data(),length);
        }
        auto vocab=llama_model_get_vocab(model.get());
        int n=-llama_tokenize(vocab,prompt.data(),prompt.size(),nullptr,0,true,true);
        const int output=std::clamp((int)max_out,256,1600);
        if(n<=0 || n+output+8>8192) throw std::runtime_error("LOCAL_AI_INPUT_TOO_LONG");
        std::vector<llama_token> tokens(n); if(llama_tokenize(vocab,prompt.data(),prompt.size(),tokens.data(),n,true,true)<0) throw std::runtime_error("LOCAL_AI_TOKENIZE_FAILED");
        auto cp=llama_context_default_params(); cp.n_ctx=8192; cp.n_batch=256; cp.n_ubatch=128; cp.n_threads=4; cp.n_threads_batch=4; cp.no_perf=true;
        std::unique_ptr<llama_context,decltype(&llama_free)> ctx(llama_init_from_model(model.get(),cp),llama_free);
        if(!ctx) throw std::runtime_error("LOCAL_AI_CONTEXT_FAILED");
        llama_set_abort_callback(ctx.get(),abort_run,run.get());
        auto sp=llama_sampler_chain_default_params(); sp.no_perf=true;
        std::unique_ptr<llama_sampler,decltype(&llama_sampler_free)> sampler(llama_sampler_chain_init(sp),llama_sampler_free);
        llama_sampler_chain_add(sampler.get(),llama_sampler_init_penalties(llama_vocab_n_tokens(vocab),64,1.1f,0.0f,0.0f));
        if(exaone) {
            llama_sampler_chain_add(sampler.get(),llama_sampler_init_greedy());
        } else {
            llama_sampler_chain_add(sampler.get(),llama_sampler_init_top_k(40));
            llama_sampler_chain_add(sampler.get(),llama_sampler_init_top_p(0.95f,1));
            llama_sampler_chain_add(sampler.get(),llama_sampler_init_temp(0.15f));
            llama_sampler_chain_add(sampler.get(),llama_sampler_init_dist(42));
        }
        std::unique_ptr<llama_batch_ext,decltype(&llama_batch_ext_free)> batch(llama_batch_ext_init(ctx.get()),llama_batch_ext_free);
        if(!batch) throw std::runtime_error("LOCAL_AI_BATCH_FAILED");
        auto decode=[&](const llama_token * values,int count,int pos) {
            llama_batch_ext_clear(batch.get());
            for(int i=0;i<count;i++){ int idx=llama_batch_ext_add_token(batch.get(),0,values[i]); llama_pos at=pos+i; llama_batch_ext_set_pos(batch.get(),idx,&at); }
            llama_batch_ext_set_output_logits(batch.get(),count-1,true);
            if(run->stop || llama_process(ctx.get(),LLAMA_PROCESS_TYPE_DECODE,batch.get())!=0) throw std::runtime_error(run->stop?"LOCAL_AI_CANCELLED":"LOCAL_AI_DECODE_FAILED");
        };
        for(int pos=0;pos<n;pos+=256) decode(tokens.data()+pos,std::min(256,n-pos),pos);
        std::string result;
        for(int i=0;i<output;i++) {
            if(run->stop) throw std::runtime_error("LOCAL_AI_CANCELLED");
            llama_token token=llama_sampler_sample(sampler.get(),ctx.get(),-1);
            if(llama_vocab_is_eog(vocab,token)) { auto out=env->NewByteArray(result.size()); env->SetByteArrayRegion(out,0,result.size(),reinterpret_cast<const jbyte*>(result.data())); return out; }
            std::vector<char> piece(256); int count=llama_token_to_piece(vocab,token,piece.data(),piece.size(),0,false);
            if(count<0){piece.resize(-count);count=llama_token_to_piece(vocab,token,piece.data(),piece.size(),0,false);}
            if(count<0) throw std::runtime_error("LOCAL_AI_TEXT_FAILED");
            result.append(piece.data(),count); decode(&token,1,n+i);
        }
        throw std::runtime_error("LOCAL_AI_OUTPUT_TRUNCATED");
    } catch(const std::exception &error) { env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),error.what()); return nullptr; }
}

extern "C" JNIEXPORT jstring JNICALL Java_kr_smartdialer_localai_LocalSummaryNative_runtimeInfo(JNIEnv *env,jobject) {
    std::call_once(backend,[]{llama_log_set([](ggml_log_level,const char*,void*){},nullptr);llama_backend_init();});
    return env->NewStringUTF("llama.cpp v1.1.0 CPU runtime ready");
}
