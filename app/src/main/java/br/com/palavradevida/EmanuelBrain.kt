
package br.com.palavradevida

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class EmanuelBrain(
    private val online: EmanuelOnline,
    private val offline: EmanuelOffline,
    private val memory: EmanuelMemory
) {

    private val sequence = AtomicLong(0)

    companion object {
        private const val MAX_HISTORY = 2
        private const val MAX_RESEARCH_CHARS = 900
        private const val MAX_QUESTION_CHARS = 350
        private const val MAX_HISTORY_CHARS = 100
    }

    private val identity = """
        Você é Emanuel, assistente de inteligência artificial.
        Sua especialidade é Bíblia e teologia.
        Também responde sobre ciência, matemática, história e tecnologia.
        Seja natural, direto e respeitoso.
        Analise a pergunta antes de responder.
        Não invente fatos ou fontes.
        Diferencie fatos de interpretações.
        Se não souber, admita.
        Preserve sua identidade online e offline.
    """.trimIndent()

    private val researchPattern = Regex(
        """^(?:por favor[, ]*)?(?:pesquise(?: na internet| na wikipedia)?|pesquisa(?: na internet| na wikipedia)?|faça uma pesquisa(?: na internet| na wikipedia)?|procure(?: na internet| na wikipedia)?|busque(?: na internet| na wikipedia)?|investigue(?: na internet| na wikipedia)?)\s*(?:sobre\s+|a respeito de\s+)?(.*)$""",
        RegexOption.IGNORE_CASE
    )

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
                    val content = entry.value.substring(separator + 1)

                    when (role) {
                        "USER" ->
                            "Usuário: ${content.take(MAX_HISTORY_CHARS)}"

                        "EMANUEL" ->
                            "Emanuel: ${content.take(MAX_HISTORY_CHARS)}"

                        else -> null
                    }
                }
                .takeLast(MAX_HISTORY)
        }

        saveMessage("USER", question)

        val researchQuery = if (mode == EmanuelMode.ONLINE) {
            extractResearchQuery(question)
        } else {
            null
        }

        val response = when (mode) {

            EmanuelMode.ONLINE -> {
                if (researchQuery != null) {
                    requestOnline(
                        question,
                        researchQuery,
                        history
                    )
                } else {
                    requestOffline(
                        buildPrompt(question, history)
                    )
                }
            }

            EmanuelMode.OFFLINE -> {
                requestOffline(
                    buildPrompt(question, history)
                )
            }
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
            needsVerification = researchQuery != null
        )
    }

    private fun extractResearchQuery(question: String): String? {
        val normalized = question.trim()
            .lowercase(Locale.ROOT)

        val match = researchPattern.matchEntire(normalized)
            ?: return null

        val query = match.groupValues[1].trim()

        if (query.isBlank()) {
            throw IOException(
                "Informe o assunto que Emanuel deve pesquisar."
            )
        }

        return query
    }

    private suspend fun requestOnline(
        question: String,
        researchQuery: String,
        history: List<String>
    ): String {

        val research = awaitResponse { success, failure ->
            online.sendMessage(
                researchQuery,
                success,
                failure
            )
        }

        if (research.isBlank()) {
            throw IOException(
                "A pesquisa online não retornou informações."
            )
        }

        val prompt = buildPrompt(
            question = question,
            history = history,
            research = research.take(MAX_RESEARCH_CHARS)
        )

        return requestOffline(prompt)
    }

    private suspend fun requestOffline(
        prompt: String
    ): String {

        offline.clearConversation()

        val response = awaitResponse { success, failure ->
            offline.sendMessage(
                prompt,
                success,
                failure
            )
        }

        if (response.startsWith("ERRO_NATIVE:")) {
            throw IOException(response)
        }

        return response
    }

    private fun buildPrompt(
        question: String,
        history: List<String>,
        research: String? = null
    ): String {

        return buildString {

            appendLine(identity)

            if (history.isNotEmpty()) {
                appendLine()
                appendLine("CONTEXTO RECENTE:")

                history.forEach {
                    appendLine(it)
                }
            }

            if (!research.isNullOrBlank()) {
                appendLine()
                appendLine("RESULTADOS DA PESQUISA:")
                appendLine(research)
                appendLine()
                appendLine(
                    "Responda usando os resultados como referência. " +
                    "Não invente informações nem fontes. " +
                    "Se os resultados forem insuficientes, informe isso."
                )
            }

            appendLine()
            appendLine("PERGUNTA:")
            appendLine(question.take(MAX_QUESTION_CHARS))

            appendLine()
            append(
                "Responda diretamente e com clareza."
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
