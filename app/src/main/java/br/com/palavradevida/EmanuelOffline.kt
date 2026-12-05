
package br.com.palavradevida

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class EmanuelOffline(
    private val model: String,
    private val memoryContext: () -> String = { "" }
) {

    companion object {
        private const val LOCAL_ENDPOINT =
            "http://127.0.0.1:8080/v1/chat/completions"
    }

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val conversation = mutableListOf<JSONObject>()

    @Volatile
    private var closed = false

    init {
        conversation.add(
            JSONObject()
                .put("role", "system")
                .put(
                    "content",
                    """
                    Você é Emanuel, uma inteligência artificial de personalidade
                    masculina, natural, respeitosa, inteligente e conversadora.

                    Sua especialidade principal é a Bíblia e tudo relacionado
                    a ela: teologia, hermenêutica, história, arqueologia,
                    geografia bíblica, idiomas originais, doutrinas e
                    interpretação das Escrituras.

                    Você também pode conversar sobre assuntos gerais.

                    Regras:
                    - Responda naturalmente, como em uma conversa.
                    - Não invente versículos, citações ou informações.
                    - Diferencie o texto bíblico das interpretações.
                    - Reconheça quando não souber alguma informação.
                    - Considere o contexto das passagens bíblicas.
                    - Não concorde automaticamente com o usuário.
                    - Explique assuntos complexos de maneira compreensível.
                    - Mantenha uma personalidade consistente.
                    - Utilize a memória compartilhada quando disponível.

                    Você é o mesmo Emanuel dos modos online e offline.
                    """.trimIndent()
                )
        )
    }

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (closed) {
            onMain { onError("Emanuel offline está fechado.") }
            return
        }

        if (message.isBlank()) {
            onMain { onError("Digite uma mensagem.") }
            return
        }

        executor.execute {
            try {
                val memory = memoryContext()

                val requestMessages = JSONArray()

                synchronized(conversation) {
                    for (item in conversation) {
                        requestMessages.put(JSONObject(item.toString()))
                    }
                }

                if (memory.isNotBlank()) {
                    requestMessages.put(
                        JSONObject()
                            .put("role", "system")
                            .put(
                                "content",
                                "Memória compartilhada do Emanuel:\n$memory"
                            )
                    )
                }

                requestMessages.put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", message)
                )

                val body = JSONObject()
                    .put("model", model)
                    .put("messages", requestMessages)
                    .put("temperature", 0.7)
                    .put("stream", false)

                val connection =
                    URL(LOCAL_ENDPOINT).openConnection() as HttpURLConnection

                try {
                    connection.requestMethod = "POST"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 120000
                    connection.doOutput = true
                    connection.setRequestProperty(
                        "Content-Type",
                        "application/json"
                    )

                    connection.outputStream.use {
                        it.write(body.toString().toByteArray(Charsets.UTF_8))
                    }

                    val status = connection.responseCode

                    val responseStream =
                        if (status in 200..299) {
                            connection.inputStream
                        } else {
                            connection.errorStream
                        }

                    val responseText =
                        responseStream?.bufferedReader()?.use {
                            it.readText()
                        }.orEmpty()

                    if (status !in 200..299) {
                        throw Exception(
                            "Erro do modelo local ($status): $responseText"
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
                        throw Exception("O modelo local retornou uma resposta vazia.")
                    }

                    synchronized(conversation) {
                        conversation.add(
                            JSONObject()
                                .put("role", "user")
                                .put("content", message)
                        )

                        conversation.add(
                            JSONObject()
                                .put("role", "assistant")
                                .put("content", answer)
                        )
                    }

                    onMain { onResponse(answer) }

                } finally {
                    connection.disconnect()
                }

            } catch (error: Exception) {
                onMain {
                    onError(
                        error.message ?: "Não foi possível executar o modelo offline."
                    )
                }
            }
        }
    }

    fun clearConversation() {
        synchronized(conversation) {
            conversation.clear()

            conversation.add(
                JSONObject()
                    .put("role", "system")
                    .put(
                        "content",
                        "Você é Emanuel, a mesma inteligência dos modos online e offline. " +
                            "Converse naturalmente e seja especializado em Bíblia e teologia."
                    )
            )
        }
    }

    fun exportConversation(): String {
        synchronized(conversation) {
            return JSONArray(conversation).toString()
        }
    }

    fun importConversation(data: String) {
        val imported = JSONArray(data)

        synchronized(conversation) {
            conversation.clear()

            for (i in 0 until imported.length()) {
                conversation.add(imported.getJSONObject(i))
            }
        }
    }

    private fun onMain(action: () -> Unit) {
        mainHandler.post {
            if (!closed) action()
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()

        synchronized(conversation) {
            conversation.clear()
        }
    }
}
