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
        // O servidor local compatível com a API OpenAI deve estar ativo nesta porta.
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
            var connection: HttpURLConnection? = null

            try {
                val requestMessages = JSONArray()

                synchronized(conversation) {
                    conversation.forEach { item ->
                        requestMessages.put(JSONObject(item.toString()))
                    }
                }

                val memory = memoryContext()
                if (memory.isNotBlank()) {
                    requestMessages.put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", "Memória compartilhada do Emanuel:\n$memory")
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

                val localConnection =
                    URL(LOCAL_ENDPOINT).openConnection() as HttpURLConnection
                connection = localConnection
                localConnection.requestMethod = "POST"
                localConnection.connectTimeout = 15000
                localConnection.readTimeout = 120000
                localConnection.doInput = true
                localConnection.doOutput = true
                localConnection.useCaches = false
                localConnection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=utf-8"
                )
                localConnection.setRequestProperty("Accept", "application/json")

                localConnection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(Charsets.UTF_8))
                    output.flush()
                }

                val status = localConnection.responseCode
                val responseText = (
                    if (status in 200..299) localConnection.inputStream
                    else localConnection.errorStream
                )?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

                if (status !in 200..299) {
                    throw Exception("Erro do modelo local ($status): $responseText")
                }

                val json = JSONObject(responseText)
                val choices = json.optJSONArray("choices")
                    ?: throw Exception("Resposta inválida do servidor local: campo 'choices' ausente.")

                if (choices.length() == 0) {
                    throw Exception("O servidor local não retornou nenhuma resposta.")
                }

                val answer = choices
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .optString("content")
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

            } catch (error: Exception) {
                val messageError = when (error) {
                    is java.net.ConnectException,
                    is java.net.NoRouteToHostException ->
                        "Não foi possível alcançar o servidor local. Verifique se o servidor e o modelo offline estão iniciados na porta 8080."
                    is java.net.SocketTimeoutException ->
                        "O modelo local demorou demais para responder. Tente novamente."
                    else -> error.message ?: "Não foi possível executar o modelo offline."
                }
                onMain { onError(messageError) }
            } finally {
                connection?.disconnect()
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
