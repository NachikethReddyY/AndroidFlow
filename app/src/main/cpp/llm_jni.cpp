// JNI bridge: llama.cpp -> app.androidflow.engine.LlamaModel.
// One LlamaModel owns one llama_model + llama_context; Kotlin serialises calls per model.
#include <jni.h>

#include <algorithm>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <stdexcept>
#include <string>
#include <vector>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, "AndroidFlowLLM", __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) do { std::fprintf(stderr, "[llm] " __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#endif

namespace {

// llama.cpp is very chatty at INFO/DEBUG; keep warnings and errors only.
void quiet_log(ggml_log_level level, const char * text, void *) {
    if (level < GGML_LOG_LEVEL_WARN || level == GGML_LOG_LEVEL_CONT) return;
#ifdef __ANDROID__
    __android_log_print(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "llama.cpp", "%s", text);
#else
    std::fputs(text, stderr);
#endif
}

struct Engine {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    int n_ctx = 0;
};

void throw_java(JNIEnv * env, const std::string & msg) {
    if (env->ExceptionCheck()) return;
    jclass cls = env->FindClass("java/lang/RuntimeException");
    if (cls) env->ThrowNew(cls, msg.c_str());
}

std::string to_std(JNIEnv * env, jstring s) {
    if (!s) return {};
    // Java strings are modified UTF-8; go through UTF-16 -> UTF-8 ourselves so supplementary
    // characters (emoji) become proper 4-byte sequences rather than CESU-8 surrogate pairs.
    const jsize len = env->GetStringLength(s);
    const jchar * chars = env->GetStringChars(s, nullptr);
    std::string out;
    out.reserve(len);
    for (jsize i = 0; i < len; i++) {
        uint32_t c = chars[i];
        if (c >= 0xD800 && c < 0xDC00 && i + 1 < len && chars[i + 1] >= 0xDC00 && chars[i + 1] < 0xE000) {
            c = 0x10000 + ((c - 0xD800) << 10) + (chars[i + 1] - 0xDC00);
            i++;
        }
        if (c < 0x80) out += (char) c;
        else if (c < 0x800) { out += (char) (0xC0 | (c >> 6)); out += (char) (0x80 | (c & 0x3F)); }
        else if (c < 0x10000) { out += (char) (0xE0 | (c >> 12)); out += (char) (0x80 | ((c >> 6) & 0x3F)); out += (char) (0x80 | (c & 0x3F)); }
        else { out += (char) (0xF0 | (c >> 18)); out += (char) (0x80 | ((c >> 12) & 0x3F)); out += (char) (0x80 | ((c >> 6) & 0x3F)); out += (char) (0x80 | (c & 0x3F)); }
    }
    env->ReleaseStringChars(s, chars);
    return out;
}

jstring to_jstring(JNIEnv * env, const std::string & utf8) {
    // Decode UTF-8 to UTF-16 manually (NewStringUTF wants modified UTF-8 and rejects 4-byte forms).
    std::vector<jchar> u16;
    u16.reserve(utf8.size());
    const unsigned char * p = (const unsigned char *) utf8.data();
    const size_t n = utf8.size();
    size_t i = 0;
    while (i < n) {
        uint32_t c = p[i];
        int extra = 0;
        if (c < 0x80) extra = 0;
        else if ((c & 0xE0) == 0xC0) { c &= 0x1F; extra = 1; }
        else if ((c & 0xF0) == 0xE0) { c &= 0x0F; extra = 2; }
        else if ((c & 0xF8) == 0xF0) { c &= 0x07; extra = 3; }
        else { u16.push_back(0xFFFD); i++; continue; }
        bool ok = true;
        for (int k = 1; k <= extra; k++) {
            if (i + k >= n || (p[i + k] & 0xC0) != 0x80) { ok = false; break; }
            c = (c << 6) | (p[i + k] & 0x3F);
        }
        if (!ok) { u16.push_back(0xFFFD); i++; continue; }
        i += extra + 1;
        if (c >= 0x10000) {
            c -= 0x10000;
            u16.push_back((jchar) (0xD800 + (c >> 10)));
            u16.push_back((jchar) (0xDC00 + (c & 0x3FF)));
        } else {
            u16.push_back((jchar) c);
        }
    }
    return env->NewString(u16.data(), (jsize) u16.size());
}

std::vector<std::string> string_array(JNIEnv * env, jobjectArray arr) {
    std::vector<std::string> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring) env->GetObjectArrayElement(arr, i);
        out.push_back(to_std(env, s));
        env->DeleteLocalRef(s);
    }
    return out;
}

// Length of the longest prefix of `s` that doesn't end inside an incomplete UTF-8 sequence.
size_t complete_utf8_len(const std::string & s) {
    const size_t n = s.size();
    size_t back = 0;
    while (back < 4 && back < n) {
        const unsigned char c = (unsigned char) s[n - 1 - back];
        if ((c & 0xC0) == 0x80) { back++; continue; }         // continuation byte
        int need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 1;
        return (size_t) (back + 1) >= (size_t) need ? n : n - 1 - back;
    }
    return n;
}

std::string run_generation(Engine * e, const std::string & prompt, int max_tokens, const std::vector<std::string> & stops) {
    if (max_tokens <= 0) throw std::runtime_error("maxTokens must be positive");

    // Fresh context for every call.
    llama_memory_clear(llama_get_memory(e->ctx), true);

    // Tokenise (special tokens parsed; BOS added only if the model wants one).
    std::vector<llama_token> toks(prompt.size() + 16);
    int32_t n = llama_tokenize(e->vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(), (int32_t) toks.size(), true, true);
    if (n < 0) {
        toks.resize((size_t) -n);
        n = llama_tokenize(e->vocab, prompt.c_str(), (int32_t) prompt.size(), toks.data(), (int32_t) toks.size(), true, true);
    }
    if (n <= 0) throw std::runtime_error("tokenization failed");
    toks.resize((size_t) n);

    if (n + max_tokens > e->n_ctx) {
        throw std::runtime_error("prompt too long: " + std::to_string(n) + " tokens + " + std::to_string(max_tokens) +
                                 " max new tokens exceeds context of " + std::to_string(e->n_ctx));
    }

    // Prompt prefill in chunks of n_batch.
    const int n_batch = (int) llama_n_batch(e->ctx);
    for (int i = 0; i < n; i += n_batch) {
        const int cnt = std::min(n_batch, n - i);
        llama_batch b = llama_batch_get_one(toks.data() + i, cnt);
        if (llama_decode(e->ctx, b) != 0) throw std::runtime_error("llama_decode failed during prompt processing");
    }

    llama_sampler * smpl = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(smpl, llama_sampler_init_greedy());

    size_t max_stop = 0;
    for (const auto & s : stops) max_stop = std::max(max_stop, s.size());

    std::string out;       // everything generated so far (raw bytes)
    size_t emitted_check = 0;
    std::string error;
    char piece[256];
    for (int i = 0; i < max_tokens; i++) {
        llama_token tok = llama_sampler_sample(smpl, e->ctx, -1);
        if (llama_vocab_is_eog(e->vocab, tok)) break;
        int32_t len = llama_token_to_piece(e->vocab, tok, piece, sizeof(piece), 0, false);
        if (len < 0) {
            std::string big((size_t) -len, '\0');
            len = llama_token_to_piece(e->vocab, tok, big.data(), (int32_t) big.size(), 0, false);
            if (len > 0) out.append(big.data(), (size_t) len);
        } else {
            out.append(piece, (size_t) len);
        }

        // Stop string check (only need to look at the new tail).
        bool stopped = false;
        for (const auto & s : stops) {
            if (s.empty()) continue;
            size_t from = emitted_check > s.size() ? emitted_check - s.size() : 0;
            size_t pos = out.find(s, from);
            if (pos != std::string::npos) { out.resize(pos); stopped = true; break; }
        }
        emitted_check = out.size();
        if (stopped) break;

        llama_batch b = llama_batch_get_one(&tok, 1);
        if (llama_decode(e->ctx, b) != 0) { error = "llama_decode failed during generation"; break; }
    }
    llama_sampler_free(smpl);
    if (!error.empty()) throw std::runtime_error(error);

    // Drop a trailing partial multi-byte character (cut off by maxTokens).
    out.resize(complete_utf8_len(out));
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_app_androidflow_engine_LlamaModel_nativeLoad(JNIEnv * env, jclass, jstring jpath, jint n_ctx, jint threads) {
    try {
        static bool inited = false;
        if (!inited) { llama_log_set(quiet_log, nullptr); llama_backend_init(); inited = true; }
        const std::string path = to_std(env, jpath);

        llama_model_params mp = llama_model_default_params();
        mp.load_mode = LLAMA_LOAD_MODE_MMAP;
        mp.n_gpu_layers = 0;
        llama_model * model = llama_model_load_from_file(path.c_str(), mp);
        if (!model) throw std::runtime_error("failed to load model: " + path);

        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = (uint32_t) n_ctx;
        cp.n_batch = 512;
        cp.n_ubatch = 512;
        cp.n_threads = threads;
        cp.n_threads_batch = threads;
        llama_context * ctx = llama_init_from_model(model, cp);
        if (!ctx) {
            llama_model_free(model);
            throw std::runtime_error("failed to create llama context (n_ctx=" + std::to_string(n_ctx) + ")");
        }
        Engine * e = new Engine();
        e->model = model;
        e->ctx = ctx;
        e->vocab = llama_model_get_vocab(model);
        e->n_ctx = (int) llama_n_ctx(ctx);
        LOGI("loaded %s (n_ctx=%d, threads=%d)", path.c_str(), e->n_ctx, (int) threads);
        return (jlong) (intptr_t) e;
    } catch (const std::exception & ex) {
        throw_java(env, ex.what());
    } catch (...) {
        throw_java(env, "unknown native error in nativeLoad");
    }
    return 0;
}

JNIEXPORT jstring JNICALL
Java_app_androidflow_engine_LlamaModel_nativeComplete(JNIEnv * env, jclass, jlong handle, jstring jprompt, jint max_tokens, jobjectArray jstops) {
    try {
        Engine * e = (Engine *) (intptr_t) handle;
        if (!e) throw std::runtime_error("model is closed");
        std::string out = run_generation(e, to_std(env, jprompt), max_tokens, string_array(env, jstops));
        return to_jstring(env, out);
    } catch (const std::exception & ex) {
        throw_java(env, ex.what());
    } catch (...) {
        throw_java(env, "unknown native error in nativeComplete");
    }
    return nullptr;
}

JNIEXPORT jstring JNICALL
Java_app_androidflow_engine_LlamaModel_nativeChat(JNIEnv * env, jclass, jlong handle, jobjectArray jroles, jobjectArray jcontents, jint max_tokens, jobjectArray jstops) {
    try {
        Engine * e = (Engine *) (intptr_t) handle;
        if (!e) throw std::runtime_error("model is closed");
        std::vector<std::string> roles = string_array(env, jroles);
        std::vector<std::string> contents = string_array(env, jcontents);
        if (roles.size() != contents.size() || roles.empty()) throw std::runtime_error("invalid chat messages");

        std::vector<llama_chat_message> msgs;
        size_t chars = 0;
        for (size_t i = 0; i < roles.size(); i++) {
            msgs.push_back({roles[i].c_str(), contents[i].c_str()});
            chars += roles[i].size() + contents[i].size();
        }

        const char * tmpl = llama_model_chat_template(e->model, nullptr);
        std::string tmpl_str = tmpl ? tmpl : "chatml";   // models without a template: ChatML
        std::vector<char> buf(chars * 2 + 1024);
        int32_t n = llama_chat_apply_template(tmpl_str.c_str(), msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        if (n > (int32_t) buf.size()) {
            buf.resize((size_t) n + 1);
            n = llama_chat_apply_template(tmpl_str.c_str(), msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        }
        if (n < 0) throw std::runtime_error("chat template is not supported by llama.cpp");
        std::string prompt(buf.data(), (size_t) n);

        // Qwen3-style templates reason inside <think> unless the assistant turn opens with an empty
        // think block; llama_chat_apply_template can't pass enable_thinking=false, so add it here.
        static const std::string empty_think = "<think>\n\n</think>\n\n";
        if (tmpl_str.find("<think>") != std::string::npos) {
            const bool has = prompt.size() >= empty_think.size() &&
                             prompt.compare(prompt.size() - empty_think.size(), empty_think.size(), empty_think) == 0;
            if (!has) prompt += empty_think;
        }

        std::string out = run_generation(e, prompt, max_tokens, string_array(env, jstops));
        return to_jstring(env, out);
    } catch (const std::exception & ex) {
        throw_java(env, ex.what());
    } catch (...) {
        throw_java(env, "unknown native error in nativeChat");
    }
    return nullptr;
}

JNIEXPORT void JNICALL
Java_app_androidflow_engine_LlamaModel_nativeFree(JNIEnv *, jclass, jlong handle) {
    Engine * e = (Engine *) (intptr_t) handle;
    if (!e) return;
    if (e->ctx) llama_free(e->ctx);
    if (e->model) llama_model_free(e->model);
    delete e;
}

} // extern "C"
