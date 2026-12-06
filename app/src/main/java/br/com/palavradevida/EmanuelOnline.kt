package br.com.palavradevida

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class EmanuelOnline(
    openAiApiKey: String,
    xAiApiKey: String,
    private val openAiModel: String = "gpt-6-astra",
    private val grokModel: String = "grok-4.6",
    private val memoryContext: () -> String = { "" }
) {

    @Volatile
    private var openAiKey = openAiApiKey.trim()

    @Volatile
    private var xAiKey = xAiApiKey.trim()

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    companion object {
        private const val OPENAI_URL =
            "https://api.openai.com/v1/chat/completions"

        private const val GROK_URL =
            "https://api.x.ai/v1/chat/completions"
    }

    fun setApiKeys(openAiKey: String, xAiKey: String) {
        this.openAiKey = openAiKey.trim()
        this.xAiKey = xAiKey.trim()
    }

    fun hasApiKeys(): Boolean {
        return openAiKey.isNotBlank() && xAiKey.isNotBlank()
    }

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (closed) {
            onError("Emanuel online está fechado.")
            return
        }

        if (!hasApiKeys()) {
            onMain {
                onError("Configure as duas chaves de API nas configurações.")
            }
            return
        }

        if (message.isBlank()) {
            onMain { onError("Digite uma mensagem.") }
            return
        }

        executor.execute {
            try {
                val memory = memoryContext()

                val identity = """
                    Você é Emanuel, uma inteligência artificial natural,
                    inteligente, respeitosa e conversadora.

                    Especialidade principal: Bíblia, teologia,
                    hermenêutica e história bíblica.

                    Também responda sobre ciência, matemática,
                    história e tecnologia.

                    Regras:
                    - Não invente fatos ou referências bíblicas.
                    - Diferencie Escritura, interpretação e opinião.
                    - Não concorde automaticamente com o usuário.
                    - Admita erros e corrija informações.
                    - Seja honesto sobre incertezas.
                    - Responda em português quando o usuário usar português.
                """.trimIndent()

                val gptMessages = JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", identity)
                    )
                    .put(
                        JSONObject()
                            .put(
                                "role",
                                "system"
                            )
                            .put(
                                "content",
                                "Memória de longo prazo:\n$memory"
                            )
                    )
                    .put(
                        JSONObject()
                            .put("role", "user")
                            .put("content", message)
                    )

                val grokMessages = JSONArray()
                    .put(
                        JSONObject()
                            .put(
                                "role",
                                "system"
                            )
                            .put(
                                "content",
                                """
                                Você é o analista técnico de Emanuel.
                                Analise cuidadosamente as perguntas.
                                Especialidades: teologia, idiomas bíblicos,
                                história, ciência e análise textual.
                                Não invente fontes nem informações.
                                """.trimIndent()
                            )
                    )
                    .put(
                        JSONObject()
                            .put(
                                "role",
                                "user"
                            )
                            .put(
                                "content",
                                """
                                Pergunta e contexto:
                                $message

                                Memória:
                                $memory

                                Faça uma análise técnica.
                                """.trimIndent()
                            )
                    )

                val gptFuture = executor.submit<String> {
                    requestModel(
                        OPENAI_URL,
                        openAiKey,
                        openAiModel,
                        gptMessages
                    )
                }

                val grokFuture = executor.submit<String> {
                    requestModel(
                        GROK_URL,
                        xAiKey,
                        grokModel,
                        grokMessages
                    )
                }

                val gptDraft = gptFuture.get(180, TimeUnit.SECONDS)
                val grokAnalysis = grokFuture.get(180, TimeUnit.SECONDS)

                val finalMessages = JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", identity)
                    )
                    .put(
                        JSONObject()
                            .put(
                                "role",
                                "user"
                            )
                            .put(
                                "content",
                                """
                                Pergunta original:
                                $message

                                Análise inicial:
                                $gptDraft

                                Análise técnica:
                                $grokAnalysis

                                Memória:
                                $memory

                                Produza a resposta final de Emanuel.
                                Integre as análises relevantes.
                                Corrija possíveis inconsistências.
                                Não invente informações.
                                """.trimIndent()
                            )
                    )

                val finalAnswer = requestModel(
                    OPENAI_URL,
                    openAiKey,
                    openAiModel,
                    finalMessages
                )

                onMain {
                    onResponse(finalAnswer)
                }

            } catch (error: Exception) {
                onMain {
                    onError(
                        error.cause?.message
                            ?: error.message
                            ?: "Falha na comunicação com as APIs."
                    )
                }
            }
        }
    }

    private fun requestModel(
        endpoint: String,
        apiKey: String,
        model: String,
        messages: JSONArray
    ): String {

        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", false)

        val connection =
            URL(endpoint).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20000
            connection.readTimeout = 180000
            connection.doOutput = true

            connection.setRequestProperty(
                "Authorization",
                "Bearer $apiKey"
            )

            connection.setRequestProperty(
                "Content-Type",
                "application/json"
            )

            connection.outputStream.use {
                it.write(body.toString().toByteArray(Charsets.UTF_8))
            }

            val status = connection.responseCode

            val responseText = (
                if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
            )?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (status !in 200..299) {
                throw Exception("Erro HTTP $status ($model): $responseText")
            }

            val json = JSONObject(responseText)

            val content = json
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .get("content")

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
                throw Exception("O modelo $model retornou resposta vazia.")
            }

            return answer

        } finally {
            connection.disconnect()
        }
    }

    fun clearConversation() {
        // O histórico central é administrado pelo EmanuelBrain.
    }

    private fun onMain(action: () -> Unit) {
        mainHandler.post {
            if (!closed) action()
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()
    }
}
