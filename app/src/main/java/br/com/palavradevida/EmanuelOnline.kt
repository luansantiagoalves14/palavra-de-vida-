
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
            onError("Emanuel online está fechado.")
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
                val results = searchInternet(message)

                onMain {
                    onResponse(results)
                }

            } catch (error: Exception) {
                onMain {
                    onError(
                        error.message
                            ?: "Não foi possível pesquisar na internet."
                    )
                }
            }
        }
    }

    private fun searchInternet(query: String): String {

        val encodedQuery = encode(query)

        val searchUrl =
            "$SEARCH_URL?action=query" +
            "&list=search" +
            "&srsearch=$encodedQuery" +
            "&format=json" +
            "&utf8=1" +
            "&srlimit=5"

        val searchJson = request(searchUrl)

        val searchResults = searchJson
            .getJSONObject("query")
            .getJSONArray("search")

        if (searchResults.length() == 0) {
            return "Não encontrei resultados na Wikipedia em português."
        }

        val pageIds = mutableListOf<String>()
        val titles = mutableMapOf<String, String>()
        val snippets = mutableMapOf<String, String>()

        for (i in 0 until searchResults.length()) {
            val item = searchResults.getJSONObject(i)

            val id = item.getString("pageid").toString()
            val title = item.getString("title")
            val snippet = cleanHtml(
                item.optString("snippet", "")
            )

            pageIds.add(id)
            titles[id] = title
            snippets[id] = snippet
        }

        val extractsUrl =
            "$SEARCH_URL?action=query" +
            "&pageids=${pageIds.joinToString(",")}" +
            "&prop=extracts" +
            "&explaintext=1" +
            "&exintro=1" +
            "&format=json"

        val extractsJson = request(extractsUrl)

        val pages = extractsJson
            .getJSONObject("query")
            .getJSONObject("pages")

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
            output.appendLine(content)
            output.appendLine(
                "Fonte: https://pt.wikipedia.org/wiki/" +
                encode(title).replace("+", "_")
            )
            output.appendLine()
        }

        output.appendLine(
            "Observação: estes são dados encontrados na internet. " +
            "Verifique as fontes antes de tratar uma informação como certa."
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
                throw Exception("Erro HTTP $status ao pesquisar.")
            }

            return JSONObject(response)

        } finally {
            connection.disconnect()
        }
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
