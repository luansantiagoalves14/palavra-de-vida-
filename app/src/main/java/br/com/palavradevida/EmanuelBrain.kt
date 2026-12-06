package br.com.palavradevida

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class EmanuelBrain(
    private val online: EmanuelOnline,
    private val offline: EmanuelOffline,
    private val memory: EmanuelMemory
) {
    private val sequence = AtomicLong(0)

    fun updateOnlineApiKeys(openAiKey: String, xAiKey: String) {
        online.setApiKeys(openAiKey, xAiKey)
    }

    suspend fun answer(
        userText: String,
        mode: EmanuelMode
    ): EmanuelCoreReply {

        val question = userText.trim()
        require(question.isNotEmpty()) { "Digite uma mensagem." }

        val history = withContext(Dispatchers.IO) {
            memory.recallByCategory("chat")
                .sortedWith(
                    compareBy<EmanuelMemoryEntry>(
                        { it.createdAt },
                        { it.id }
                    )
                )
                .takeLast(24)
                .mapNotNull { entry ->
                    val separator = entry.value.indexOf('\n')
                    if (separator <= 0) return@mapNotNull null

                    val role = entry.value.substring(0, separator)
                    val text = entry.value.substring(separator + 1)

                    when (role) {
                        "USER" -> "Usuário: $text"
                        "EMANUEL" -> "Emanuel: $text"
                        else -> null
                    }
                }
        }

        saveMessage("USER", question)

        val prompt = buildString {
            appendLine("IDENTIDADE:")
            appendLine(
                "Você é Emanuel, uma IA de personalidade masculina, " +
                "natural, inteligente e respeitosa."
            )
            appendLine(
                "Sua especialidade principal é a Bíblia, " +
                "mas você também domina assuntos gerais."
            )

            appendLine()
            appendLine("REGRAS:")
            appendLine("- Não invente informações ou referências bíblicas.")
            appendLine("- Diferencie Escritura, interpretação e opinião.")
            appendLine("- Considere o contexto das passagens.")
            appendLine("- Não concorde automaticamente com o usuário.")
            appendLine("- Quando errar, admita e corrija.")
            appendLine("- Quando não souber, diga claramente.")
            appendLine("- Não afirme que fez algo que não fez.")
            appendLine("- Mantenha a mesma identidade nos dois modos.")

            if (history.isNotEmpty()) {
                appendLine()
                appendLine("HISTÓRICO RECENTE:")
                history.forEach { appendLine(it) }
            }

            appendLine()
            appendLine("PERGUNTA ATUAL:")
            append(question)
        }

        val response = when (mode) {
            EmanuelMode.ONLINE -> requestOnline(prompt)
            EmanuelMode.OFFLINE -> requestOffline(prompt)
        }.trim()

        if (response.isBlank()) {
            throw IOException("Emanuel não retornou uma resposta.")
        }

        saveMessage("EMANUEL", response)

        return EmanuelCoreReply(
            text = response,
            confidence = 0.5f,
            needsVerification = true
        )
    }

    private suspend fun requestOnline(prompt: String): String {
        online.clearConversation()

        return awaitResponse { success, failure ->
            online.sendMessage(prompt, success, failure)
        }
    }

    private suspend fun requestOffline(prompt: String): String {
        offline.clearConversation()

        return awaitResponse { success, failure ->
            offline.sendMessage(prompt, success, failure)
        }
    }

    private suspend fun awaitResponse(
        send: (
            (String) -> Unit,
            (String) -> Unit
        ) -> Unit
    ): String = suspendCancellableCoroutine { continuation ->

        send(
            { result ->
                if (continuation.isActive) {
                    continuation.resume(result)
                }
            },
            { error ->
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException(error))
                }
            }
        )
    }

    private suspend fun saveMessage(role: String, text: String) {
        withContext(Dispatchers.IO) {
            val key = "brain_${System.currentTimeMillis()}_${sequence.incrementAndGet()}"

            val saved = memory.remember(
                key = key,
                value = "$role\n$text",
                category = "chat"
            )

            if (!saved) {
                throw IOException("Não foi possível salvar a conversa.")
            }
        }
    }
}

data class EmanuelCoreReply(
    val text: String,
    val confidence: Float,
    val needsVerification: Boolean
)
