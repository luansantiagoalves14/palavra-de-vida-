
#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <mutex>
#include <climits>
#include "llama.h"

// Recursos mantidos enquanto Emanuel estiver carregado
static llama_model* g_model = nullptr;
static llama_context* g_context = nullptr;
static const llama_vocab* g_vocab = nullptr;
static bool g_backendReady = false;

static std::mutex g_mutex;

static void releaseModel() {
    if (g_context != nullptr) {
        llama_free(g_context);
        g_context = nullptr;
    }

    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }

    g_vocab = nullptr;
}

// Carregar modelo
extern "C"
JNIEXPORT jboolean JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeLoadModel(
        JNIEnv* env,
        jobject,
        jstring modelPath) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (modelPath == nullptr) return JNI_FALSE;

    const char* path = env->GetStringUTFChars(modelPath, nullptr);
    if (path == nullptr) return JNI_FALSE;

    releaseModel();

    if (!g_backendReady) {
        llama_backend_init();
        g_backendReady = true;
    }

    llama_model_params modelParams =
            llama_model_default_params();

    modelParams.n_gpu_layers = 0;

    g_model = llama_model_load_from_file(path, modelParams);

    env->ReleaseStringUTFChars(modelPath, path);

    if (g_model == nullptr) {
        return JNI_FALSE;
    }

    g_vocab = llama_model_get_vocab(g_model);

    llama_context_params contextParams =
            llama_context_default_params();

    contextParams.n_ctx = 1024;
    contextParams.n_batch = 1024;
    contextParams.n_threads = 4;
    contextParams.n_threads_batch = 4;

    g_context = llama_init_from_model(g_model, contextParams);

    if (g_context == nullptr) {
        releaseModel();
        return JNI_FALSE;
    }

    return JNI_TRUE;
}

// Gerar resposta
extern "C"
JNIEXPORT jstring JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeGenerate(
        JNIEnv* env,
        jobject,
        jstring prompt,
        jint maxTokens) {

    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_model == nullptr || g_context == nullptr ||
        g_vocab == nullptr || prompt == nullptr) {
        return env->NewStringUTF("Emanuel ainda não foi carregado.");
    }

    const char* input = env->GetStringUTFChars(prompt, nullptr);
    if (input == nullptr) return nullptr;

    std::string promptText(input);
    env->ReleaseStringUTFChars(prompt, input);

    if (promptText.empty()) {
        return env->NewStringUTF("Envie uma mensagem.");
    }

    // Limpar o contexto anterior.
    // A memória permanente das conversas fica no SQLite do aplicativo.
    llama_memory_clear(llama_get_memory(g_context), true);

    // Descobrir quantos tokens o prompt precisa
    int32_t tokenCount = llama_tokenize(
            g_vocab,
            promptText.c_str(),
            static_cast<int32_t>(promptText.size()),
            nullptr,
            0,
            true,
            true
    );

    if (tokenCount >= 0 || tokenCount == INT_MIN) {
        return env->NewStringUTF("Não foi possível processar a mensagem.");
    }

    tokenCount = -tokenCount;

    if (tokenCount <= 0 || tokenCount > 1024) {
        return env->NewStringUTF("A mensagem ultrapassou o limite de contexto.");
    }

    std::vector<llama_token> tokens(tokenCount);

    int32_t actualCount = llama_tokenize(
            g_vocab,
            promptText.c_str(),
            static_cast<int32_t>(promptText.size()),
            tokens.data(),
            tokenCount,
            true,
            true
    );

    if (actualCount <= 0) {
        return env->NewStringUTF("Erro ao interpretar a mensagem.");
    }

    tokens.resize(actualCount);

    // Processar o prompt
    llama_batch batch = llama_batch_get_one(
            tokens.data(),
            static_cast<int32_t>(tokens.size())
    );

    if (llama_decode(g_context, batch) != 0) {
        return env->NewStringUTF("Erro ao processar o contexto.");
    }

    std::string response;

    const int limit = std::max(1, std::min(
            static_cast<int>(maxTokens), 256
    ));

    for (int i = 0; i < limit; i++) {

        float* logits = llama_get_logits_ith(g_context, -1);

        if (logits == nullptr) break;

        const int vocabSize = llama_vocab_n_tokens(g_vocab);

        // Seleção do token de maior probabilidade
        llama_token nextToken = 0;
        float bestScore = -1e30f;

        for (int t = 0; t < vocabSize; t++) {
            if (logits[t] > bestScore) {
                bestScore = logits[t];
                nextToken = t;
            }
        }

        if (llama_vocab_is_eog(g_vocab, nextToken)) {
            break;
        }

        char piece[512];

        int32_t pieceSize = llama_token_to_piece(
                g_vocab,
                nextToken,
                piece,
                sizeof(piece),
                0,
                true
        );

        if (pieceSize < 0) break;

        response.append(piece, pieceSize);

        // Preparar o próximo token
        batch = llama_batch_get_one(&nextToken, 1);

        if (llama_decode(g_context, batch) != 0) {
            break;
        }
    }

    if (response.empty()) {
        response = "Não consegui gerar uma resposta.";
    }

    return env->NewStringUTF(response.c_str());
}

// Descarregar modelo
extern "C"
JNIEXPORT void JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeUnloadModel(
        JNIEnv*,
        jobject) {

    std::lock_guard<std::mutex> lock(g_mutex);

    releaseModel();

    if (g_backendReady) {
        llama_backend_free();
        g_backendReady = false;
    }
}
