
package br.com.palavradevida

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DictionaryScreen() {

    val context = LocalContext.current

    var imported by remember {
        mutableStateOf<List<BibleDictionaryEntry>>(emptyList())
    }

    var loading by remember {
        mutableStateOf(true)
    }

    var search by remember {
        mutableStateOf("")
    }

    var selectedLanguage by remember {
        mutableStateOf("Todos")
    }

    var selected by remember {
        mutableStateOf<BibleDictionaryEntry?>(null)
    }

    var page by remember {
        mutableIntStateOf(0)
    }

    val pageSize = 40

    val languages = listOf(
        "Todos",
        "Português",
        "Hebraico",
        "Aramaico",
        "Grego koiné",
        "Latim",
        "Latim / Romano"
    )

    LaunchedEffect(context) {
        imported = withContext(Dispatchers.IO) {
            try {
                BiblicalDictionary.load(context)
            } catch (_: Exception) {
                emptyList()
            }
        }

        loading = false
    }

    val allEntries = remember(imported) {
        (bibleDictionary + imported)
            .distinctBy {
                BiblicalDictionary.normalizeTerm(it.word)
            }
            .sortedBy {
                it.word.lowercase()
            }
    }

    val filtered = allEntries.filter { entry ->

        val matchesLanguage =
            selectedLanguage == "Todos" ||
            entry.language.equals(
                selectedLanguage,
                ignoreCase = true
            )

        val query = search.trim()

        val matchesSearch =
            query.isBlank() ||
            entry.word.contains(query, true) ||
            entry.original.contains(query, true) ||
            entry.transliteration.contains(query, true) ||
            entry.definition.contains(query, true) ||
            entry.biblicalMeaning.contains(query, true) ||
            entry.references.contains(query, true)

        matchesLanguage && matchesSearch
    }

    val pageCount =
        (filtered.size + pageSize - 1) / pageSize

    val currentPage = page.coerceIn(
        0,
        (pageCount - 1).coerceAtLeast(0)
    )

    val visibleEntries = filtered.drop(
        currentPage * pageSize
    ).take(pageSize)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {

        PageTitle(
            "Dicionário Bíblico",
            "Consulte palavras, idiomas originais e seus significados."
        )

        OutlinedTextField(
            value = search,
            onValueChange = {
                search = it
                page = 0
                selected = null
            },
            modifier = Modifier.fillMaxWidth(),
            label = {
                Text("Pesquisar palavra ou significado")
            },
            singleLine = true
        )

        Text(
            "Filtrar por idioma",
            color = MaterialTheme.colorScheme.primary
        )

        var menuOpen by remember {
            mutableStateOf(false)
        }

        Box {
            OutlinedButton(
                onClick = { menuOpen = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(selectedLanguage)
            }

            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false }
            ) {
                languages.forEach { language ->
                    DropdownMenuItem(
                        text = { Text(language) },
                        onClick = {
                            selectedLanguage = language
                            menuOpen = false
                            page = 0
                            selected = null
                        }
                    )
                }
            }
        }

        if (loading) {
            CircularProgressIndicator()
            Text("Carregando dicionário...")
        } else {

            Text(
                "${filtered.size} verbetes encontrados",
                color = MaterialTheme.colorScheme.secondary
            )

            if (selected != null) {

                val entry = selected!!

                TextButton(
                    onClick = { selected = null }
                ) {
                    Text("← Voltar à lista")
                }

                Card(
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement =
                            Arrangement.spacedBy(10.dp)
                    ) {

                        Text(
                            entry.word,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 25.sp
                        )

                        Text(entry.language)

                        if (entry.original.isNotBlank()) {
                            HorizontalDivider()

                            Text("Forma original")
                            Text(
                                entry.original,
                                fontSize = 23.sp
                            )
                        }

                        if (entry.transliteration.isNotBlank()) {
                            Text("Transliteração")
                            Text(entry.transliteration)
                        }

                        HorizontalDivider()

                        Text("Definição")
                        Text(entry.definition)

                        if (entry.biblicalMeaning.isNotBlank()) {
                            Text("Explicação adicional")
                            Text(entry.biblicalMeaning)
                        }

                        if (entry.references.isNotBlank()) {
                            Text("Referências bíblicas")
                            Text(entry.references)
                        }

                        if (entry.notes.isNotBlank()) {
                            HorizontalDivider()
                            Text(
                                entry.notes,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }
                }

            } else {

                visibleEntries.forEach { entry ->

                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selected = entry
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(15.dp),
                            verticalArrangement =
                                Arrangement.spacedBy(6.dp)
                        ) {

                            Text(
                                entry.word,
                                color = MaterialTheme.colorScheme.primary,
                                fontSize = 19.sp
                            )

                            Text(
                                entry.language,
                                color = MaterialTheme.colorScheme.secondary
                            )

                            Text(entry.definition)

                            Text(
                                "Consultar verbete →",
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                if (filtered.isEmpty()) {
                    Text("Nenhum verbete encontrado.")
                }

                if (pageCount > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.SpaceBetween
                    ) {

                        TextButton(
                            enabled = currentPage > 0,
                            onClick = {
                                page = currentPage - 1
                            }
                        ) {
                            Text("Anterior")
                        }

                        Text(
                            "${currentPage + 1} / $pageCount"
                        )

                        TextButton(
                            enabled = currentPage < pageCount - 1,
                            onClick = {
                                page = currentPage + 1
                            }
                        ) {
                            Text("Próxima")
                        }
                    }
                }
            }
        }
    }
}
