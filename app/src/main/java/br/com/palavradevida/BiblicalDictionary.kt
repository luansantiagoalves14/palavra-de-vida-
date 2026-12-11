package br.com.palavradevida

import android.content.Context
import android.os.Build
import android.text.Html
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

data class BibleDictionaryEntry(
    val word: String,
    val language: String,
    val original: String,
    val transliteration: String,
    val definition: String,
    val biblicalMeaning: String,
    val references: String,
    val notes: String = ""
)

object BiblicalDictionary {

    private const val INDEX_FILE =
        "dicionario/lista_letras.json"

    private val genericExplanation =
        "A verdadeira definição espiritual começa com Cristo."

    private val genericReferences = listOf(
        "João 14:6",
        "Efésios 4:24",
        "Romanos 12:2",
        "Gálatas 5:22"
    )

    private fun cleanText(value: String): String {
        val parsed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            Html.fromHtml(value, Html.FROM_HTML_MODE_LEGACY)
        } else {
            @Suppress("DEPRECATION")
            Html.fromHtml(value)
        }

        return parsed.toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun normalize(value: String): String {
        return Normalizer.normalize(
            value,
            Normalizer.Form.NFD
        )
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .trim()
    }

    fun load(context: Context): List<BibleDictionaryEntry> {

        val result = mutableListOf<BibleDictionaryEntry>()

        val indexText = context.assets
            .open(INDEX_FILE)
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

        val index = JSONObject(indexText)
        val keys = index.keys()

        while (keys.hasNext()) {

            val letter = keys.next()
            val files = index.optJSONArray(letter) ?: continue

            for (position in 0 until files.length()) {

                val fileName = files.optString(position)
                if (fileName.isBlank()) continue

                val path =
                    "dicionario/$letter/$fileName.json"

                try {
                    val content = context.assets
                        .open(path)
                        .bufferedReader(Charsets.UTF_8)
                        .use { it.readText() }

                    val json = JSONObject(content)

                    val entries =
                        json.optJSONArray(letter.uppercase()) ?: continue

                    for (i in 0 until entries.length()) {

                        val item = entries.optJSONObject(i)
                            ?: continue

                        val word = cleanText(
                            item.optString("termo")
                        )

                        val definition = cleanText(
                            item.optString("definicao")
                        )

                        var additional = cleanText(
                            item.optString("definicaoAdicional")
                        )

                        if (word.isBlank() || definition.isBlank()) {
                            continue
                        }

                        if (additional.equals(
                                genericExplanation,
                                ignoreCase = true
                            )
                        ) {
                            additional = ""
                        }

                        val referencesArray =
                            item.optJSONArray("referencias")
                                ?: JSONArray()

                        val references = mutableListOf<String>()

                        for (r in 0 until referencesArray.length()) {

                            val reference =
                                cleanText(referencesArray.optString(r))

                            if (reference.isNotBlank()) {
                                references.add(reference)
                            }
                        }

                        if (
                            references.size == genericReferences.size &&
                            references.containsAll(genericReferences)
                        ) {
                            references.clear()
                        }

                        result.add(
                            BibleDictionaryEntry(
                                word = word,
                                language = "Português",
                                original = "",
                                transliteration = "",
                                definition = definition,
                                biblicalMeaning = additional,
                                references = references.distinct()
                                    .joinToString("; "),
                                notes = "Fonte: Dicionário Bíblico Família Cristã."
                            )
                        )
                    }

                } catch (_: Exception) {
                    // Um arquivo ausente ou inválido não impede os demais.
                }
            }
        }

        return result.distinctBy {
            normalize(it.word)
        }.sortedBy {
            normalize(it.word)
        }
    }

    fun normalizeTerm(value: String): String =
        normalize(value)
}
