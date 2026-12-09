
package br.com.palavradevida

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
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
        private const val MAX_RESEARCH_CHARS = 3500
        private const val MAX_QUESTION_CHARS = 1200
        private const val MAX_HISTORY_CHARS = 350
        private const val MAX_HISTORY_MESSAGES = 8
    }

    private val identity = """
        Você é Emanuel, assistente de inteligência artificial do aplicativo Palavra de Vida.
        Sua especialidade é Bíblia e teologia.
        Também responde sobre ciência, matemática, história e tecnologia.
        Seja natural, direto e respeitoso.
        Não invente fatos, versículos, referências bíblicas ou fontes.
        Diferencie fatos, hipóteses e interpretações.
        Se não souber, admita.
        Preserve sua identidade nos modos online e offline.
        Quando receber resultados da Wikipedia, trate-os como fonte de consulta,
        não como verdade absoluta.
        Não afirme que consultou a Bíblia do aplicativo se o texto bíblico
        não tiver sido fornecido no contexto.
    """.trimIndent()

    private val researchPattern = Regex(
        """^(?:por favor[, ]*)?(?:pesquise(?: na internet| na wikipedia)?|pesquisa(?: na internet| na wikipedia)?|faça uma pesquisa(?: na internet| na wikipedia)?|procure(?: na internet| na wikipedia)?|busque(?: na internet| na wikipedia)?|investigue(?: na internet| na wikipedia)?)\s*(?:sobre\s+|a respeito de\s+)?(.*)$""",
        RegexOption.IGNORE_CASE
    )

    private val subjectPatterns = listOf(
        Regex(
            """^(?:me fala|fale|me conte|conte|explique|quem foi|quem é|o que é|o que foi|como funciona|qual foi|qual é)\s+(?:sobre\s+)?(.+)$""",
            RegexOption.IGNORE_CASE
        )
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
                    if (separator <= 0) return@mapNotNull null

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
                .takeLast(MAX_HISTORY_MESSAGES)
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
                    requestOnline(
                        question,
                        researchQuery,
                        history
                    )
                } catch (e: Exception) {
                    requestOffline(
                        buildPrompt(
                            question,
                            history,
                            extra = "A consulta à Wikipedia falhou: " +
                                "${e.message}. Responda com seu conhecimento " +
                                "local e informe que não conseguiu pesquisar."
                        )
                    )
                }
            } else {
                requestOffline(
                    buildPrompt(
                        question,
                        history,
                        extra = "Não há conexão validada com a internet. " +
                            "Responda com seu conhecimento local e informe " +
                            "que não conseguiu pesquisar."
                    )
                )
            }
        } else {
            requestOffline(
                buildPrompt(question, history)
            )
        }.trim()

        if (response.isBlank()) {
            throw IOException(
                "Emanuel não retornou uma resposta."
            )
        }

        saveMessage("EMANUEL", response)

        return EmanuelCoreReply(
            text = response,
            confidence = if (researchQuery != null) 0.65f else 0.5f,
            needsVerification = researchQuery != null
        )
    }

    private fun hasInternet(): Boolean {
        return try {
            val manager = appContext.getSystemService(
                Context.CONNECTIVITY_SERVICE
            ) as ConnectivityManager

            val network = manager.activeNetwork ?: return false

            val capabilities =
                manager.getNetworkCapabilities(network)
                    ?: return false

            capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_INTERNET
            ) && capabilities.hasCapability(
                NetworkCapabilities.NET_CAPABILITY_VALIDATED
            )
        } catch (_: Exception) {
            false
        }
    }

    private fun extractResearchQuery(
        question: String
    ): String? {

        val explicit = researchPattern.matchEntire(
            question.trim()
        )

        if (explicit != null) {
            return explicit.groupValues[1]
                .trim()
                .takeIf { it.isNotBlank() }
                ?: throw IOException(
                    "Informe o assunto que Emanuel deve pesquisar."
                )
        }

        for (pattern in subjectPatterns) {
            val match = pattern.matchEntire(question.trim())
                ?: continue

            val subject = match.groupValues[1].trim()

            if (subject.isNotBlank()) {
                return subject
            }
        }

        return null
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
                "A pesquisa na Wikipedia não retornou informações."
            )
        }

        return requestOffline(
            buildPrompt(
                question = question,
                history = history,
                research = research.take(MAX_RESEARCH_CHARS)
            )
        )
    }

    private suspend fun requestOffline(
        prompt: String
    ): String {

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
        research: String? = null,
        extra: String? = null
    ): String = buildString {

        appendLine(identity)

        if (history.isNotEmpty()) {
            appendLine()
            appendLine("CONTEXTO RECENTE DA CONVERSA:")

            history.forEach {
                appendLine(it)
            }
        }

        if (!research.isNullOrBlank()) {
            appendLine()
            appendLine("RESULTADOS DA PESQUISA NA WIKIPEDIA:")
            appendLine(research)

            appendLine(
                "Use somente informações sustentadas pelos resultados. " +
                    "A fonte consultada foi a Wikipedia em português."
            )
        }

        if (!extra.isNullOrBlank()) {
            appendLine()
            appendLine("OBSERVAÇÃO:")
            appendLine(extra)
        }

        appendLine()
        appendLine("PERGUNTA ATUAL:")
        appendLine(question.take(MAX_QUESTION_CHARS))

        appendLine()
        append(
            "Responda em português, diretamente e com clareza."
        )
    }

    private suspend fun awaitResponse(
        send: ((String) -> Unit, (String) -> Unit) -> Unit
    ): String = suspendCancellableCoroutine { continuation ->

        val completed = AtomicBoolean(false)

        try {
            send(
                { result ->
                    if (
                        completed.compareAndSet(false, true) &&
                        continuation.isActive
                    ) {
                        continuation.resume(result)
                    }
                },
                { error ->
                    if (
                        completed.compareAndSet(false, true) &&
                        continuation.isActive
                    ) {
                        continuation.resumeWithException(
                            IOException(error)
                        )
                    }
                }
            )
        } catch (e: Exception) {
            if (
                completed.compareAndSet(false, true) &&
                continuation.isActive
            ) {
                continuation.resumeWithException(e)
            }
        }
    }

    private suspend fun saveMessage(
        role: String,
        text: String
    ) {
        withContext(Dispatchers.IO) {

            val key =
                "brain_${System.currentTimeMillis()}_${sequence.incrementAndGet()}"

            val saved = memory.remember(
                key = key,
                value = "$role\n$text",
                category = "chat"
            )

            if (!saved) {
                throw IOException(
                    "Não foi possível salvar a conversa na memória."
                )
            }
        }
    }
}
