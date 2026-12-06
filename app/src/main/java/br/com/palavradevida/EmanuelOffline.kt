package br.com.palavradevida

class EmanuelOffline(
    private val model: String,
    private val memoryContext: () -> String = { "" },
    endpoint: String = EmanuelOffline.DEFAULT_LOCAL_ENDPOINT
) {

    companion object {
        const val DEFAULT_LOCAL_ENDPOINT =
            "http://127.0.0.1:8080/v1/chat/completions"
    }

    private val neuralEngine = EmanuelNeuralEngine(endpoint)

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (message.isBlank()) {
            onError("Digite uma mensagem.")
            return
        }

        neuralEngine.generate(
            model = model,
            prompt = message,
            memoryContext = memoryContext(),
            onResponse = onResponse,
            onError = onError
        )
    }

    fun clearConversation() {
        // O histórico central é administrado pelo EmanuelBrain.
    }

    fun close() {
        neuralEngine.close()
    }
}
