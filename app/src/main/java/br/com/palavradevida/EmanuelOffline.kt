
package br.com.palavradevida

import android.content.Context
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
    private val neuralEngine = EmanuelNeuralEngine(endpoint)
    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var closed = false

    @Volatile
    private var nativeLoaded = false

    init {
        nativeLoaded = try {
            nativeEngine.load(context.applicationContext)
        } catch (e: Exception) {
            false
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

            val prompt = """
                ${EmanuelIdentity.SYSTEM_PROMPT}

                MEMÓRIA COMPARTILHADA:
                ${memoryContext()}

                MENSAGEM DO USUÁRIO:
                $message

                RESPOSTA DO EMANUEL:
            """.trimIndent()

            // Primeiro tenta o modelo GGUF
            if (nativeLoaded) {
                try {
                    val response = nativeEngine.generate(
                        prompt = prompt,
                        maxTokens = 128
                    )

                    if (!closed &&
                        response.isNotBlank() &&
                        !response.startsWith("Não foi possível") &&
                        !response.startsWith("Emanuel ainda")
                    ) {
                        onResponse(response)
                        return@execute
                    }
                } catch (e: Exception) {
                    // Tenta o servidor local abaixo
                }
            }

            // Alternativa: servidor HTTP local
            if (!closed) {
                try {
                    neuralEngine.generate(
                        model = model,
                        prompt = message,
                        memoryContext = memoryContext(),
                        onResponse = { response ->
                            if (!closed) onResponse(response)
                        },
                        onError = { error ->
                            if (!closed) {
                                onError(
                                    "Modelo local indisponível e servidor HTTP falhou: $error"
                                )
                            }
                        }
                    )
                } catch (e: Exception) {
                    if (!closed) {
                        onError(
                            e.message ?: "Os motores offline não estão disponíveis."
                        )
                    }
                }
            }
        }
    }

    fun clearConversation() {
        // A memória compartilhada é administrada pelo EmanuelBrain.
    }

    fun close() {
        if (!closed) {
            closed = true
            executor.shutdownNow()
            neuralEngine.close()
            nativeEngine.unload()
            nativeLoaded = false
        }
    }
}
