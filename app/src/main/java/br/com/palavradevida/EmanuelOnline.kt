
package br.com.palavradevida

import android.os.Handler
import android.os.Looper
import android.text.Html
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

class EmanuelOnline(
    @Suppress("UNUSED_PARAMETER")
    private val memoryContext: () -> String = { "" }
) {

    private val executor =
        Executors.newSingleThreadExecutor()

    private val mainHandler =
        Handler(Looper.getMainLooper())

    @Volatile
    private var closed = false

    companion object {

        private const val SEARCH_URL =
            "https://pt.wikipedia.org/w/api.php"

        private const val USER_AGENT =
            "PalavraDeVida-Emanuel/1.0 (Android)"

        private const val CONNECT_TIMEOUT = 12000
        private const val READ_TIMEOUT = 18000
        private const val MAX_RESULTS = 5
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
                onError("Digite um assunto para pesquisar.")
            }
            return
        }

        try {
            executor.execute {

                if (closed) return@execute

                try {
                    val results =
                        searchWikipedia(message.trim())

                    if (results.isBlank()) {
                        throw IOException(
                            "A Wikipedia não retornou resultados."
                        )
                    }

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
        } catch (_: Exception) {
            onMain {
                onError(
                    "O serviço de pesquisa está indisponível."
                )
            }
        }
    }

    private fun searchWikipedia(
        query: String
    ): String {

        val searchUrl =
            "$SEARCH_URL?action=query" +
                "&list=search" +
                "&srsearch=${encode(query)}" +
                "&format=json" +
                "&formatversion=2" +
                "&utf8=1" +
                "&srlimit=$MAX_RESULTS"

        val searchJson = request(searchUrl)

        val searchResults = searchJson
            .optJSONObject("query")
            ?.optJSONArray("search")
            ?: throw IOException(
                "A Wikipedia retornou uma resposta inválida."
            )

        if (searchResults.length() == 0) {
            return "Não encontrei resultados na Wikipedia em português para: $query"
        }

        val pageIds = mutableListOf<String>()
        val titles = mutableMapOf<String, String>()
        val snippets = mutableMapOf<String, String>()

        for (i in 0 until searchResults.length()) {

            val item =
                searchResults.optJSONObject(i) ?: continue

            val id = item.optInt("pageid", -1)

            if (id <= 0) continue

            val key = id.toString()

            titles[key] =
                item.optString("title", "Resultado")

            snippets[key] =
                cleanHtml(item.optString("snippet", ""))

            pageIds.add(key)
        }

        if (pageIds.isEmpty()) {
            throw IOException(
                "Nenhuma página válida foi encontrada na Wikipedia."
            )
        }

        val extractsUrl =
            "$SEARCH_URL?action=query" +
                "&pageids=${encode(pageIds.joinToString("|"))}" +
                "&prop=extracts" +
                "&explaintext=1" +
                "&exintro=1" +
                "&format=json" +
                "&formatversion=2"

        val extractsJson = request(extractsUrl)

        val pages = extractsJson
            .optJSONObject("query")
            ?.optJSONArray("pages")
            ?: throw IOException(
                "Não foi possível obter os textos das páginas."
            )

        val output = StringBuilder()

        output.appendLine("PESQUISA ONLINE DO EMANUEL")
        output.appendLine("Consulta: $query")
        output.appendLine(
            "Fonte consultada: Wikipedia em português"
        )
        output.appendLine()

        for (i in 0 until pages.length()) {

            val page =
                pages.optJSONObject(i) ?: continue

            val id =
                page.optInt("pageid", -1).toString()

            val title =
                titles[id] ?: page.optString(
                    "title",
                    "Resultado"
                )

            val extract =
                page.optString("extract", "")

            val snippet =
                snippets[id].orEmpty()

            val content =
                extract.ifBlank { snippet }

            output.appendLine("ASSUNTO: $title")
            output.appendLine(
                content.ifBlank { "Texto não disponível." }
            )

            output.appendLine(
                "Fonte: ${articleUrl(title)}"
            )

            output.appendLine()
        }

        output.appendLine(
            "A pesquisa foi feita somente na Wikipedia em português. " +
                "Não trate os resultados como confirmação independente."
        )

        return output.toString().trim()
    }

    private fun articleUrl(title: String): String {

        val encodedTitle = URLEncoder.encode(
            title.replace(" ", "_"),
            StandardCharsets.UTF_8.name()
        ).replace("+", "%20")

        return "https://pt.wikipedia.org/wiki/$encodedTitle"
    }

    private fun request(
        address: String
    ): JSONObject {

        val connection =
            URL(address).openConnection() as HttpURLConnection

        try {

            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT
            connection.readTimeout = READ_TIMEOUT
            connection.useCaches = false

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

            val stream = if (status in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

            val response = stream
                ?.bufferedReader(StandardCharsets.UTF_8)
                ?.use { it.readText() }
                .orEmpty()

            if (status !in 200..299) {
                throw IOException(
                    "Erro HTTP $status ao consultar a Wikipedia."
                )
            }

            return try {
                JSONObject(response)
            } catch (_: Exception) {
                throw IOException(
                    "A Wikipedia retornou dados inválidos."
                )
            }

        } finally {
            connection.disconnect()
        }
    }

    private fun cleanHtml(
        value: String
    ): String {
        return Html.fromHtml(
            value,
            Html.FROM_HTML_MODE_LEGACY
        ).toString().trim()
    }

    private fun encode(
        value: String
    ): String {
        return URLEncoder.encode(
            value,
            StandardCharsets.UTF_8.name()
        )
    }

    fun clearConversation() {
        // O histórico compartilhado é administrado pelo EmanuelBrain.
    }

    private fun onMain(
        action: () -> Unit
    ) {
        mainHandler.post {
            if (!closed) action()
        }
    }

    fun close() {
        if (closed) return

        closed = true
        executor.shutdownNow()
    }
}
