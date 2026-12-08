
package br.com.palavradevida

import android.os.Handler
import android.os.Looper
import android.text.Html
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

class EmanuelOnline(
    private val memoryContext: () -> String = { "" }
) {

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    companion object {
        private const val SEARCH_URL =
            "https://pt.wikipedia.org/w/api.php"

        private const val USER_AGENT =
            "PalavraDeVida-Emanuel/1.0 (Android)"
    }

    fun sendMessage(
        message: String,
        onResponse: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (closed) {
            onMain {
                onError("Emanuel online está fechado.")
            }
            return
        }

        if (message.isBlank()) {
            onMain {
                onError("Digite uma pergunta.")
            }
            return
        }

        executor.execute {
            try {
                val results = searchInternet(message.trim())

                onMain {
                    onResponse(results)
                }

            } catch (error: Exception) {
                onMain {
                    onError(
                        error.message
                            ?: "Não foi possível pesquisar na Wikipedia."
                    )
                }
            }
        }
    }

    private fun searchInternet(query: String): String {

        val searchUrl =
            "$SEARCH_URL?action=query" +
            "&list=search" +
            "&srsearch=${encode(query)}" +
            "&format=json" +
            "&formatversion=1" +
            "&utf8=1" +
            "&srlimit=5"

        val searchJson = request(searchUrl)

        val searchData = searchJson.optJSONObject("query")
            ?: throw Exception(apiError(searchJson))

        val searchResults = searchData.optJSONArray("search")
            ?: throw Exception(
                "A Wikipedia não retornou resultados válidos."
            )

        if (searchResults.length() == 0) {
            return "Não encontrei resultados na Wikipedia em português."
        }

        val pageIds = mutableListOf<String>()
        val titles = mutableMapOf<String, String>()
        val snippets = mutableMapOf<String, String>()

        for (i in 0 until searchResults.length()) {
            val item = searchResults.getJSONObject(i)

            val id = item.getInt("pageid").toString()
            val title = item.optString("title", "Resultado")
            val snippet = cleanHtml(
                item.optString("snippet", "")
            )

            pageIds.add(id)
            titles[id] = title
            snippets[id] = snippet
        }

        // IDs separados por |, conforme exigido pela Wikipedia.
        val extractsUrl =
            "$SEARCH_URL?action=query" +
            "&pageids=${encode(pageIds.joinToString("|"))}" +
            "&prop=extracts" +
            "&explaintext=1" +
            "&exintro=1" +
            "&format=json" +
            "&formatversion=1"

        val extractsJson = request(extractsUrl)

        val extractsData = extractsJson.optJSONObject("query")
            ?: throw Exception(apiError(extractsJson))

        val pages = extractsData.optJSONObject("pages")
            ?: throw Exception(
                "A Wikipedia não retornou os textos das páginas."
            )

        val output = StringBuilder()

        output.appendLine("PESQUISA ONLINE DO EMANUEL")
        output.appendLine("Consulta: $query")
        output.appendLine()
        output.appendLine("Fonte: Wikipedia em português")
        output.appendLine()

        for (id in pageIds) {
            val page = pages.optJSONObject(id)

            val title = titles[id] ?: "Resultado"
            val extract = page?.optString("extract", "").orEmpty()
            val snippet = snippets[id].orEmpty()

            val content = if (extract.isNotBlank()) {
                extract
            } else {
                snippet
            }

            output.appendLine("ASSUNTO: $title")
            output.appendLine(
                content.ifBlank { "Texto não disponível." }
            )

            output.appendLine(
                "Fonte: https://pt.wikipedia.org/wiki/" +
                encode(title).replace("+", "_")
            )

            output.appendLine()
        }

        output.appendLine(
            "Use essas informações como material de pesquisa. " +
            "Não trate informações não confirmadas como fatos."
        )

        return output.toString().trim()
    }

    private fun request(address: String): JSONObject {

        val connection =
            URL(address).openConnection() as HttpURLConnection

        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 15000
            connection.readTimeout = 20000

            connection.setRequestProperty(
                "User-Agent",
                USER_AGENT
            )

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            connection.setRequestProperty(
                "Accept-Language",
                "pt-BR,pt;q=0.9"
            )

            val status = connection.responseCode

            val response = (
                if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
            )?.bufferedReader()?.use {
                it.readText()
            }.orEmpty()

            if (status !in 200..299) {
                val detail = try {
                    apiError(JSONObject(response))
                } catch (_: Exception) {
                    "Resposta inválida do servidor."
                }

                throw Exception("Erro HTTP $status: $detail")
            }

            return try {
                JSONObject(response)
            } catch (_: Exception) {
                throw Exception(
                    "A Wikipedia retornou uma resposta inválida."
                )
            }

        } finally {
            connection.disconnect()
        }
    }

    private fun apiError(json: JSONObject): String {
        val error = json.optJSONObject("error")

        return error?.optString("info")
            ?.takeIf { it.isNotBlank() }
            ?: "A API da Wikipedia não retornou o campo query."
    }

    private fun cleanHtml(value: String): String {
        return Html.fromHtml(
            value,
            Html.FROM_HTML_MODE_LEGACY
        ).toString().trim()
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
    }

    fun clearConversation() {
        // O histórico é administrado pelo EmanuelBrain.
    }

    private fun onMain(action: () -> Unit) {
        mainHandler.post {
            if (!closed) {
                action()
            }
        }
    }

    fun close() {
        closed = true
        executor.shutdownNow()
    }
}
