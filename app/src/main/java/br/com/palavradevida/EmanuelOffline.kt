
package br.com.palavradevida

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

@Suppress("UNUSED_PARAMETER")
class EmanuelOffline(
    context: Context,
    private val model: String = "emanuel",
    private val memoryContext: () -> String = { "" },
    endpoint: String = DEFAULT_LOCAL_ENDPOINT
) {

    companion object {
        const val DEFAULT_LOCAL_ENDPOINT =
            "http://127.0.0.1:8080/v1/chat/completions"

        private const val MAX_TOKENS = 96
    }

    private val nativeEngine = EmanuelNative()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    @Volatile
    private var nativeLoaded = false

    @Volatile
    private var loadingError =
        "O modelo ainda não foi carregado."

    @Volatile
    private var loading = true

    init {
        executor.execute {
            try {
                if (!closed) {
                    nativeLoaded = nativeEngine.load(
                        context.applicationContext
                    )

                    loadingError = if (nativeLoaded) {
                        ""
                    } else {
                        nativeEngine.lastError
                    }
                }
            } catch (e: Exception) {
                nativeLoaded = false
                loadingError = e.message
                    ?: "Falha ao carregar o modelo GGUF."
            } finally {
                loading = false
            }
        }
    }

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (closed) {
            deliverError(
                "O Emanuel offline está fechado.",
                onError
            )
            return
        }

        if (message.isBlank()) {
            deliverError(
                "Digite uma mensagem.",
                onError
            )
            return
        }

        executor.execute {
            if (closed) return@execute

            if (loading) {
                deliverError(
                    "O Emanuel ainda está carregando o modelo. Aguarde um instante.",
                    onError
                )
                return@execute
            }

            if (!nativeLoaded) {
                deliverError(
                    "Modelo GGUF indisponível: $loadingError",
                    onError
                )
                return@execute
            }

            try {
                val response = nativeEngine.generate(
                    prompt = message,
                    maxTokens = MAX_TOKENS
                )

                if (closed) return@execute

                if (response.isBlank() ||
                    response.startsWith("ERRO_NATIVE:")
                ) {
                    deliverError(
                        response.ifBlank {
                            "O modelo não conseguiu gerar uma resposta."
                        },
                        onError
                    )
                    return@execute
                }

                mainHandler.post {
                    if (!closed) {
                        onResponse(response.trim())
                    }
                }

            } catch (e: Exception) {
                deliverError(
                    e.message
                        ?: "Erro ao executar o modelo local.",
                    onError
                )
            }
        }
    }

    private fun deliverError(
        message: String,
        callback: (String) -> Unit
    ) {
        mainHandler.post {
            if (!closed) {
                callback(message)
            }
        }
    }

    fun clearConversation() {
        // O histórico é administrado pelo EmanuelBrain.
        // O contexto neural é limpo pelo JNI.
    }

    fun close() {
        if (closed) return

        closed = true

        executor.execute {
            nativeEngine.unload()
            nativeLoaded = false
        }

        executor.shutdown()
    }
}
