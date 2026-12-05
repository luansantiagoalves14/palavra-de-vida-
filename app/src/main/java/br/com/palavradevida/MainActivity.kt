package br.com.palavradevida

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val Navy = Color(0xFF080D1B)
private val Panel = Color(0xFF111A2E)
private val Gold = Color(0xFFD9B66F)
private val Cream = Color(0xFFF2EBDD)
private val Muted = Color(0xFF9AACC4)

private const val PREFS_NAME = "palavra_de_vida"
private const val FAVORITES_KEY = "favorites_v2"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Gold,
                    background = Navy,
                    surface = Panel,
                    onPrimary = Navy,
                    onBackground = Cream,
                    onSurface = Cream
                )
            ) {
                PalavraDeVidaApp(prefs)
            }
        }
    }
}

data class BibleBook(val id: Int, val abbrev: String, val name: String)
data class BibleVerse(val number: Int, val text: String)

private object BibleDatabase {
    private fun open(context: Context): SQLiteDatabase {
        val file = File(context.filesDir, "bible.sqlite")
        if (!file.exists() || file.length() == 0L) {
            file.delete()
            context.assets.open("bible.sqlite").use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
        }
        check(file.exists() && file.length() > 0L) {
            "O banco bíblico não foi encontrado em app/src/main/assets/bible.sqlite."
        }
        return SQLiteDatabase.openDatabase(
            file.absolutePath, null, SQLiteDatabase.OPEN_READONLY
        )
    }

    suspend fun getBooks(context: Context): List<BibleBook> =
        withContext(Dispatchers.IO) {
            val db = open(context)
            try {
                val result = mutableListOf<BibleBook>()
                db.rawQuery("SELECT id, abbrev, name FROM books", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        result.add(BibleBook(cursor.getInt(0), cursor.getString(1), cursor.getString(2)))
                    }
                }
                // Ordem canônica dos 66 livros, independentemente da ordem do banco.
                val order = listOf(
                    "gn","ex","lv","nm","dt","js","jz","rt","1sm","2sm","1rs","2rs",
                    "1cr","2cr","ed","ne","et","job","sl","pv","ec","ct","is","jr",
                    "lm","ez","dn","os","jl","am","ob","jn","mq","na","hc","sf","ag",
                    "zc","ml","mt","mc","lc","jo","at","rm","1co","2co","gl","ef","fp",
                    "cl","1ts","2ts","1tm","2tm","tt","fm","hb","tg","1pe","2pe","1jo",
                    "2jo","3jo","jd","ap"
                )
                result.sortedBy { order.indexOf(it.abbrev.lowercase()).let { index -> if (index < 0) Int.MAX_VALUE else index } }
            } finally { db.close() }
        }

    suspend fun getChapters(context: Context, bookId: Int): List<Int> =
        withContext(Dispatchers.IO) {
            val db = open(context)
            try {
                val result = mutableListOf<Int>()
                db.rawQuery(
                    "SELECT number FROM chapters WHERE book_id = ? ORDER BY number",
                    arrayOf(bookId.toString())
                ).use { cursor -> while (cursor.moveToNext()) result.add(cursor.getInt(0)) }
                result
            } finally { db.close() }
        }

    suspend fun getVerses(context: Context, bookId: Int, chapterNumber: Int): List<BibleVerse> =
        withContext(Dispatchers.IO) {
            val db = open(context)
            try {
                val result = mutableListOf<BibleVerse>()
                val query = """
                    SELECT v.number, v.text
                    FROM verses v
                    INNER JOIN chapters c ON c.id = v.chapter_id
                    WHERE c.book_id = ? AND c.number = ?
                    ORDER BY v.number
                """.trimIndent()
                db.rawQuery(query, arrayOf(bookId.toString(), chapterNumber.toString())).use { cursor ->
                    while (cursor.moveToNext()) result.add(BibleVerse(cursor.getInt(0), cursor.getString(1)))
                }
                result
            } finally { db.close() }
        }
}

@Composable
fun PalavraDeVidaApp(prefs: android.content.SharedPreferences) {
    var page by remember { mutableStateOf("Início") }
    var note by remember { mutableStateOf(prefs.getString("note", "") ?: "") }
    var favorites by remember {
        mutableStateOf(prefs.getStringSet(FAVORITES_KEY, emptySet())?.toSet() ?: emptySet())
    }

    LaunchedEffect(note, favorites) {
        prefs.edit().putString("note", note)
            .putStringSet(FAVORITES_KEY, favorites.toMutableSet()).apply()
    }

    val tabs = listOf("Início", "Bíblia", "Estudos", "Biblioteca")
    val symbols = listOf("⌂", "▤", "✎", "▣")

    Scaffold(
        containerColor = Navy,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(
                        selected = page == title,
                        onClick = { page = title },
                        icon = {
                            Text(
                                symbols[index], fontSize = 22.sp,
                                color = if (page == title) Gold else Muted,
                                modifier = Modifier.semantics { contentDescription = title }
                            )
                        },
                        label = { Text(title) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Gold, selectedTextColor = Gold,
                            indicatorColor = Navy, unselectedIconColor = Muted,
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding)
                .verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (page) {
                "Início" -> {
                    PageTitle("PALAVRA DE VIDA", "Alimente sua fé a cada dia.")
                    ActionCard("Bíblia", "Leia as Escrituras e ouça os capítulos.") { page = "Bíblia" }
                    ActionCard("Devocional diário", "Reflexões com leitura bíblica e oração.") { page = "Devocional" }
                    ActionCard("Estudos bíblicos", "Monte roteiros para estudar temas e passagens.") { page = "Estudos" }
                    ActionCard("Harpa e corinhos", "Catálogo de cânticos e recursos de acessibilidade.") { page = "Cânticos" }
                    ActionCard("Biblioteca", "Personagens, dicionário, anotações e favoritos.") { page = "Biblioteca" }
                    ActionCard("Minhas anotações", "Consulte suas observações salvas.") { page = "Anotações" }
                    ActionCard("Meus favoritos", "Consulte os versículos que você salvou.") { page = "Favoritos" }
                }
                "Bíblia" -> BibleScreen(favorites, onFavorite = { key ->
                    favorites = if (key in favorites) favorites - key else favorites + key
                })
                "Estudos" -> StudyScreen()
                "Biblioteca" -> {
                    PageTitle("Biblioteca", "Explore conteúdos bíblicos.")
                    ActionCard("Personagens bíblicos", "Conheça histórias e ensinamentos.") { page = "Personagens" }
                    ActionCard("Dicionário bíblico", "Consulte termos das Escrituras.") { page = "Dicionário" }
                    ActionCard("Anotações", "Escreva e guarde suas observações.") { page = "Anotações" }
                    ActionCard("Favoritos", "Seus versículos salvos.") { page = "Favoritos" }
                    ActionCard("Harpa e corinhos", "Catálogo de cânticos.") { page = "Cânticos" }
                }
                "Devocional" -> DevotionalScreen()
                "Anotações" -> NotesScreen(note) { note = it }
                "Favoritos" -> FavoritesScreen(favorites) { favorites = favorites - it }
                "Personagens" -> CharactersScreen()
                "Dicionário" -> DictionaryScreen()
                "Cânticos" -> SongsScreen()
                else -> PageTitle("Palavra de Vida", "Conteúdo em preparação.")
            }
            if (page != "Início" && page !in tabs) {
                TextButton(onClick = { page = "Início" }) { Text("← Voltar ao início", color = Gold) }
            }
        }
    }
}

@Composable
fun BibleScreen(favorites: Set<String>, onFavorite: (String) -> Unit) {
    val context = LocalContext.current
    var books by remember { mutableStateOf<List<BibleBook>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<Int>>(emptyList()) }
    var verses by remember { mutableStateOf<List<BibleVerse>>(emptyList()) }
    var selectedBookId by remember { mutableIntStateOf(-1) }
    var selectedChapter by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var bookMenu by remember { mutableStateOf(false) }
    var chapterMenu by remember { mutableStateOf(false) }
    var translation by remember { mutableStateOf("Almeida 1911") }

    val tts = rememberTts()
    val selectedBook = books.firstOrNull { it.id == selectedBookId }

    LaunchedEffect(Unit) {
        try {
            books = BibleDatabase.getBooks(context)
            selectedBookId = books.firstOrNull()?.id ?: -1
            if (books.isEmpty()) error = "Nenhum livro foi encontrado no banco bíblico."
        } catch (e: Exception) {
            error = "Erro ao abrir a Bíblia: ${e.message}"
        } finally { loading = false }
    }

    LaunchedEffect(selectedBookId) {
        if (selectedBookId >= 0) {
            try {
                chapters = BibleDatabase.getChapters(context, selectedBookId)
                selectedChapter = chapters.firstOrNull() ?: 1
            } catch (e: Exception) {
                error = "Erro ao carregar capítulos: ${e.message}"
                chapters = emptyList()
            }
        }
    }

    LaunchedEffect(selectedBookId, selectedChapter) {
        if (selectedBookId >= 0) {
            try {
                verses = BibleDatabase.getVerses(context, selectedBookId, selectedChapter)
                error = null
            } catch (e: Exception) {
                verses = emptyList()
                error = "Erro ao carregar versículos: ${e.message}"
            }
        }
    }

    PageTitle("Bíblia Sagrada", "Leia, ouça, copie e favorite versículos.")
    Text("Tradução disponível", color = Muted, fontSize = 13.sp)
    // As demais traduções só aparecem quando seus bancos licenciados forem adicionados aos assets.
    var translationMenu by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { translationMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$translation  ▼")
        }
        DropdownMenu(expanded = translationMenu, onDismissRequest = { translationMenu = false }) {
            DropdownMenuItem(
                text = { Text("Almeida 1911 (instalada)") },
                onClick = { translation = "Almeida 1911"; translationMenu = false }
            )
            DropdownMenuItem(
                text = { Text("Outras traduções: aguardando bancos autorizados") },
                enabled = false, onClick = {}
            )
        }
    }

    if (loading) {
        CircularProgressIndicator(color = Gold)
        Text("Carregando os livros bíblicos...", color = Muted)
        return
    }
    if (books.isEmpty()) {
        Text(error ?: "Não foi possível carregar os livros.", color = Gold)
        return
    }

    Box {
        Button(onClick = { bookMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selectedBook?.name ?: "Escolher livro")
            Spacer(Modifier.width(8.dp)); Text("▼")
        }
        DropdownMenu(expanded = bookMenu, onDismissRequest = { bookMenu = false },
            modifier = Modifier.heightIn(max = 420.dp)) {
            books.forEach { book ->
                DropdownMenuItem(text = { Text(book.name) }, onClick = {
                    selectedBookId = book.id; bookMenu = false
                })
            }
        }
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(
            onClick = { val i = chapters.indexOf(selectedChapter); if (i > 0) selectedChapter = chapters[i - 1] },
            enabled = chapters.indexOf(selectedChapter) > 0
        ) { Text("← Anterior", color = Gold) }
        Text("Capítulo $selectedChapter", color = Cream, fontWeight = FontWeight.Bold)
        TextButton(
            onClick = { val i = chapters.indexOf(selectedChapter); if (i in 0 until chapters.lastIndex) selectedChapter = chapters[i + 1] },
            enabled = chapters.indexOf(selectedChapter) in 0 until chapters.lastIndex
        ) { Text("Próximo →", color = Gold) }
    }

    if (chapters.isNotEmpty()) {
        Box {
            OutlinedButton(onClick = { chapterMenu = true }) { Text("Escolher capítulo ▼") }
            DropdownMenu(expanded = chapterMenu, onDismissRequest = { chapterMenu = false },
                modifier = Modifier.heightIn(max = 350.dp)) {
                chapters.forEach { chapter ->
                    DropdownMenuItem(text = { Text(chapter.toString()) }, onClick = {
                        selectedChapter = chapter; chapterMenu = false
                    })
                }
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val wholeChapter = verses.joinToString(". ") { "Versículo ${it.number}. ${it.text}" }
            if (wholeChapter.isNotBlank()) tts.speak("${selectedBook?.name}, capítulo $selectedChapter. $wholeChapter")
        }, enabled = verses.isNotEmpty(), modifier = Modifier.weight(1f)) {
            Text("▶ Ouvir capítulo")
        }
        OutlinedButton(onClick = { tts.stop() }) { Text("Parar") }
    }

    HorizontalDivider(color = Gold.copy(alpha = 0.4f))
    Text("${selectedBook?.name ?: ""} $selectedChapter", color = Gold, fontSize = 23.sp, fontWeight = FontWeight.Bold)

    if (verses.isEmpty()) {
        Text(error ?: "Carregando versículos...", color = Muted)
    } else {
        verses.forEach { verse ->
            val key = "${selectedBook?.abbrev ?: selectedBookId}:$selectedChapter:${verse.number}"
            Column(
                Modifier.fillMaxWidth().padding(vertical = 7.dp)
                    .semantics { contentDescription = "Versículo ${verse.number}: ${verse.text}" }
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(verse.number.toString(), color = Gold, fontWeight = FontWeight.Bold)
                    Text(verse.text, color = Cream, fontSize = 17.sp,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 27.sp),
                        modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { tts.speak("${selectedBook?.name}, capítulo $selectedChapter, versículo ${verse.number}. ${verse.text}") }) {
                        Text("Ouvir", color = Gold)
                    }
                    TextButton(onClick = { copyText(context, "${verse.text} (${selectedBook?.name} $selectedChapter:${verse.number})") }) {
                        Text("Copiar", color = Gold)
                    }
                    TextButton(onClick = { onFavorite(key) }) {
                        Text(if (key in favorites) "★ Salvo" else "☆ Favoritar",
                            color = if (key in favorites) Gold else Muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun rememberTts(): TtsController {
    val context = LocalContext.current
    val controller = remember { TtsController(context.applicationContext) }
    DisposableEffect(controller) { onDispose { controller.shutdown() } }
    return controller
}

private class TtsController(context: Context) {
    private var engine: TextToSpeech? = null
    private var ready = false
    init {
        engine = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) engine?.language = Locale("pt", "BR")
        }
    }
    fun speak(text: String) {
        if (ready) engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "palavra_de_vida_read")
    }
    fun stop() { engine?.stop() }
    fun shutdown() { engine?.stop(); engine?.shutdown(); engine = null }
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Versículo bíblico", text))
    Toast.makeText(context, "Versículo copiado.", Toast.LENGTH_SHORT).show()
}

@Composable
fun PageTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Gold, fontSize = 25.sp, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, fontSize = 15.sp)
    }
}

@Composable
fun ActionCard(title: String, description: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = Gold, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(description, color = Cream, fontSize = 14.sp)
            Text("Abrir →", color = Muted, fontSize = 13.sp)
        }
    }
}

@Composable
fun StudyScreen() {
    var topic by remember { mutableStateOf("") }
    var generated by remember { mutableStateOf(false) }
    PageTitle("Estudos bíblicos", "Prepare seu estudo das Escrituras.")
    OutlinedTextField(
        value = topic, onValueChange = { topic = it; generated = false },
        label = { Text("Digite um tema ou passagem bíblica") },
        modifier = Modifier.fillMaxWidth(), minLines = 2
    )
    Button(onClick = { generated = topic.isNotBlank() }, enabled = topic.isNotBlank()) {
        Text("Montar roteiro de estudo")
    }
    if (generated) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Estudo: $topic", color = Gold, fontSize = 20.sp)
                listOf(
                    "1. Leitura" to "Leia a passagem completa e observe o contexto.",
                    "2. Contexto histórico" to "Pesquise autor, destinatários, época e situação.",
                    "3. Observação" to "Identifique pessoas, acontecimentos, ordens e promessas.",
                    "4. Interpretação" to "Considere o sentido do texto à luz do restante das Escrituras.",
                    "5. Referências cruzadas" to "Compare passagens que tratam do mesmo assunto.",
                    "6. Aplicação" to "Registre o que o texto ensina e como praticar esse ensino.",
                    "7. Oração" to "Ore a partir do que foi aprendido."
                ).forEach { (heading, body) ->
                    Text(heading, color = Gold, fontWeight = FontWeight.Bold)
                    Text(body, color = Cream)
                }
            }
        }
    }
}

@Composable
fun DevotionalScreen() {
    PageTitle("Devocional diário", "Leitura, reflexão e oração.")
    val devotionals = listOf(
        Triple("Confiança em Deus", "Provérbios 3:5-6",
            "A confiança em Deus envolve reconhecer Sua direção e não depender apenas do próprio entendimento. Leia o contexto e considere como buscar a orientação do Senhor nas decisões."),
        Triple("Perseverança", "Tiago 1:2-4",
            "Tiago ensina que as provações podem produzir perseverança. O texto não chama o sofrimento de bom em si, mas aponta para o amadurecimento da fé."),
        Triple("Amor ao próximo", "1 Coríntios 13:4-7",
            "O amor descrito por Paulo aparece em atitudes concretas: paciência, bondade, humildade e compromisso com a verdade.")
    )
    devotionals.forEach { (title, reference, body) ->
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Leia: $reference", color = Gold)
                Text(body, color = Cream, fontSize = 16.sp,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp))
                Text("Para refletir: O que esta passagem revela sobre Deus e sobre a maneira de viver?", color = Muted)
            }
        }
    }
}

@Composable
fun NotesScreen(note: String, onNoteChange: (String) -> Unit) {
    PageTitle("Minhas anotações", "Suas observações ficam salvas neste aparelho.")
    OutlinedTextField(
        value = note, onValueChange = onNoteChange,
        label = { Text("Escreva sua anotação") },
        modifier = Modifier.fillMaxWidth(), minLines = 7
    )
    Text("Salvamento automático ativado.", color = Gold, fontSize = 13.sp)
}

@Composable
fun FavoritesScreen(favorites: Set<String>, onRemove: (String) -> Unit) {
    PageTitle("Favoritos", "Versículos salvos durante a leitura.")
    if (favorites.isEmpty()) {
        Text("Você ainda não salvou versículos. Abra a Bíblia e toque em Favoritar.", color = Muted)
    } else {
        favorites.sorted().forEach { key ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(key, color = Cream, modifier = Modifier.weight(1f))
                    TextButton(onClick = { onRemove(key) }) { Text("Remover", color = Gold) }
                }
            }
        }
        Text("Os favoritos guardam a referência do versículo. Para abrir o texto, selecione o mesmo livro e capítulo na Bíblia.", color = Muted, fontSize = 13.sp)
    }
}

@Composable
fun CharactersScreen() {
    PageTitle("Personagens bíblicos", "Conheça algumas figuras das Escrituras.")
    listOf(
        "Moisés" to "Liderou o povo de Israel na saída do Egito e recebeu a Lei.",
        "Davi" to "Rei de Israel, conhecido pelos salmos e por sua trajetória registrada em Samuel.",
        "Elias" to "Profeta que confrontou a idolatria no reino de Israel.",
        "Paulo" to "Apóstolo que anunciou o evangelho entre os gentios e escreveu cartas às igrejas."
    ).forEach { (name, description) -> ActionCard(name, description) {} }
}

@Composable
fun DictionaryScreen() {
    PageTitle("Dicionário bíblico", "Termos essenciais para a leitura.")
    listOf(
        "Aliança" to "Compromisso ou vínculo estabelecido; na Bíblia, Deus estabelece alianças com seu povo.",
        "Graça" to "Favor de Deus concedido sem que seja adquirido por mérito humano.",
        "Evangelho" to "Boa notícia; no Novo Testamento, a mensagem de Jesus Cristo.",
        "Redenção" to "Libertação ou resgate; tema relacionado à obra salvadora de Deus.",
        "Justificação" to "Ato de declarar justo; termo central no ensino apostólico sobre a salvação.",
        "Santificação" to "Consagração a Deus e processo de crescimento em uma vida santa."
    ).forEach { (word, meaning) -> ActionCard(word, meaning) {} }
}

@Composable
fun SongsScreen() {
    PageTitle("Harpa Cristã e corinhos", "Catálogo inicial e acessibilidade.")
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Harpa Cristã", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("A estrutura está preparada para catálogo por número e título. Letras, partituras e gravações completas serão adicionadas somente quando houver autorização ou licença compatível.", color = Cream)
            Text("Corinhos", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("O catálogo poderá receber títulos, categorias e gravações autorizadas. A leitura de textos por voz será disponibilizada quando houver letras licenciadas.", color = Cream)
            Text("Acessibilidade", color = Gold, fontWeight = FontWeight.Bold)
            Text("A leitura bíblica por voz já está disponível na aba Bíblia. O TalkBack do Android pode anunciar os controles e textos com rótulos acessíveis.", color = Cream)
        }
    }
    Text("Não há letras nem áudios musicais incluídos nesta versão inicial.", color = Muted, fontSize = 13.sp)
}
