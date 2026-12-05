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

data class BibleTranslation(val id: String, val title: String, val asset: String, val license: String)

private val bibleTranslations = listOf(
    BibleTranslation("alm1911", "Almeida 1911", "bible.sqlite", "Domínio público"),
    BibleTranslation("blivre", "Bíblia Livre (2018)", "blivre.sqlite", "Creative Commons — conferir LICENSE.md"),
    BibleTranslation("nva", "Nova Bíblia de Acesso Livre (2025)", "nva.sqlite", "Creative Commons — conferir LICENSE.md")
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Gold, background = Navy, surface = Panel,
                onPrimary = Navy, onBackground = Cream, onSurface = Cream
            )) { PalavraDeVidaApp(prefs) }
        }
    }
}

data class BibleBook(val id: Int, val abbrev: String, val name: String)
data class BibleVerse(val number: Int, val text: String)

private object BibleDatabase {
    private fun open(context: Context, assetName: String): SQLiteDatabase {
        val target = File(context.filesDir, assetName)
        if (!target.exists() || target.length() == 0L) {
            target.delete()
            context.assets.open(assetName).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
        check(target.exists() && target.length() > 0L) {
            "Banco $assetName não encontrado. Verifique o workflow de compilação."
        }
        return SQLiteDatabase.openDatabase(target.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
    }

    suspend fun getBooks(context: Context, asset: String): List<BibleBook> = withContext(Dispatchers.IO) {
        val db = open(context, asset)
        try {
            val result = mutableListOf<BibleBook>()
            db.rawQuery("SELECT id, abbrev, name FROM books", null).use { c ->
                while (c.moveToNext()) result.add(BibleBook(c.getInt(0), c.getString(1), c.getString(2)))
            }
            val order = listOf(
                "gn","ex","lv","nm","dt","js","jz","rt","1sm","2sm","1rs","2rs","1cr","2cr",
                "ed","ne","et","job","sl","pv","ec","ct","is","jr","lm","ez","dn","os","jl",
                "am","ob","jn","mq","na","hc","sf","ag","zc","ml","mt","mc","lc","jo","at",
                "rm","1co","2co","gl","ef","fp","cl","1ts","2ts","1tm","2tm","tt","fm","hb",
                "tg","1pe","2pe","1jo","2jo","3jo","jd","ap"
            )
            result.sortedBy { order.indexOf(it.abbrev.lowercase()).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        } finally { db.close() }
    }

    suspend fun getChapters(context: Context, asset: String, bookId: Int): List<Int> =
        withContext(Dispatchers.IO) {
            val db = open(context, asset)
            try {
                val result = mutableListOf<Int>()
                db.rawQuery("SELECT number FROM chapters WHERE book_id=? ORDER BY number",
                    arrayOf(bookId.toString())).use { c -> while (c.moveToNext()) result.add(c.getInt(0)) }
                result
            } finally { db.close() }
        }

    suspend fun getVerses(context: Context, asset: String, bookId: Int, chapter: Int): List<BibleVerse> =
        withContext(Dispatchers.IO) {
            val db = open(context, asset)
            try {
                val result = mutableListOf<BibleVerse>()
                val sql = """SELECT v.number, v.text FROM verses v
                    INNER JOIN chapters c ON c.id=v.chapter_id
                    WHERE c.book_id=? AND c.number=? ORDER BY v.number"""
                db.rawQuery(sql, arrayOf(bookId.toString(), chapter.toString())).use { c ->
                    while (c.moveToNext()) result.add(BibleVerse(c.getInt(0), c.getString(1)))
                }
                result
            } finally { db.close() }
        }
}

@Composable
fun PalavraDeVidaApp(prefs: android.content.SharedPreferences) {
    var page by remember { mutableStateOf("Início") }
    var note by remember { mutableStateOf(prefs.getString("note", "") ?: "") }
    var favorites by remember { mutableStateOf(prefs.getStringSet(FAVORITES_KEY, emptySet())?.toSet() ?: emptySet()) }
    LaunchedEffect(note, favorites) {
        prefs.edit().putString("note", note).putStringSet(FAVORITES_KEY, favorites.toMutableSet()).apply()
    }
    val tabs = listOf("Início", "Bíblia", "Estudos", "Biblioteca")
    val symbols = listOf("⌂", "▤", "✎", "▣")
    Scaffold(containerColor = Navy, bottomBar = {
        NavigationBar(containerColor = Panel) {
            tabs.forEachIndexed { i, title ->
                NavigationBarItem(selected = page == title, onClick = { page = title },
                    icon = { Text(symbols[i], fontSize = 22.sp,
                        modifier = Modifier.semantics { contentDescription = title }) },
                    label = { Text(title) },
                    colors = NavigationBarItemDefaults.colors(selectedIconColor = Gold,
                        selectedTextColor = Gold, indicatorColor = Navy,
                        unselectedIconColor = Muted, unselectedTextColor = Muted))
            }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            when (page) {
                "Início" -> {
                    PageTitle("PALAVRA DE VIDA", "Alimente sua fé a cada dia.")
                    ActionCard("Bíblia", "Leia em diferentes traduções e ouça os capítulos.") { page = "Bíblia" }
                    ActionCard("Devocional diário", "Reflexões com leitura bíblica e oração.") { page = "Devocional" }
                    ActionCard("Estudos bíblicos", "Monte roteiros para estudar temas e passagens.") { page = "Estudos" }
                    ActionCard("Harpa e corinhos", "Catálogo de cânticos e acessibilidade.") { page = "Cânticos" }
                    ActionCard("Biblioteca", "Personagens, dicionário, anotações e favoritos.") { page = "Biblioteca" }
                    ActionCard("Minhas anotações", "Consulte suas observações salvas.") { page = "Anotações" }
                    ActionCard("Meus favoritos", "Consulte os versículos salvos.") { page = "Favoritos" }
                }
                "Bíblia" -> BibleScreen(favorites) { key ->
                    favorites = if (key in favorites) favorites - key else favorites + key
                }
                "Estudos" -> StudyScreen()
                "Biblioteca" -> {
                    PageTitle("Biblioteca", "Explore conteúdos bíblicos.")
                    ActionCard("Personagens bíblicos", "Histórias e ensinamentos.") { page = "Personagens" }
                    ActionCard("Dicionário bíblico", "Consulte termos das Escrituras.") { page = "Dicionário" }
                    ActionCard("Anotações", "Guarde suas observações.") { page = "Anotações" }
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
            if (page != "Início" && page !in tabs) TextButton(onClick = { page = "Início" }) {
                Text("← Voltar ao início", color = Gold)
            }
        }
    }
}

@Composable
fun BibleScreen(favorites: Set<String>, onFavorite: (String) -> Unit) {
    val context = LocalContext.current
    var translation by remember { mutableStateOf(bibleTranslations.first()) }
    var translationMenu by remember { mutableStateOf(false) }
    var books by remember { mutableStateOf<List<BibleBook>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<Int>>(emptyList()) }
    var verses by remember { mutableStateOf<List<BibleVerse>>(emptyList()) }
    var selectedBookId by remember { mutableIntStateOf(-1) }
    var selectedChapter by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var bookMenu by remember { mutableStateOf(false) }
    var chapterMenu by remember { mutableStateOf(false) }
    val tts = rememberTts()
    val selectedBook = books.firstOrNull { it.id == selectedBookId }

    LaunchedEffect(translation.asset) {
        loading = true; error = null; books = emptyList(); chapters = emptyList(); verses = emptyList()
        selectedBookId = -1; selectedChapter = 1
        try {
            books = BibleDatabase.getBooks(context, translation.asset)
            selectedBookId = books.firstOrNull()?.id ?: -1
            if (books.isEmpty()) error = "Nenhum livro encontrado nesta tradução."
        } catch (e: Exception) { error = "Falha ao abrir ${translation.title}: ${e.message}" }
        finally { loading = false }
    }
    LaunchedEffect(translation.asset, selectedBookId) {
        if (selectedBookId >= 0) {
            try {
                chapters = BibleDatabase.getChapters(context, translation.asset, selectedBookId)
                selectedChapter = chapters.firstOrNull() ?: 1
            } catch (e: Exception) { error = "Erro ao carregar capítulos: ${e.message}"; chapters = emptyList() }
        }
    }
    LaunchedEffect(translation.asset, selectedBookId, selectedChapter) {
        if (selectedBookId >= 0) {
            try {
                verses = BibleDatabase.getVerses(context, translation.asset, selectedBookId, selectedChapter)
                if (verses.isNotEmpty()) error = null
            } catch (e: Exception) { verses = emptyList(); error = "Erro ao carregar versículos: ${e.message}" }
        }
    }

    PageTitle("Bíblia Sagrada", "Leia, ouça, copie e favorite versículos.")
    Text("Tradução bíblica", color = Muted, fontSize = 13.sp)
    Box {
        OutlinedButton(onClick = { translationMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text("${translation.title}  ▼")
        }
        DropdownMenu(expanded = translationMenu, onDismissRequest = { translationMenu = false }) {
            bibleTranslations.forEach { option ->
                DropdownMenuItem(text = { Text(option.title) }, onClick = {
                    translation = option; translationMenu = false
                })
            }
        }
    }
    Text("Licença: ${translation.license}", color = Muted, fontSize = 11.sp)
    if (loading) {
        CircularProgressIndicator(color = Gold)
        Text("Carregando os livros...", color = Muted)
        return
    }
    if (books.isEmpty()) {
        Text(error ?: "Não foi possível carregar esta tradução.", color = Gold)
        return
    }
    Box {
        Button(onClick = { bookMenu = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selectedBook?.name ?: "Escolher livro"); Spacer(Modifier.width(8.dp)); Text("▼")
        }
        DropdownMenu(expanded = bookMenu, onDismissRequest = { bookMenu = false },
            modifier = Modifier.heightIn(max = 420.dp)) {
            books.forEach { book -> DropdownMenuItem(text = { Text(book.name) }, onClick = {
                selectedBookId = book.id; bookMenu = false
            }) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = {
            val i = chapters.indexOf(selectedChapter); if (i > 0) selectedChapter = chapters[i - 1]
        }, enabled = chapters.indexOf(selectedChapter) > 0) { Text("← Anterior", color = Gold) }
        Text("Capítulo $selectedChapter", color = Cream, fontWeight = FontWeight.Bold)
        TextButton(onClick = {
            val i = chapters.indexOf(selectedChapter); if (i >= 0 && i < chapters.lastIndex) selectedChapter = chapters[i + 1]
        }, enabled = chapters.indexOf(selectedChapter) >= 0 && chapters.indexOf(selectedChapter) < chapters.lastIndex) {
            Text("Próximo →", color = Gold)
        }
    }
    if (chapters.isNotEmpty()) Box {
        OutlinedButton(onClick = { chapterMenu = true }) { Text("Escolher capítulo ▼") }
        DropdownMenu(expanded = chapterMenu, onDismissRequest = { chapterMenu = false },
            modifier = Modifier.heightIn(max = 350.dp)) {
            chapters.forEach { ch -> DropdownMenuItem(text = { Text(ch.toString()) }, onClick = {
                selectedChapter = ch; chapterMenu = false
            }) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = {
            val text = verses.joinToString(". ") { "Versículo ${it.number}. ${it.text}" }
            if (text.isNotBlank()) tts.speak("${selectedBook?.name}, capítulo $selectedChapter. $text")
        }, enabled = verses.isNotEmpty(), modifier = Modifier.weight(1f)) { Text("▶ Ouvir capítulo") }
        OutlinedButton(onClick = { tts.stop() }) { Text("Parar") }
    }
    HorizontalDivider(color = Gold.copy(alpha = .4f))
    Text("${selectedBook?.name ?: ""} $selectedChapter", color = Gold, fontSize = 23.sp, fontWeight = FontWeight.Bold)
    if (verses.isEmpty()) Text(error ?: "Carregando versículos...", color = Muted)
    verses.forEach { verse ->
        val key = "${translation.id}:${selectedBook?.abbrev ?: selectedBookId}:$selectedChapter:${verse.number}"
        Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)
            .semantics { contentDescription = "Versículo ${verse.number}: ${verse.text}" }) {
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
    init { engine = TextToSpeech(context) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (ready) engine?.language = Locale("pt", "BR")
    } }
    fun speak(text: String) { if (ready) engine?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "palavra_de_vida_read") }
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
    Card(Modifier.fillMaxWidth().clickable { onClick() }, shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)) {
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
    OutlinedTextField(value = topic, onValueChange = { topic = it; generated = false },
        label = { Text("Digite um tema ou passagem bíblica") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
    Button(onClick = { generated = topic.isNotBlank() }, enabled = topic.isNotBlank()) { Text("Montar roteiro de estudo") }
    if (generated) Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Estudo: $topic", color = Gold, fontSize = 20.sp)
            listOf("1. Leitura" to "Leia a passagem completa e observe o contexto.",
                "2. Contexto histórico" to "Pesquise autor, destinatários, época e situação.",
                "3. Observação" to "Identifique pessoas, acontecimentos, ordens e promessas.",
                "4. Interpretação" to "Considere o sentido do texto à luz do restante das Escrituras.",
                "5. Referências cruzadas" to "Compare passagens que tratam do mesmo assunto.",
                "6. Aplicação" to "Registre o que o texto ensina e como praticar esse ensino.",
                "7. Oração" to "Ore a partir do que foi aprendido.").forEach { (h,b) ->
                Text(h, color = Gold, fontWeight = FontWeight.Bold); Text(b, color = Cream)
            }
        }
    }
}
@Composable
fun DevotionalScreen() {
    PageTitle("Devocional diário", "Leitura, reflexão e oração.")
    listOf(Triple("Confiança em Deus", "Provérbios 3:5-6", "A confiança em Deus envolve reconhecer Sua direção e não depender apenas do próprio entendimento."),
        Triple("Perseverança", "Tiago 1:2-4", "Tiago ensina que as provações podem produzir perseverança e amadurecimento da fé."),
        Triple("Amor ao próximo", "1 Coríntios 13:4-7", "O amor descrito por Paulo aparece em atitudes concretas: paciência, bondade, humildade e compromisso com a verdade.")
    ).forEach { (title, ref, body) -> Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Leia: $ref", color = Gold); Text(body, color = Cream, fontSize = 16.sp)
            Text("Para refletir: O que esta passagem revela sobre Deus e sobre a maneira de viver?", color = Muted)
        }
    } }
}
@Composable
fun NotesScreen(note: String, onNoteChange: (String) -> Unit) {
    PageTitle("Minhas anotações", "Suas observações ficam salvas neste aparelho.")
    OutlinedTextField(value = note, onValueChange = onNoteChange, label = { Text("Escreva sua anotação") },
        modifier = Modifier.fillMaxWidth(), minLines = 7)
    Text("Salvamento automático ativado.", color = Gold, fontSize = 13.sp)
}
@Composable
fun FavoritesScreen(favorites: Set<String>, onRemove: (String) -> Unit) {
    PageTitle("Favoritos", "Versículos salvos durante a leitura.")
    if (favorites.isEmpty()) Text("Você ainda não salvou versículos. Abra a Bíblia e toque em Favoritar.", color = Muted)
    else {
        favorites.sorted().forEach { key -> Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(key, color = Cream, modifier = Modifier.weight(1f))
                TextButton(onClick = { onRemove(key) }) { Text("Remover", color = Gold) }
            }
        } }
        Text("Os favoritos guardam a referência e a tradução. Abra a mesma versão, livro e capítulo na Bíblia para reler.", color = Muted, fontSize = 13.sp)
    }
}
@Composable
fun CharactersScreen() {
    PageTitle("Personagens bíblicos", "Conheça algumas figuras das Escrituras.")
    listOf("Moisés" to "Liderou o povo de Israel na saída do Egito e recebeu a Lei.",
        "Davi" to "Rei de Israel, conhecido pelos salmos e por sua trajetória registrada em Samuel.",
        "Elias" to "Profeta que confrontou a idolatria no reino de Israel.",
        "Paulo" to "Apóstolo que anunciou o evangelho entre os gentios e escreveu cartas às igrejas."
    ).forEach { (n,d) -> ActionCard(n,d) {} }
}
@Composable
fun DictionaryScreen() {
    PageTitle("Dicionário bíblico", "Termos essenciais para a leitura.")
    listOf("Aliança" to "Compromisso ou vínculo estabelecido; na Bíblia, Deus estabelece alianças com seu povo.",
        "Graça" to "Favor de Deus concedido sem que seja adquirido por mérito humano.",
        "Evangelho" to "Boa notícia; no Novo Testamento, a mensagem de Jesus Cristo.",
        "Redenção" to "Libertação ou resgate; tema relacionado à obra salvadora de Deus.",
        "Justificação" to "Ato de declarar justo; termo central no ensino apostólico sobre a salvação.",
        "Santificação" to "Consagração a Deus e processo de crescimento em uma vida santa."
    ).forEach { (w,m) -> ActionCard(w,m) {} }
}
@Composable
fun SongsScreen() {
    PageTitle("Harpa Cristã e corinhos", "Catálogo inicial e acessibilidade.")
    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Harpa Cristã", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("A estrutura do catálogo será adicionada com títulos e metadados autorizados. Letras, partituras e gravações completas exigem licença ou autorização.", color = Cream)
            Text("Corinhos", color = Gold, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("O catálogo poderá receber textos e gravações autorizadas.", color = Cream)
            Text("Acessibilidade", color = Gold, fontWeight = FontWeight.Bold)
            Text("A leitura bíblica por voz está disponível na aba Bíblia. O TalkBack do Android pode anunciar os textos e controles.", color = Cream)
        }
    }
    Text("Ainda não há letras nem áudios musicais incluídos nesta versão.", color = Muted, fontSize = 13.sp)
}
