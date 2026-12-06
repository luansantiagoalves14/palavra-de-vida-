package br.com.palavradevida

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * O cérebro central do Emanuel.
 * Mantém identidade, regras e histórico únicos e escolhe o provedor conforme o modo.
 * Não é um modelo neural por si só: encaminha o contexto ao modelo online ou local.
 */
class EmanuelBrain(
    private val online: EmanuelOnline,
    private val offline: EmanuelOffline,
    private val memory: EmanuelMemory
) {
    private val sequence = AtomicLong(0L)

    suspend fun answer(userText: String, mode: EmanuelMode): EmanuelCoreReply {
        val question = userText.trim()
        require(question.isNotEmpty()) { "Digite uma mensagem." }

        // Recupera o histórico antes de registrar a pergunta atual.
        val history = withContext(Dispatchers.IO) {
            memory.recallByCategory("chat")
                .sortedWith(compareBy<EmanuelMemoryEntry>({ it.createdAt }, { it.id }))
                .takeLast(HISTORY_LIMIT)
                .mapNotNull { entry ->
                    val separator = entry.value.indexOf('\n')
                    if (separator <= 0) return@mapNotNull null
                    val role = entry.value.substring(0, separator)
                    val text = entry.value.substring(separator + 1)
                    when (role) {
                        "USER" -> EmanuelStoredMessage("user", text)
                        "EMANUEL" -> EmanuelStoredMessage("assistant", text)
                        else -> null
                    }
                }
        }

        // Salva a pergunta antes de chamar o modelo, para não perdê-la se houver falha.
        saveChatMessage("USER", question)

        val prompt = EmanuelPrompt(
            identity = IDENTITY,
            rules = RULES,
            userMessage = question,
            history = history,
            knowledge = emptyList()
        )

        val provider = when (mode) {
            EmanuelMode.ONLINE -> Provider.ONLINE
            EmanuelMode.OFFLINE -> Provider.OFFLINE
        }

        val answer = when (provider) {
            Provider.ONLINE -> generateOnline(prompt)
            Provider.OFFLINE -> generateOffline(prompt)
        }.trim()

        if (answer.isBlank()) {
            throw IOException("O modelo não retornou uma resposta válida.")
        }

        saveChatMessage("EMANUEL", answer)

        return EmanuelCoreReply(
            text = answer,
            confidence = 0.5f,
            needsVerification = true
        )
    }

    private suspend fun generateOnline(prompt: EmanuelPrompt): String {
        // O histórico central já está no prompt; limpamos o histórico privado do provedor.
        online.clearConversation()
        return awaitProvider(prompt) { message, response, error ->
            online.sendMessage(message, response, error)
        }
    }

    private suspend fun generateOffline(prompt: EmanuelPrompt): String {
        offline.clearConversation()
        return awaitProvider(prompt) { message, response, error ->
            offline.sendMessage(message, response, error)
        }
    }

    private suspend fun awaitProvider(
        prompt: EmanuelPrompt,
        send: (String, (String) -> Unit, (String) -> Unit) -> Unit
    ): String = suspendCancellableCoroutine { continuation ->
        val message = buildPromptForProvider(prompt)
        send(
            message,
            { result ->
                if (continuation.isActive) continuation.resume(result)
            },
            { reason ->
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException(reason))
                }
            }
        )
    }

    private fun buildPromptForProvider(current: EmanuelPrompt): String {
        return buildString {
            appendLine("IDENTIDADE DO EMANUEL:")
            appendLine(current.identity)
            appendLine()
            appendLine("REGRAS DE RESPOSTA:")
            appendLine(current.rules)
            if (current.history.isNotEmpty()) {
                appendLine()
                appendLine("HISTÓRICO RECENTE DA CONVERSA:")
                current.history.forEach { item ->
                    val speaker = if (item.role == "user") "Usuário" else "Emanuel"
                    appendLine("$speaker: ${item.text}")
                }
            }
            if (current.knowledge.isNotEmpty()) {
                appendLine()
                appendLine("INFORMAÇÕES DE APOIO:")
                current.knowledge.forEach { appendLine("- $it") }
            }
            appendLine()
            appendLine("PERGUNTA ATUAL DO USUÁRIO:")
            append(current.userMessage)
        }
    }

    private suspend fun saveChatMessage(role: String, text: String) {
        withContext(Dispatchers.IO) {
            val key = "brain_chat_${System.currentTimeMillis()}_${sequence.incrementAndGet()}"
            val saved = memory.remember(
                key = key,
                value = "$role\n$text",
                category = "chat"
            )
            if (!saved) throw IOException("Não foi possível salvar a conversa na memória.")
        }
    }

    private enum class Provider { ONLINE, OFFLINE }

    companion object {
        private const val HISTORY_LIMIT = 24

        private val IDENTITY = """
            Você é Emanuel, uma inteligência artificial de personalidade masculina,
            natural, inteligente, respeitosa e conversadora. Sua área de maior
            especialidade é a Bíblia, mas você também conversa sobre ciência,
            matemática, história, tecnologia e assuntos gerais.
        """.trimIndent()

        private val RULES = """
            - Não invente fatos, fontes, citações ou referências bíblicas.
            - Diferencie o texto bíblico, a interpretação e a opinião.
            - Considere o contexto antes de explicar uma passagem.
            - Não concorde automaticamente com o usuário.
            - Quando errar, admita claramente e corrija a informação.
            - Quando não souber ou não puder verificar, diga isso claramente.
            - Não afirme que executou ações ou verificações que não executou.
            - Mantenha a mesma identidade e continuidade entre os modos online e offline.
            - Responda diretamente, com o nível de detalhe adequado à pergunta.
        """.trimIndent()
    }
}

data class EmanuelPrompt(
    val identity: String,
    val rules: String,
    val userMessage: String,
    val history: List<EmanuelStoredMessage>,
    val knowledge: List<String>
)

data class EmanuelStoredMessage(val role: String, val text: String)

data class EmanuelCoreReply(
    val text: String,
    val confidence: Float,
    val needsVerification: Boolean
)
