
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
    }

    private val nativeEngine = EmanuelNative()
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    @Volatile
    private var nativeLoaded = false

    @Volatile
    private var loadingError = "O modelo ainda não foi carregado."

    init {
        executor.execute {
            if (closed) return@execute

            try {
                nativeLoaded = nativeEngine.load(
                    context.applicationContext
                )

                if (!nativeLoaded) {
                    loadingError = nativeEngine.lastError
                } else {
                    loadingError = ""
                }

            } catch (e: Exception) {
                nativeLoaded = false
                loadingError = e.message
                    ?: "Falha ao carregar o modelo GGUF."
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

            if (!nativeLoaded) {
                deliverError(
                    "Modelo GGUF indisponível: $loadingError",
                    onError
                )
                return@execute
            }

            try {
                // O EmanuelBrain já prepara a identidade,
                // o histórico, a pergunta e a pesquisa.
                // Aqui enviamos o prompt completo ao modelo.
                val response = nativeEngine.generate(
                    prompt = message,
                    maxTokens = 256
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
        // O contexto do modelo é limpo a cada geração no JNI.
    }

    fun close() {
        if (!closed) {
            closed = true

            // Descarrega o modelo depois de qualquer geração em andamento.
            executor.execute {
                nativeEngine.unload()
                nativeLoaded = false
            }

            executor.shutdown()
        }
    }
}
