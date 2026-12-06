
package br.com.palavradevida

class EmanuelOffline(
    private val model: String,
    private val memoryContext: () -> String = { "" },
    endpoint: String = DEFAULT_LOCAL_ENDPOINT
) {

    companion object {
        const val DEFAULT_LOCAL_ENDPOINT =
            "http://127.0.0.1:8080/v1/chat/completions"
    }

    private val neuralEngine = EmanuelNeuralEngine(endpoint)

    @Volatile
    private var closed = false

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {

        if (closed) {
            onError("O motor offline do Emanuel está fechado.")
            return
        }

        if (message.isBlank()) {
            onError("Digite uma mensagem.")
            return
        }

        try {
            neuralEngine.generate(
                model = model,
                prompt = message,
                memoryContext = memoryContext(),
                onResponse = { response ->
                    if (!closed) {
                        onResponse(response)
                    }
                },
                onError = { error ->
                    if (!closed) {
                        onError(error)
                    }
                }
            )
        } catch (error: Exception) {
            onError(
                error.message
                    ?: "Erro ao executar o motor neural local."
            )
        }
    }

    fun clearConversation() {
        // Histórico central administrado pelo EmanuelBrain.
    }

    fun close() {
        closed = true
        neuralEngine.close()
    }
}
