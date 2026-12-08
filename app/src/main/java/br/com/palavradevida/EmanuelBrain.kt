
package br.com.palavradevida

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class EmanuelBrain(
    context: Context,
    private val online: EmanuelOnline,
    private val offline: EmanuelOffline,
    private val memory: EmanuelMemory
) {

    private val appContext = context.applicationContext
    private val sequence = AtomicLong(0)

    companion object {
        private const val MAX_RESEARCH_CHARS = 900
        private const val MAX_QUESTION_CHARS = 350
        private const val MAX_HISTORY_CHARS = 100
        private const val MAX_HISTORY = 2
    }

    private val identity = """
        Você é Emanuel, assistente de inteligência artificial.
        Sua especialidade é Bíblia e teologia.
        Também responde sobre ciência, matemática, história e tecnologia.
        Seja natural, direto e respeitoso.
        Não invente fatos ou fontes.
        Diferencie fatos de interpretações.
        Se não souber, admita.
        Preserve sua identidade online e offline.
    """.trimIndent()

    private val researchPattern = Regex(
        """^(?:por favor[, ]*)?(?:pesquise(?: na internet| na wikipedia)?|pesquisa(?: na internet| na wikipedia)?|faça uma pesquisa(?: na internet| na wikipedia)?|procure(?: na internet| na wikipedia)?|busque(?: na internet| na wikipedia)?|investigue(?: na internet| na wikipedia)?)\s*(?:sobre\s+|a respeito de\s+)?(.*)$""",
        RegexOption.IGNORE_CASE
    )

    private val subjectPatterns = listOf(
        Regex("""^(?:me fala|fale|me conte|conte|explique|quem foi|quem é|o que é|o que foi|como funciona|qual foi|qual é)\s+(?:sobre\s+)?(.+)$""", RegexOption.IGNORE_CASE)
    )

    suspend fun answer(
        userText: String,
        mode: EmanuelMode
    ): EmanuelCoreReply {

        val question = userText.trim()
        require(question.isNotEmpty()) { "Digite uma mensagem." }

        val history = withContext(Dispatchers.IO) {
            memory.recallByCategory("chat")
                .sortedWith(compareBy<EmanuelMemoryEntry>({ it.createdAt }, { it.id }))
                .takeLast(24)
                .mapNotNull { entry ->
                    val separator = entry.value.indexOf('\n')
                    if (separator <= 0) return@mapNotNull null

                    val role = entry.value.substring(0, separator)
                    val content = entry.value.substring(separator + 1)

                    when (role) {
                        "USER" -> "Usuário: ${content.take(MAX_HISTORY_CHARS)}"
                        "EMANUEL" -> "Emanuel: ${content.take(MAX_HISTORY_CHARS)}"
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

        val response = if (researchQuery != null) {
            if (hasInternet()) {
                try {
                    requestOnline(question, researchQuery, history)
                } catch (e: Exception) {
                    requestOffline(
                        buildPrompt(
                            question,
                            history,
                            extra = "A pesquisa online falhou: ${e.message}. " +
                                "Responda com seu conhecimento local e avise que não conseguiu pesquisar."
                        )
                    )
                }
            } else {
                requestOffline(
                    buildPrompt(
                        question,
                        history,
                        extra = "Não há conexão com a internet. Responda com seu conhecimento local e avise que não conseguiu pesquisar."
                    )
                )
            }
        } else {
            requestOffline(buildPrompt(question, history))
        }.trim()

        if (response.isBlank()) {
            throw IOException("Emanuel não retornou uma resposta.")
        }

        saveMessage("EMANUEL", response)

        return EmanuelCoreReply(
            text = response,
            confidence = 0.5f,
            needsVerification = researchQuery != null
        )
    }

    private fun hasInternet(): Boolean {
        val manager = appContext.getSystemService(
            Context.CONNECTIVITY_SERVICE
        ) as ConnectivityManager

        val network = manager.activeNetwork ?: return false
        val capabilities = manager.getNetworkCapabilities(network) ?: return false

        return capabilities.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_INTERNET
        ) && capabilities.hasCapability(
            NetworkCapabilities.NET_CAPABILITY_VALIDATED
        )
    }

    private fun extractResearchQuery(question: String): String? {
        val normalized = question.trim().lowercase(Locale.ROOT)

        val explicit = researchPattern.matchEntire(normalized)
        if (explicit != null) {
            return explicit.groupValues[1].trim().takeIf { it.isNotBlank() }
                ?: throw IOException("Informe o assunto que Emanuel deve pesquisar.")
        }

        for (pattern in subjectPatterns) {
            val match = pattern.matchEntire(normalized) ?: continue
            val subject = match.groupValues[1].trim()
            if (subject.isNotBlank()) return subject
        }

        return null
    }

    private suspend fun requestOnline(
        question: String,
        researchQuery: String,
        history: List<String>
    ): String {
        val research = awaitResponse { success, failure ->
            online.sendMessage(researchQuery, success, failure)
        }

        if (research.isBlank()) {
            throw IOException("A pesquisa online não retornou informações.")
        }

        return requestOffline(
            buildPrompt(
                question,
                history,
                research = research.take(MAX_RESEARCH_CHARS)
            )
        )
    }

    private suspend fun requestOffline(prompt: String): String {
        offline.clearConversation()

        val response = awaitResponse { success, failure ->
            offline.sendMessage(prompt, success, failure)
        }

        if (response.startsWith("ERRO_NATIVE:")) {
            throw IOException(response)
        }

        return response
    }

    private fun buildPrompt(
        question: String,
        history: List<String>,
        research: String? = null,
        extra: String? = null
    ): String = buildString {
        appendLine(identity)

        if (history.isNotEmpty()) {
            appendLine()
            appendLine("CONTEXTO RECENTE:")
            history.forEach { appendLine(it) }
        }

        if (!research.isNullOrBlank()) {
            appendLine()
            appendLine("RESULTADOS DA PESQUISA:")
            appendLine(research)
            appendLine("Use os resultados como referência. Não invente fontes.")
        }

        if (!extra.isNullOrBlank()) {
            appendLine()
            appendLine(extra)
        }

        appendLine()
        appendLine("PERGUNTA:")
        appendLine(question.take(MAX_QUESTION_CHARS))
        appendLine()
        append("Responda diretamente e com clareza.")
    }

    private suspend fun awaitResponse(
        send: ((String) -> Unit, (String) -> Unit) -> Unit
    ): String = suspendCancellableCoroutine { continuation ->
        send(
            { result ->
                if (continuation.isActive) continuation.resume(result)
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

            if (!saved) throw IOException("Não foi possível salvar a conversa.")
        }
    }
}
