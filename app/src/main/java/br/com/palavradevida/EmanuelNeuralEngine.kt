package br.com.palavradevida

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Adaptador neural local do Emanuel para um servidor compatível com a API
 * Chat Completions da llama.cpp.
 *
 * IMPORTANTE:
 * - Este arquivo NÃO contém pesos de uma rede neural.
 * - O modelo precisa estar instalado e o servidor local precisa estar ativo.
 * - O endpoint padrão pressupõe llama-server na porta 8080.
 */
class EmanuelNeuralEngine(
    private val endpoint: String = "http://127.0.0.1:8080/v1/chat/completions",
    private val modelName: String = "local-model",
    private val bearerToken: String? = null,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 120_000,
    private val maxTokens: Int = 900,
    private val temperature: Double = 0.65
) : EmanuelLanguageEngine {

    override suspend fun generate(prompt: EmanuelPrompt): EmanuelGeneratedText =
        withContext(Dispatchers.IO) {
            var connection: HttpURLConnection? = null

            try {
                val messages = JSONArray()

                messages.put(
                    JSONObject()
                        .put("role", "system")
                        .put("content", buildSystemPrompt(prompt))
                )

                // Mantém apenas as mensagens recentes para limitar o contexto.
                prompt.history.takeLast(12).forEach { item ->
                    val role = if (item.role.equals("user", ignoreCase = true)) {
                        "user"
                    } else {
                        "assistant"
                    }

                    messages.put(
                        JSONObject()
                            .put("role", role)
                            .put("content", item.text)
                    )
                }

                messages.put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", prompt.userMessage)
                )

                val body = JSONObject()
                    .put("model", modelName)
                    .put("messages", messages)
                    .put("temperature", temperature)
                    .put("max_tokens", maxTokens)
                    .put("stream", false)

                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Accept", "application/json")
                    bearerToken
                        ?.takeIf { it.isNotBlank() }
                        ?.let { setRequestProperty("Authorization", "Bearer $it") }
                }

                connection.outputStream.use { output ->
                    output.write(body.toString().toByteArray(Charsets.UTF_8))
                    output.flush()
                }

                val status = connection.responseCode
                val responseStream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val responseText = responseStream?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText()
                }.orEmpty()

                if (status !in 200..299) {
                    val detail = responseText.take(500)
                    return@withContext EmanuelGeneratedText(
                        text = "O modelo local respondeu com erro HTTP $status. $detail",
                        confidence = 0.0f,
                        needsVerification = true
                    )
                }

                val json = JSONObject(responseText)
                val choices = json.optJSONArray("choices")
                val firstChoice = choices?.optJSONObject(0)
                val message = firstChoice?.optJSONObject("message")
                val answer = message?.optString("content").orEmpty().trim()

                if (answer.isBlank()) {
                    EmanuelGeneratedText(
                        text = "O servidor local respondeu, mas não retornou texto. Verifique o modelo e o formato da resposta.",
                        confidence = 0.0f,
                        needsVerification = true
                    )
                } else {
                    // A API não fornece uma medida confiável de certeza.
                    // Por isso não fingimos conhecer a confiança do modelo.
                    EmanuelGeneratedText(
                        text = answer,
                        confidence = 0.5f,
                        needsVerification = true
                    )
                }
            } catch (error: Exception) {
                EmanuelGeneratedText(
                    text = "Não consegui acessar o modelo neural local: " +
                        (error.message ?: error.javaClass.simpleName),
                    confidence = 0.0f,
                    needsVerification = true
                )
            } finally {
                connection?.disconnect()
            }
        }

    private fun buildSystemPrompt(prompt: EmanuelPrompt): String {
        val knowledgeText = if (prompt.knowledge.isEmpty()) {
            "Nenhuma fonte externa foi recuperada. Não afirme que consultou fontes."
        } else {
            prompt.knowledge.mapIndexed { index, item ->
                "[${index + 1}] $item"
            }.joinToString("\n")
        }

        return buildString {
            appendLine(prompt.identity)
            appendLine()
            appendLine(prompt.rules)
            appendLine()
            appendLine("CONHECIMENTO RECUPERADO:")
            appendLine(knowledgeText)
            appendLine()
            append(
                "Se houver conflito entre uma afirmação e as fontes fornecidas, " +
                    "explique a divergência. Não invente referências nem alegue " +
                    "certeza que não pode justificar."
            )
        }
    }
}
