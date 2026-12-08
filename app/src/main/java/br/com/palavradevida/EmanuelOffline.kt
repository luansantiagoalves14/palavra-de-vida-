
package br.com.palavradevida

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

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
        // Carrega o modelo fora da thread da interface.
        executor.execute {
            if (closed) return@execute

            try {
                nativeLoaded = nativeEngine.load(
                    context.applicationContext
                )

                if (!nativeLoaded) {
                    loadingError = nativeEngine.lastError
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
            onError("O Emanuel offline está fechado.")
            return
        }

        if (message.isBlank()) {
            onError("Digite uma mensagem.")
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
                val memory = memoryContext()

                val prompt = buildString {
                    appendLine(EmanuelIdentity.SYSTEM_PROMPT)

                    if (memory.isNotBlank()) {
                        appendLine()
                        appendLine("MEMÓRIA COMPARTILHADA:")
                        appendLine(memory)
                    }

                    appendLine()
                    appendLine("MENSAGEM DO USUÁRIO:")
                    appendLine(message)

                    appendLine()
                    appendLine("RESPOSTA DO EMANUEL:")
                }

                val response = nativeEngine.generate(
                    prompt = prompt,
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
                    e.message ?: "Erro ao executar o modelo local.",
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
        // A memória compartilhada continua sendo administrada
        // pelo EmanuelBrain.
    }

    fun close() {
        if (!closed) {
            closed = true
            executor.shutdownNow()
            nativeEngine.unload()
            nativeLoaded = false
        }
    }
}
