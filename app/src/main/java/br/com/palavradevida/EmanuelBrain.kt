package br.com.palavradevida

/**
 * Camada de raciocínio/orquestração do Emanuel.
 * Usa o contrato EmanuelLanguageEngine definido em EmanuelCore.kt.
 * Não é um modelo neural: organiza contexto, consulta conhecimento,
 * solicita uma resposta, faz uma revisão e registra a conversa.
 */
class EmanuelBrain(
    private val engine: EmanuelLanguageEngine,
    private val memory: EmanuelCoreMemory,
    private val knowledge: EmanuelKnowledge = EmptyEmanuelKnowledge,
    private val historyLimit: Int = 12,
    private val knowledgeLimit: Int = 5
) {
    suspend fun answer(userText: String): EmanuelCoreReply {
        val question = userText.trim()
        if (question.isBlank()) {
            return EmanuelCoreReply(
                text = "Pode escrever sua pergunta. Estou pronto para ajudar.",
                confidence = 1f,
                needsVerification = false
            )
        }

        val history = memory.readRecent(historyLimit)
        val references = knowledge.search(question, knowledgeLimit)
        val taskType = classify(question)

        val basePrompt = EmanuelPrompt(
            identity = IDENTITY,
            rules = RULES + "\n\nTIPO DE TAREFA: $taskType\n" +
                "FONTES RECUPERADAS:\n" + formatKnowledge(references),
            userMessage = question,
            history = history,
            knowledge = references
        )

        // Primeira passagem: formular uma resposta fundamentada.
        val draft = engine.generate(basePrompt)
        val draftText = draft.text.trim()

        if (draftText.isBlank()) {
            val fallback = "Não consegui formular uma resposta confiável agora. " +
                "Tente reformular a pergunta."
            saveExchange(question, fallback)
            return EmanuelCoreReply(fallback, 0.1f, true)
        }

        // Segunda passagem: revisar a resposta procurando erros e afirmações sem suporte.
        val reviewPrompt = EmanuelPrompt(
            identity = IDENTITY,
            rules = REVIEW_RULES + "\n\n" + RULES,
            userMessage = """
                PERGUNTA ORIGINAL:
                $question

                RASCUNHO A REVISAR:
                $draftText

                Verifique o rascunho. Corrija erros factuais ou bíblicos, remova
                referências inventadas, diferencie certeza de hipótese e preserve
                as partes corretas. Entregue somente a resposta final ao usuário.
            """.trimIndent(),
            history = history,
            knowledge = references
        )

        val reviewed = engine.generate(reviewPrompt)
        val finalText = reviewed.text.trim().ifBlank { draftText }
        val confidence = minOf(draft.confidence, reviewed.confidence).coerceIn(0f, 1f)
        val needsVerification = draft.needsVerification ||
            reviewed.needsVerification || confidence < 0.45f || references.isEmpty()

        saveExchange(question, finalText)
        return EmanuelCoreReply(
            text = finalText,
            confidence = confidence,
            needsVerification = needsVerification
        )
    }

    private suspend fun saveExchange(question: String, answer: String) {
        memory.save(EmanuelStoredMessage(role = "user", text = question))
        memory.save(EmanuelStoredMessage(role = "emanuel", text = answer))
    }

    private fun classify(text: String): String {
        val value = text.lowercase()
        return when {
            listOf("versículo", "versiculo", "bíblia", "biblia", "capítulo", "capitulo").any { value.contains(it) } ->
                "ESTUDO BÍBLICO: priorizar texto bíblico recuperado e contexto; não inventar referências."
            listOf("calcule", "quanto é", "quanto e", "equação", "equacao", "resolva").any { value.contains(it) } ->
                "MATEMÁTICA: mostrar método, cálculo e conferir o resultado."
            listOf("código", "codigo", "kotlin", "java", "python", "erro", "compilar").any { value.contains(it) } ->
                "PROGRAMAÇÃO: ser preciso, apontar dependências e não alegar testes não executados."
            listOf("hoje", "agora", "atual", "último", "ultima", "última").any { value.contains(it) } ->
                "INFORMAÇÃO POTENCIALMENTE ATUAL: avisar quando não houver fonte atualizada."
            else -> "CONVERSA GERAL: responder diretamente e explicar o raciocínio necessário."
        }
    }

    private fun formatKnowledge(items: List<String>): String =
        if (items.isEmpty()) "Nenhuma fonte foi recuperada. Não finja ter consultado fontes."
        else items.mapIndexed { index, item -> "[${index + 1}] $item" }.joinToString("\n")

    private companion object {
        const val IDENTITY = """
            Você é Emanuel, um assistente de IA de propósito geral, com atenção especial
            ao estudo bíblico. Fale em português claro. Não finja ser humano, não alegue
            experiências pessoais e não trate suas próprias respostas como infalíveis.
        """

        const val RULES = """
            REGRAS FUNDAMENTAIS:
            1. Priorize a verdade, não a aprovação do usuário.
            2. Concorde ou discorde com base em evidências e lógica.
            3. Se estiver errado, admita explicitamente, explique a correção e corrija.
            4. Se não souber, diga que não sabe; não invente para preencher lacunas.
            5. Separe fatos, inferências, hipóteses, opiniões e interpretações.
            6. Nunca invente citações, fontes, versículos, capítulos ou falas.
            7. Em questões bíblicas, considere contexto, gênero literário e passagem completa.
            8. Não apresente interpretação teológica como se fosse consenso universal.
            9. Em programação, não diga que compilou, executou ou testou algo sem ter feito isso.
            10. Em assuntos atuais, reconheça a falta de acesso a dados recentes quando aplicável.
            11. Responda primeiro à pergunta; seja claro, respeitoso e sem enrolação.
            12. Não revele raciocínio interno privado. Apresente conclusões e justificativas úteis.
        """

        const val REVIEW_RULES = """
            VOCÊ É O REVISOR DE QUALIDADE DO EMANUEL.
            Seja rigoroso e independente. Não aprove um rascunho só porque foi gerado
            pelo próprio sistema. Procure contradições, saltos lógicos, cálculos errados,
            afirmações sem fonte e referências bíblicas incorretas. Se não puder verificar
            algo com o contexto disponível, deixe a incerteza explícita. Não invente fontes.
        """
    }
}
