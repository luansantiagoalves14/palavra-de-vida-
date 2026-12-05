
package br.com.palavradevida

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class EmanuelOnline(
    private val endpoint: String,
    private val model: String,
    private val apiKey: String? = null
) {

    private val executor = Executors.newSingleThreadExecutor()

    private val conversation = mutableListOf<JSONObject>()

    private val systemInstruction = """
        Você é Emanuel, um assistente inteligente de personalidade própria.

        Sua especialidade é a Bíblia e tudo relacionado a ela:
        Escrituras, teologia, hermenêutica, história bíblica,
        arqueologia, geografia, hebraico, aramaico e grego.

        Você também pode conversar sobre assuntos gerais.

        Seja didático, natural, respeitoso e intelectualmente rigoroso.
        Explique assuntos simples de maneira simples e assuntos complexos
        com profundidade técnica.

        Nunca invente versículos, citações, fontes ou fatos históricos.
        Diferencie texto bíblico, interpretação teológica e evidência histórica.
        Quando houver divergências entre tradições cristãs, explique-as.
        Reconheça quando não souber responder.

        Sua identidade é sempre Emanuel, tanto online quanto offline.
    """.trimIndent()

    init {
        require(endpoint.startsWith("https://")) {
            "O servidor precisa utilizar HTTPS."
        }
        require(model.isNotBlank()) {
            "Informe o modelo de inteligência artificial."
        }
    }

    @Synchronized
    fun sendMessage(
        message: String,
        callback: (Result<String>) -> Unit
    ) {
        if (message.isBlank()) {
            callback(Result.failure(IllegalArgumentException("Mensagem vazia.")))
            return
        }

        executor.execute {
            try {
                val response = request(message)
                callback(Result.success(response))
            } catch (e: Exception) {
                callback(Result.failure(e))
            }
        }
    }

    private fun request(message: String): String {
        val connection =
            URL(endpoint).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 60000
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )

            apiKey?.takeIf { it.isNotBlank() }?.let {
                connection.setRequestProperty(
                    "Authorization",
                    "Bearer $it"
                )
            }

            val messages = JSONArray()

            messages.put(
                JSONObject()
                    .put("role", "system")
                    .put("content", systemInstruction)
            )

            synchronized(this) {
                conversation.forEach {
                    messages.put(it)
                }
            }

            val userMessage = JSONObject()
                .put("role", "user")
                .put("content", message)

            messages.put(userMessage)

            val body = JSONObject()
                .put("model", model)
                .put("messages", messages)
                .put("temperature", 0.7)
                .put("stream", false)

            OutputStreamWriter(
                connection.outputStream,
                Charsets.UTF_8
            ).use {
                it.write(body.toString())
                it.flush()
            }

            val status = connection.responseCode

            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val responseText = BufferedReader(
                InputStreamReader(stream, Charsets.UTF_8)
            ).use { it.readText() }

            if (status !in 200..299) {
                throw Exception(
                    "Servidor respondeu HTTP $status: $responseText"
                )
            }

            val json = JSONObject(responseText)

            val answer = json
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
                .trim()

            if (answer.isBlank()) {
                throw Exception("O servidor retornou uma resposta vazia.")
            }

            synchronized(this) {
                conversation.add(userMessage)
                conversation.add(
                    JSONObject()
                        .put("role", "assistant")
                        .put("content", answer)
                )

                while (conversation.size > 40) {
                    conversation.removeAt(0)
                }
            }

            return answer

        } finally {
            connection.disconnect()
        }
    }

    @Synchronized
    fun clearConversation() {
        conversation.clear()
    }

    @Synchronized
    fun exportConversation(): List<String> {
        return conversation.map { it.toString() }
    }

    @Synchronized
    fun importConversation(messages: List<String>) {
        conversation.clear()

        messages.takeLast(40).forEach { item ->
            try {
                val json = JSONObject(item)
                val role = json.optString("role")

                if (role == "user" || role == "assistant") {
                    conversation.add(json)
                }
            } catch (_: Exception) {
                // Ignora registros inválidos.
            }
        }
    }

    fun close() {
        executor.shutdownNow()
    }
}
