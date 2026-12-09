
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

        // Tokens são unidades de texto processadas pelo modelo.
        // 256 permite respostas maiores que o limite anterior de 96.
        private const val MAX_TOKENS = 256
    }

    private val nativeEngine =
        EmanuelNative()

    private val executor =
        Executors.newSingleThreadExecutor()

    private val mainHandler =
        Handler(Looper.getMainLooper())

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

        try {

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

                    if (
                        response.isBlank() ||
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

        } catch (_: Exception) {

            deliverError(
                "Não foi possível iniciar o modelo local.",
                onError
            )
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
        // O histórico é montado pelo EmanuelBrain e enviado no prompt.
        // Não chamar métodos JNI inexistentes.
    }

    fun close() {
        if (closed) return

        closed = true

        try {
            executor.execute {
                try {
                    nativeEngine.unload()
                } finally {
                    nativeLoaded = false
                }
            }
        } catch (_: Exception) {
            // Executor já encerrado.
        }

        executor.shutdown()
    }
}
