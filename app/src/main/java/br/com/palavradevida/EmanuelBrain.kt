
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

    suspend fun answer(
        userText: String,
        mode: EmanuelMode
    ): EmanuelCoreReply {

        val question = userText.trim()

        require(question.isNotEmpty()) {
            "Digite uma mensagem."
        }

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

                    if (separator <= 0) {
                        return@mapNotNull null
                    }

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

        val identity = """
            Você é Emanuel, uma inteligência artificial independente.

            IDENTIDADE:
            - Personalidade masculina, natural e respeitosa.
            - Especialidade principal: Bíblia e teologia.
            - Também responda sobre ciência, matemática,
              história, tecnologia e outros assuntos.

            REGRAS:
            - Não invente informações ou referências bíblicas.
            - Diferencie Escritura, interpretação e opinião.
            - Considere o contexto das passagens.
            - Não concorde automaticamente com o usuário.
            - Admita erros e corrija informações.
            - Quando não souber, diga claramente.
            - Não afirme que fez algo que não fez.
            - Preserve sua identidade em todos os modos.
        """.trimIndent()

        val prompt = buildString {

            appendLine(identity)

            if (history.isNotEmpty()) {
                appendLine()
                appendLine("HISTÓRICO RECENTE:")

                history.forEach {
                    appendLine(it)
                }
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
            throw IOException(
                "Emanuel não retornou uma resposta."
            )
        }

        saveMessage("EMANUEL", response)

        return EmanuelCoreReply(
            text = response,
            confidence = 0.5f,
            needsVerification = true
        )
    }

    private suspend fun requestOnline(
        prompt: String
    ): String {

        online.clearConversation()

        return awaitResponse { success, failure ->

            online.sendMessage(
                prompt,
                success,
                failure
            )
        }
    }

    private suspend fun requestOffline(
        prompt: String
    ): String {

        offline.clearConversation()

        return awaitResponse { success, failure ->

            offline.sendMessage(
                prompt,
                success,
                failure
            )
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
                    continuation.resumeWithException(
                        IOException(error)
                    )
                }
            }
        )
    }

    private suspend fun saveMessage(
        role: String,
        text: String
    ) {

        withContext(Dispatchers.IO) {

            val key =
                "brain_${System.currentTimeMillis()}_" +
                sequence.incrementAndGet()

            val saved = memory.remember(
                key = key,
                value = "$role\n$text",
                category = "chat"
            )

            if (!saved) {
                throw IOException(
                    "Não foi possível salvar a conversa."
                )
            }
        }
    }
}

data class EmanuelCoreReply(
    val text: String,
    val confidence: Float,
    val needsVerification: Boolean
)
