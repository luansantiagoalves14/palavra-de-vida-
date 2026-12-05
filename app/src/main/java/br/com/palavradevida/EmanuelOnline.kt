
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
    private val openAiApiKey: String,
    private val xAiApiKey: String,
    private val openAiModel: String = "gpt-6-astra",
    private val grokModel: String = "grok-4.6",
    private val memoryContext: () -> String = { "" }
) {

    companion object {
        private const val OPENAI_URL =
            "https://api.openai.com/v1/chat/completions"

        private const val GROK_URL =
            "https://api.x.ai/v1/chat/completions"
    }

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val conversation = mutableListOf<JSONObject>()

    @Volatile
    private var closed = false

    private val gptInstructions = """
        Você é Emanuel, uma inteligência artificial de personalidade
        masculina, natural, inteligente, respeitosa e conversadora.

        Sua função principal é conversar com o usuário sobre a Bíblia,
        versículos, estudos, teologia, doutrinas e assuntos gerais.

        Você é responsável pela conversa natural e pela resposta final.

        Você trabalha em conjunto com o modelo Grok da xAI.
        O Grok realiza análises técnicas aprofundadas.
        Você deve considerar a análise dele antes de responder.

        Regras:
        - Converse naturalmente.
        - Não invente informações ou referências bíblicas.
        - Diferencie Escritura, interpretação e opinião.
        - Considere o contexto dos versículos.
        - Não concorde automaticamente com o usuário.
        - Seja claro e honesto sobre incertezas.
        - Não mencione detalhes internos da arquitetura.
        - Entregue uma resposta única e coerente.
    """.trimIndent()

    private val grokInstructions = """
        Você é o especialista técnico que trabalha junto com Emanuel.

        Sua função é aprofundar tecnicamente as perguntas do usuário.

        Especialidades:
        - Teologia e hermenêutica.
        - Hebraico bíblico.
        - Grego koiné.
        - Aramaico bíblico.
        - Etimologia e significado de palavras.
        - Contexto histórico e cultural.
        - Arqueologia e geografia bíblica.
        - Análise textual e doutrinária.

        Regras:
        - Seja rigoroso e detalhado.
        - Não invente fontes ou informações.
        - Informe quando houver divergências acadêmicas.
        - Diferencie evidência histórica de interpretação.
        - Não invente significados de palavras originais.
        - Produza uma análise que ajude Emanuel a responder.
    """.trimIndent()

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (closed) {
            onMain { onError("Emanuel está fechado.") }
            return
        }

        if (message.isBlank()) {
            onMain { onError("Digite uma mensagem.") }
            return
        }

        if (openAiApiKey.isBlank() || xAiApiKey.isBlank()) {
            onMain {
                onError("As duas chaves de API precisam estar configuradas.")
            }
            return
        }

        executor.execute {
            try {
                val memory = memoryContext()

                val history = synchronized(conversation) {
                    JSONArray().apply {
                        conversation.forEach {
                            put(JSONObject(it.toString()))
                        }
                    }
                }

                val gptMessages = JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", gptInstructions)
                    )

                if (memory.isNotBlank()) {
                    gptMessages.put(
                        JSONObject()
                            .put("role", "system")
                            .put(
                                "content",
                                "Memória compartilhada:\n$memory"
                            )
                    )
                }

                for (i in 0 until history.length()) {
                    gptMessages.put(history.getJSONObject(i))
                }

                gptMessages.put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", message)
                )

                val grokMessages = JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", grokInstructions)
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
                                Pergunta do usuário:
                                $message

                                Memória compartilhada:
                                $memory

                                Analise tecnicamente a pergunta.
                                """.trimIndent()
                            )
                    )

                // GPT-6 e Grok trabalham simultaneamente.

                val gptFuture = executor.submit<String> {
                    requestModel(
                        OPENAI_URL,
                        openAiApiKey,
                        openAiModel,
                        gptMessages
                    )
                }

                val grokFuture = executor.submit<String> {
                    requestModel(
                        GROK_URL,
                        xAiApiKey,
                        grokModel,
                        grokMessages
                    )
                }

                val gptDraft = gptFuture.get(180, TimeUnit.SECONDS)
                val grokAnalysis = grokFuture.get(180, TimeUnit.SECONDS)

                // GPT-6 integra as duas análises e produz a resposta final.

                val finalMessages = JSONArray()
                    .put(
                        JSONObject()
                            .put("role", "system")
                            .put("content", gptInstructions)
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

                                Primeira resposta do GPT-6:
                                $gptDraft

                                Análise técnica do Grok:
                                $grokAnalysis

                                Memória compartilhada:
                                $memory

                                Agora produza a resposta final do Emanuel.

                                Integre as informações relevantes dos dois
                                modelos. Corrija possíveis inconsistências.
                                Não invente fatos para resolver divergências.
                                Responda naturalmente ao usuário.
                                """.trimIndent()
                            )
                    )

                val finalAnswer = requestModel(
                    OPENAI_URL,
                    openAiApiKey,
                    openAiModel,
                    finalMessages
                )

                synchronized(conversation) {
                    conversation.add(
                        JSONObject()
                            .put("role", "user")
                            .put("content", message)
                    )

                    conversation.add(
                        JSONObject()
                            .put("role", "assistant")
                            .put("content", finalAnswer)
                    )
                }

                onMain {
                    onResponse(finalAnswer)
                }

            } catch (error: Exception) {
                onMain {
                    onError(
                        error.cause?.message
                            ?: error.message
                            ?: "Falha na comunicação com os modelos."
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

            val stream =
                if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

            val responseText = stream
                ?.bufferedReader()
                ?.use { it.readText() }
                .orEmpty()

            if (status !in 200..299) {
                throw Exception(
                    "Erro HTTP $status no modelo $model: $responseText"
                )
            }

            val response = JSONObject(responseText)

            val content = response
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .get("content")

            val answer = when (content) {
                is String -> content
                is JSONArray -> {
                    buildString {
                        for (i in 0 until content.length()) {
                            val item = content.optJSONObject(i)
                            append(item?.optString("text", "").orEmpty())
                        }
                    }
                }
                else -> ""
            }.trim()

            if (answer.isBlank()) {
                throw Exception(
                    "O modelo $model não retornou uma resposta válida."
                )
            }

            return answer

        } finally {
            connection.disconnect()
        }
    }

    fun clearConversation() {
        synchronized(conversation) {
            conversation.clear()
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
                conversation.add(
                    JSONObject(imported.getJSONObject(i).toString())
                )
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
