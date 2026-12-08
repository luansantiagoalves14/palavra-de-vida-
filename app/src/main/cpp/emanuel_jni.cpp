
#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <mutex>
#include <climits>
#include "llama.h"

static llama_model* g_model = nullptr;
static llama_context* g_context = nullptr;
static const llama_vocab* g_vocab = nullptr;

static bool g_backendReady = false;
static std::mutex g_mutex;

static constexpr int CONTEXT_SIZE = 512;
static constexpr int MAX_GENERATION = 96;

static jstring nativeError(
    JNIEnv* env,
    const std::string& message
) {
    return env->NewStringUTF(
        ("ERRO_NATIVE: " + message).c_str()
    );
}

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

// CARREGAR MODELO
extern "C"
JNIEXPORT jboolean JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeLoadModel(
    JNIEnv* env,
    jobject,
    jstring modelPath
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    if (modelPath == nullptr) {
        return JNI_FALSE;
    }

    const char* path =
        env->GetStringUTFChars(modelPath, nullptr);

    if (path == nullptr) {
        return JNI_FALSE;
    }

    releaseModel();

    if (!g_backendReady) {
        llama_backend_init();
        g_backendReady = true;
    }

    llama_model_params modelParams =
        llama_model_default_params();

    modelParams.n_gpu_layers = 0;

    g_model = llama_model_load_from_file(
        path,
        modelParams
    );

    env->ReleaseStringUTFChars(modelPath, path);

    if (g_model == nullptr) {
        return JNI_FALSE;
    }

    g_vocab = llama_model_get_vocab(g_model);

    llama_context_params contextParams =
        llama_context_default_params();

    contextParams.n_ctx = CONTEXT_SIZE;
    contextParams.n_batch = CONTEXT_SIZE;
    contextParams.n_threads = 4;
    contextParams.n_threads_batch = 4;

    g_context = llama_init_from_model(
        g_model,
        contextParams
    );

    if (g_context == nullptr) {
        releaseModel();
        return JNI_FALSE;
    }

    return JNI_TRUE;
}

// GERAR RESPOSTA
extern "C"
JNIEXPORT jstring JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeGenerate(
    JNIEnv* env,
    jobject,
    jstring prompt,
    jint maxTokens
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    if (g_model == nullptr ||
        g_context == nullptr ||
        g_vocab == nullptr) {
        return nativeError(
            env,
            "O modelo não está carregado."
        );
    }

    if (prompt == nullptr) {
        return nativeError(
            env,
            "O prompt está vazio."
        );
    }

    const char* input =
        env->GetStringUTFChars(prompt, nullptr);

    if (input == nullptr) {
        return nativeError(
            env,
            "Não foi possível ler a mensagem."
        );
    }

    std::string promptText(input);

    env->ReleaseStringUTFChars(prompt, input);

    if (promptText.empty()) {
        return nativeError(
            env,
            "Envie uma mensagem."
        );
    }

    // Formato ChatML utilizado pelo Qwen 2.5.
    std::string formattedPrompt =
        "<|im_start|>user\n" +
        promptText +
        "\n<|im_end|>\n"
        "<|im_start|>assistant\n";

    llama_memory_clear(
        llama_get_memory(g_context),
        true
    );

    // Calcular quantidade de tokens.
    int32_t tokenCount = llama_tokenize(
        g_vocab,
        formattedPrompt.c_str(),
        static_cast<int32_t>(formattedPrompt.size()),
        nullptr,
        0,
        true,
        true
    );

    if (tokenCount >= 0 || tokenCount == INT_MIN) {
        return nativeError(
            env,
            "Falha ao calcular os tokens."
        );
    }

    tokenCount = -tokenCount;

    if (tokenCount <= 0 ||
        tokenCount >= CONTEXT_SIZE) {
        return nativeError(
            env,
            "O prompt ultrapassou o contexto de 512 tokens."
        );
    }

    std::vector<llama_token> tokens(tokenCount);

    int32_t actualCount = llama_tokenize(
        g_vocab,
        formattedPrompt.c_str(),
        static_cast<int32_t>(formattedPrompt.size()),
        tokens.data(),
        tokenCount,
        true,
        true
    );

    if (actualCount <= 0) {
        return nativeError(
            env,
            "Erro ao interpretar a mensagem."
        );
    }

    tokens.resize(actualCount);

    int availableTokens =
        CONTEXT_SIZE - actualCount;

    if (availableTokens < 16) {
        return nativeError(
            env,
            "Não há espaço suficiente para gerar a resposta."
        );
    }

    const int generationLimit = std::min({
        static_cast<int>(maxTokens),
        MAX_GENERATION,
        availableTokens
    });

    // Criar cadeia de geração.
    llama_sampler_chain_params samplerParams =
        llama_sampler_chain_default_params();

    llama_sampler* sampler =
        llama_sampler_chain_init(samplerParams);

    if (sampler == nullptr) {
        return nativeError(
            env,
            "Não foi possível inicializar a geração."
        );
    }

    // Penalidade para reduzir repetições.
    llama_sampler_chain_add(
        sampler,
        llama_sampler_init_penalties(
            llama_vocab_n_tokens(g_vocab),
            64,
            1.12f,
            0.0f,
            0.0f
        )
    );

    // Controle de variedade.
    llama_sampler_chain_add(
        sampler,
        llama_sampler_init_top_k(40)
    );

    llama_sampler_chain_add(
        sampler,
        llama_sampler_init_top_p(0.90f, 1)
    );

    llama_sampler_chain_add(
        sampler,
        llama_sampler_init_temp(0.70f)
    );

    llama_sampler_chain_add(
        sampler,
        llama_sampler_init_dist(LLAMA_DEFAULT_SEED)
    );

    // Registrar tokens do prompt para a penalidade.
    for (const llama_token token : tokens) {
        llama_sampler_accept(sampler, token);
    }

    // Processar entrada.
    llama_batch batch = llama_batch_get_one(
        tokens.data(),
        static_cast<int32_t>(tokens.size())
    );

    if (llama_decode(g_context, batch) != 0) {
        llama_sampler_free(sampler);

        return nativeError(
            env,
            "Falha ao processar o contexto."
        );
    }

    std::string response;

    // Gerar resposta.
    for (int i = 0; i < generationLimit; i++) {

        llama_token nextToken =
            llama_sampler_sample(
                sampler,
                g_context,
                -1
            );

        if (llama_vocab_is_eog(
            g_vocab,
            nextToken
        )) {
            break;
        }

        char piece[4096];

        int32_t pieceSize = llama_token_to_piece(
            g_vocab,
            nextToken,
            piece,
            sizeof(piece),
            0,
            true
        );

        if (pieceSize < 0) {
            break;
        }

        response.append(piece, pieceSize);

        batch = llama_batch_get_one(
            &nextToken,
            1
        );

        if (llama_decode(g_context, batch) != 0) {
            break;
        }
    }

    llama_sampler_free(sampler);

    if (response.empty()) {
        return nativeError(
            env,
            "O modelo não conseguiu gerar uma resposta."
        );
    }

    return env->NewStringUTF(response.c_str());
}

// DESCARREGAR MODELO
extern "C"
JNIEXPORT void JNICALL
Java_br_com_palavradevida_EmanuelNative_nativeUnloadModel(
    JNIEnv*,
    jobject
) {
    std::lock_guard<std::mutex> lock(g_mutex);

    releaseModel();

    if (g_backendReady) {
        llama_backend_free();
        g_backendReady = false;
    }
}
