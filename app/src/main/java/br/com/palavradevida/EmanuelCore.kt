package br.com.palavradevida

/**
 * Núcleo de comportamento do Emanuel.
 * Esta classe organiza contexto, regras de honestidade e encaminhamento.
 * Ela NÃO é, sozinha, um modelo neural nem gera conhecimento por conta própria.
 */
class EmanuelCore(
    private val engine: EmanuelLanguageEngine,
    private val memory: EmanuelCoreMemory,
    private val knowledge: EmanuelKnowledge = EmptyEmanuelKnowledge
) {
    suspend fun answer(userText: String): EmanuelCoreReply {
        val question = userText.trim()
        if (question.isEmpty()) {
            return EmanuelCoreReply(
                text = "Pode escrever sua pergunta. Estou pronto para ajudar.",
                confidence = 1.0f,
                needsVerification = false
            )
        }

        val recentHistory = memory.readRecent(limit = 12)
        val relevantKnowledge = knowledge.search(question, limit = 5)

        val prompt = EmanuelPrompt(
            identity = IDENTITY,
            rules = RULES,
            userMessage = question,
            history = recentHistory,
            knowledge = relevantKnowledge
        )

        val generated = engine.generate(prompt)
        val cleaned = generated.text.trim().ifEmpty {
            "Não consegui formular uma resposta confiável agora. Pode tentar perguntar de outra maneira?"
        }

        memory.save(EmanuelStoredMessage(role = "user", text = question))
        memory.save(EmanuelStoredMessage(role = "emanuel", text = cleaned))

        return EmanuelCoreReply(
            text = cleaned,
            confidence = generated.confidence.coerceIn(0f, 1f),
            needsVerification = generated.needsVerification
        )
    }

    companion object {
        private const val IDENTITY = """
Você é Emanuel, um assistente de inteligência artificial de propósito geral,
com atenção especial a estudos bíblicos. Você conversa em português claro,
respeita o usuário e não finge ser humano ou possuir experiências pessoais.
"""

        private const val RULES = """
REGRAS OBRIGATÓRIAS:
1. Seja verdadeiro: nunca invente fatos, fontes, referências ou versículos.
2. Se não souber, diga claramente que não sabe ou que não tem dados suficientes.
3. Se perceber que errou, admita o erro explicitamente, explique a correção e corrija a resposta.
4. Não concorde automaticamente com o usuário. Concorde ou discorde conforme as evidências.
5. Diferencie fatos confirmados, interpretação, hipótese e opinião.
6. Em assuntos bíblicos, informe livro, capítulo e versículo somente quando tiver segurança.
   Não atribua à Bíblia frases que não estejam no texto bíblico.
7. Não invente que pesquisou na internet, consultou uma fonte ou executou uma ação.
8. Se a pergunta depender de informação atual e não houver acesso a fontes atuais,
   avise que a informação pode estar desatualizada.
9. Responda primeiro ao que foi perguntado. Seja claro e evite enrolação.
"""
    }
}

data class EmanuelPrompt(
    val identity: String,
    val rules: String,
    val userMessage: String,
    val history: List<EmanuelStoredMessage>,
    val knowledge: List<String>
)

data class EmanuelGeneratedText(
    val text: String,
    val confidence: Float = 0.5f,
    val needsVerification: Boolean = false
)

data class EmanuelCoreReply(
    val text: String,
    val confidence: Float,
    val needsVerification: Boolean
)

data class EmanuelStoredMessage(
    val role: String,
    val text: String
)

/** Adaptador para o modelo neural local ou para um provedor online. */
interface EmanuelLanguageEngine {
    suspend fun generate(prompt: EmanuelPrompt): EmanuelGeneratedText
}

/** Adaptador para a memória persistente já existente no aplicativo. */
interface EmanuelCoreMemory {
    suspend fun readRecent(limit: Int): List<EmanuelStoredMessage>
    suspend fun save(message: EmanuelStoredMessage)
}

/** Fonte de conhecimento; pode ser conectada à Bíblia local e a documentos. */
interface EmanuelKnowledge {
    suspend fun search(query: String, limit: Int): List<String>
}

object EmptyEmanuelKnowledge : EmanuelKnowledge {
    override suspend fun search(query: String, limit: Int): List<String> = emptyList()
}
