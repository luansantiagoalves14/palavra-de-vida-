package br.com.palavradevida

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class EmanuelNeuralEngine(
    private val endpoint: String =
        "http://127.0.0.1:8080/v1/chat/completions"
) {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    fun generate(
        model: String,
        prompt: String,
        memoryContext: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (closed) {
            onError("Motor neural fechado.")
            return
        }

        executor.execute {
            var connection: HttpURLConnection? = null

            try {
                val systemPrompt = buildString {
                    append(
                        "Você é Emanuel. Seja inteligente, " +
                        "honesto, respeitoso e natural."
                    )

                    if (memoryContext.isNotBlank()) {
                        append("\n\nMEMÓRIA:\n")
                        append(memoryContext)
                    }
                }

                val messages = JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", systemPrompt)
                    )
                    .put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", prompt)
                    )

                val body = JSONObject()
                    .put("model", model)
                    .put("messages", messages)
                    .put("temperature", 0.7)
                    .put("stream", false)

                val localConnection =
                    URL(endpoint).openConnection() as HttpURLConnection

                connection = localConnection

                localConnection.requestMethod = "POST"
                localConnection.connectTimeout = 15000
                localConnection.readTimeout = 120000
                localConnection.doInput = true
                localConnection.doOutput = true

                localConnection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=utf-8"
                )

                localConnection.outputStream.use {
                    it.write(body.toString().toByteArray(Charsets.UTF_8))
                }

                val status = localConnection.responseCode

                val responseText = (
                    if (status in 200..299) {
                        localConnection.inputStream
                    } else {
                        localConnection.errorStream
                    }
                )?.bufferedReader()?.use { it.readText() }.orEmpty()

                if (status !in 200..299) {
                    throw Exception(
                        "Erro do modelo local ($status): $responseText"
                    )
                }

                val json = JSONObject(responseText)

                val choices = json.optJSONArray("choices")
                    ?: throw Exception("Resposta inválida do modelo.")

                if (choices.length() == 0) {
                    throw Exception("O modelo não retornou respostas.")
                }

                val answer = choices
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .optString("content")
                    .trim()

                if (answer.isBlank()) {
                    throw Exception("O modelo retornou uma resposta vazia.")
                }

                mainHandler.post {
                    if (!closed) onResponse(answer)
                }

            } catch (error: Exception) {

                val message = when (error) {
                    is java.net.ConnectException,
                    is java.net.NoRouteToHostException ->
                        "Servidor neural local não encontrado na porta 8080."

                    is java.net.SocketTimeoutException ->
                        "O modelo local demorou demais para responder."

                    else ->
                        error.message ?: "Erro no motor neural."
                }

                mainHandler.post {
                    if (!closed) onError(message)
                }

            } finally {
                connection?.disconnect()
            }
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()
    }
}
