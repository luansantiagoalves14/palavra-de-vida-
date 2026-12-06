
package br.com.palavradevida

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.NoRouteToHostException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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

        if (prompt.isBlank()) {
            onError("A pergunta está vazia.")
            return
        }

        executor.execute {

            var connection: HttpURLConnection? = null

            try {

                val systemPrompt = buildString {

                    appendLine(
                        "Você é Emanuel, uma inteligência artificial independente."
                    )

                    appendLine(
                        "Sua especialidade principal é Bíblia e teologia."
                    )

                    appendLine(
                        "Também responda sobre ciência, matemática, " +
                        "história e tecnologia."
                    )

                    appendLine("Seja natural, inteligente e respeitoso.")

                    appendLine("Não invente informações ou referências.")

                    appendLine(
                        "Diferencie fatos, interpretações e opiniões."
                    )

                    appendLine("Admita erros quando necessário.")

                    if (memoryContext.isNotBlank()) {
                        appendLine()
                        appendLine("MEMÓRIA DE LONGO PRAZO:")
                        appendLine(memoryContext)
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
                    it.write(
                        body.toString().toByteArray(Charsets.UTF_8)
                    )
                }

                val status = localConnection.responseCode

                val responseText = (
                    if (status in 200..299) {
                        localConnection.inputStream
                    } else {
                        localConnection.errorStream
                    }
                )?.bufferedReader()?.use {
                    it.readText()
                }.orEmpty()

                if (status !in 200..299) {
                    throw Exception(
                        "Erro do modelo local ($status): $responseText"
                    )
                }

                val json = JSONObject(responseText)

                val choices = json.optJSONArray("choices")
                    ?: throw Exception(
                        "Resposta inválida do modelo neural."
                    )

                if (choices.length() == 0) {
                    throw Exception(
                        "O modelo não retornou respostas."
                    )
                }

                val content = choices
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .opt("content")

                val answer = when (content) {
                    is String -> content
                    is JSONArray -> {
                        buildString {
                            for (i in 0 until content.length()) {
                                append(
                                    content.optJSONObject(i)
                                        ?.optString("text", "")
                                        .orEmpty()
                                )
                            }
                        }
                    }
                    else -> ""
                }.trim()

                if (answer.isBlank()) {
                    throw Exception(
                        "O modelo retornou uma resposta vazia."
                    )
                }

                mainHandler.post {
                    if (!closed) {
                        onResponse(answer)
                    }
                }

            } catch (error: Exception) {

                val message = when (error) {

                    is ConnectException,
                    is NoRouteToHostException ->
                        "Servidor neural não encontrado em 127.0.0.1:8080."

                    is SocketTimeoutException ->
                        "O modelo neural demorou demais para responder."

                    else ->
                        error.message ?: "Erro no motor neural."
                }

                mainHandler.post {
                    if (!closed) {
                        onError(message)
                    }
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
