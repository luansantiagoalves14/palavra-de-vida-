package br.com.palavradevida

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
private const val SONGS_PREF = "my_songs_v1"
private const val SONG_FAVORITES_PREF = "song_favorites_v1"

data class BibleTranslation(
    val id: String,
    val title: String,
    val asset: String,
    val license: String
)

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

        return SQLiteDatabase.openDatabase(
            target.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
    }

    suspend fun getBooks(context: Context, asset: String): List<BibleBook> =
        withContext(Dispatchers.IO) {
            val db = open(context, asset)
            try {
                val result = mutableListOf<BibleBook>()

                db.rawQuery(
                    "SELECT id, abbrev, name FROM books",
                    null
                ).use { c ->
                    while (c.moveToNext()) {
                        result.add(
                            BibleBook(
                                c.getInt(0),
                                c.getString(1),
                                c.getString(2)
                            )
                        )
                    }
                }

                val order = listOf(
                    "gn","ex","lv","nm","dt","js","jz","rt","1sm","2sm",
                    "1rs","2rs","1cr","2cr","ed","ne","et","job","sl","pv",
                    "ec","ct","is","jr","lm","ez","dn","os","jl","am","ob",
                    "jn","mq","na","hc","sf","ag","zc","ml","mt","mc","lc",
                    "jo","at","rm","1co","2co","gl","ef","fp","cl","1ts",
                    "2ts","1tm","2tm","tt","fm","hb","tg","1pe","2pe",
                    "1jo","2jo","3jo","jd","ap"
                )

                result.sortedBy {
                    order.indexOf(it.abbrev.lowercase())
                        .let { i -> if (i < 0) Int.MAX_VALUE else i }
                }
            } finally {
                db.close()
            }
        }

    suspend fun getChapters(
        context: Context,
        asset: String,
        bookId: Int
    ): List<Int> = withContext(Dispatchers.IO) {
        val db = open(context, asset)
        try {
            val result = mutableListOf<Int>()

            db.rawQuery(
                "SELECT number FROM chapters WHERE book_id=? ORDER BY number",
                arrayOf(bookId.toString())
            ).use { c ->
                while (c.moveToNext()) result.add(c.getInt(0))
            }

            result
        } finally {
            db.close()
        }
    }

    suspend fun getVerses(
        context: Context,
        asset: String,
        bookId: Int,
        chapter: Int
    ): List<BibleVerse> = withContext(Dispatchers.IO) {
        val db = open(context, asset)
        try {
            val result = mutableListOf<BibleVerse>()

            val sql = """
                SELECT v.number, v.text
                FROM verses v
                INNER JOIN chapters c ON c.id=v.chapter_id
                WHERE c.book_id=? AND c.number=?
                ORDER BY v.number
            """

            db.rawQuery(
                sql,
                arrayOf(bookId.toString(), chapter.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    result.add(BibleVerse(c.getInt(0), c.getString(1)))
                }
            }

            result
        } finally {
            db.close()
        }
    }
}

@Composable
fun PalavraDeVidaApp(prefs: android.content.SharedPreferences) {
    var page by remember { mutableStateOf("Início") }
    var note by remember { mutableStateOf(prefs.getString("note", "") ?: "") }

    var favorites by remember {
        mutableStateOf(
            prefs.getStringSet(FAVORITES_KEY, emptySet())?.toSet() ?: emptySet()
        )
    }

    // Uma única base de memória é compartilhada pelos dois modos do Emanuel.
    val context = LocalContext.current
    val emanuelMemory = remember(context) { EmanuelMemory(context) }
    val memoryContext: () -> String = {
        emanuelMemory.recallAll()
            .filter { it.category != "chat" }
            .take(30)
            .joinToString("\n") { "${it.category} | ${it.key}: ${it.value}" }
    }

    // Emanuel online: usa a implementação atual, sem chaves de API no APK.
    val emanuelOnline = remember(emanuelMemory) {
        EmanuelOnline(
            memoryContext = memoryContext
        )
    }

    // Emanuel offline: carrega o modelo local a partir do contexto do aplicativo.
    val emanuelOffline = remember(context, emanuelMemory) {
        EmanuelOffline(
            context = context.applicationContext,
            model = "emanuel",
            memoryContext = memoryContext
        )
    }
    // Um único cérebro coordena os dois provedores e usa a mesma memória SQLite.
    val emanuelBrain = remember(context, emanuelOnline, emanuelOffline, emanuelMemory) {
        EmanuelBrain(
            context = context.applicationContext,
            online = emanuelOnline,
            offline = emanuelOffline,
            memory = emanuelMemory
        )
    }

    val connectionMonitor = remember(context) { Emanuel(context) }
    var emanuelMode by remember {
        mutableStateOf<EmanuelMode>(connectionMonitor.mode)
    }

    DisposableEffect(connectionMonitor, emanuelOnline, emanuelOffline, emanuelMemory) {
        connectionMonitor.onModeChanged = { newMode -> emanuelMode = newMode }
        connectionMonitor.requestConnectionCheck()
        onDispose {
            connectionMonitor.close()
            emanuelOnline.close()
            emanuelOffline.close()
            emanuelMemory.close()
        }
    }

    LaunchedEffect(note, favorites) {
        prefs.edit()
            .putString("note", note)
            .putStringSet(FAVORITES_KEY, favorites.toMutableSet())
            .apply()
    }

    val tabs = listOf("Início", "Bíblia", "Estudos", "Biblioteca")
    val symbols = listOf("⌂", "▤", "✎", "▣")

    Scaffold(
        containerColor = Navy,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                tabs.forEachIndexed { i, title ->
                    NavigationBarItem(
                        selected = page == title,
                        onClick = { page = title },
                        icon = {
                            Text(
                                symbols[i],
                                fontSize = 22.sp,
                                modifier = Modifier.semantics {
                                    contentDescription = title
                                }
                            )
                        },
                        label = { Text(title) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Gold,
                            selectedTextColor = Gold,
                            indicatorColor = Navy,
                            unselectedIconColor = Muted,
                            unselectedTextColor = Muted
                        )
                    )
                }
            }
        }
    ) { padding ->
        if (page == "Emanuel") {
            // O chat ocupa a área inteira: não o coloque dentro de verticalScroll,
            // pois EmanuelChat já possui sua própria lista rolável.
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                EmanuelChat(
                    brain = emanuelBrain,
                    mode = emanuelMode,
                    memory = emanuelMemory,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = { page = "Início" },
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text("← Voltar ao início", color = Gold)
                }
            }
        } else {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                when (page) {
                    "Início" -> {
                        PageTitle("PALAVRA DE VIDA", "Alimente sua fé a cada dia.")

                        ActionCard("Emanuel", "Converse sobre a Bíblia, estudos e outros assuntos.") {
                            page = "Emanuel"
                        }

                        ActionCard("Bíblia", "Leia em diferentes traduções e ouça os capítulos.") {
                            page = "Bíblia"
                        }

                        ActionCard("Devocional diário", "Crie e organize suas próprias reflexões.") {
                            page = "Devocional"
                        }

                        ActionCard("Estudos bíblicos", "Crie estudos e aprofunde o conteúdo com IA.") {
                            page = "Estudos"
                        }

                        ActionCard("Harpa e corinhos", "Catálogo de cânticos e acessibilidade.") {
                            page = "Cânticos"
                        }

                        ActionCard("Biblioteca", "Personagens, dicionário, anotações e favoritos.") {
                            page = "Biblioteca"
                        }

                        ActionCard("Minhas anotações", "Consulte suas observações salvas.") {
                            page = "Anotações"
                        }

                        ActionCard("Meus favoritos", "Consulte os versículos salvos.") {
                            page = "Favoritos"
                        }
                    }

                    "Bíblia" -> BibleScreen(favorites) { key ->
                        favorites = if (key in favorites) favorites - key else favorites + key
                    }

                    "Estudos" -> PersonalContentScreen("Estudo", prefs)

                    "Biblioteca" -> {
                        PageTitle("Biblioteca", "Explore conteúdos bíblicos.")

                        ActionCard("Personagens bíblicos", "Histórias e ensinamentos.") {
                            page = "Personagens"
                        }

                        ActionCard("Dicionário bíblico", "Hebraico, aramaico, grego e latim.") {
                            page = "Dicionário"
                        }

                        ActionCard("Anotações", "Guarde suas observações.") {
                            page = "Anotações"
                        }

                        ActionCard("Favoritos", "Seus versículos salvos.") {
                            page = "Favoritos"
                        }

                        ActionCard("Harpa e corinhos", "Catálogo de cânticos.") {
                            page = "Cânticos"
                        }
                    }

                    "Devocional" -> PersonalContentScreen("Devocional", prefs)
                    "Anotações" -> NotesScreen(note) { note = it }
                    "Favoritos" -> FavoritesScreen(favorites) {
                        favorites = favorites - it
                    }
                    "Personagens" -> CharactersScreen()
                    "Dicionário" -> DictionaryScreen()
                    "Cânticos" -> SongsScreen(prefs)
                    else -> PageTitle("Palavra de Vida", "Conteúdo em preparação.")
                }

                if (page != "Início" && page !in tabs) {
                    TextButton(onClick = { page = "Início" }) {
                        Text("← Voltar ao início", color = Gold)
                    }
                }
            }
        }
    }
}

@Composable
fun BibleScreen(
    favorites: Set<String>,
    onFavorite: (String) -> Unit
) {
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
        loading = true
        error = null
        books = emptyList()
        chapters = emptyList()
        verses = emptyList()
        selectedBookId = -1
        selectedChapter = 1

        try {
            books = BibleDatabase.getBooks(context, translation.asset)
            selectedBookId = books.firstOrNull()?.id ?: -1

            if (books.isEmpty()) {
                error = "Nenhum livro encontrado nesta tradução."
            }
        } catch (e: Exception) {
            error = "Falha ao abrir ${translation.title}: ${e.message}"
        } finally {
            loading = false
        }
    }

    LaunchedEffect(translation.asset, selectedBookId) {
        if (selectedBookId >= 0) {
            try {
                chapters = BibleDatabase.getChapters(
                    context,
                    translation.asset,
                    selectedBookId
                )
                selectedChapter = chapters.firstOrNull() ?: 1
            } catch (e: Exception) {
                error = "Erro ao carregar capítulos: ${e.message}"
                chapters = emptyList()
            }
        }
    }

    LaunchedEffect(translation.asset, selectedBookId, selectedChapter) {
        if (selectedBookId >= 0) {
            try {
                verses = BibleDatabase.getVerses(
                    context,
                    translation.asset,
                    selectedBookId,
                    selectedChapter
                )

                if (verses.isNotEmpty()) error = null
            } catch (e: Exception) {
                verses = emptyList()
                error = "Erro ao carregar versículos: ${e.message}"
            }
        }
    }

    PageTitle("Bíblia Sagrada", "Leia, ouça, copie e favorite versículos.")

    Text("Tradução bíblica", color = Muted, fontSize = 13.sp)

    Box {
        OutlinedButton(
            onClick = { translationMenu = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("${translation.title}  ▼")
        }

        DropdownMenu(
            expanded = translationMenu,
            onDismissRequest = { translationMenu = false }
        ) {
            bibleTranslations.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.title) },
                    onClick = {
                        translation = option
                        translationMenu = false
                    }
                )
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
        Button(
            onClick = { bookMenu = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(selectedBook?.name ?: "Escolher livro")
            Spacer(Modifier.width(8.dp))
            Text("▼")
        }

        DropdownMenu(
            expanded = bookMenu,
            onDismissRequest = { bookMenu = false },
            modifier = Modifier.heightIn(max = 420.dp)
        ) {
            books.forEach { book ->
                DropdownMenuItem(
                    text = { Text(book.name) },
                    onClick = {
                        selectedBookId = book.id
                        bookMenu = false
                    }
                )
            }
        }
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        TextButton(
            onClick = {
                val i = chapters.indexOf(selectedChapter)
                if (i > 0) selectedChapter = chapters[i - 1]
            },
            enabled = chapters.indexOf(selectedChapter) > 0
        ) {
            Text("← Anterior", color = Gold)
        }

        Text(
            "Capítulo $selectedChapter",
            color = Cream,
            fontWeight = FontWeight.Bold
        )

        TextButton(
            onClick = {
                val i = chapters.indexOf(selectedChapter)
                if (i >= 0 && i < chapters.lastIndex) {
                    selectedChapter = chapters[i + 1]
                }
            },
            enabled = chapters.indexOf(selectedChapter) >= 0 &&
                chapters.indexOf(selectedChapter) < chapters.lastIndex
        ) {
            Text("Próximo →", color = Gold)
        }
    }

    if (chapters.isNotEmpty()) {
        Box {
            OutlinedButton(onClick = { chapterMenu = true }) {
                Text("Escolher capítulo ▼")
            }

            DropdownMenu(
                expanded = chapterMenu,
                onDismissRequest = { chapterMenu = false },
                modifier = Modifier.heightIn(max = 350.dp)
            ) {
                chapters.forEach { ch ->
                    DropdownMenuItem(
                        text = { Text(ch.toString()) },
                        onClick = {
                            selectedChapter = ch
                            chapterMenu = false
                        }
                    )
                }
            }
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = {
                val text = verses.joinToString(". ") {
                    "Versículo ${it.number}. ${it.text}"
                }

                if (text.isNotBlank()) {
                    tts.speak("${selectedBook?.name}, capítulo $selectedChapter. $text")
                }
            },
            enabled = verses.isNotEmpty(),
            modifier = Modifier.weight(1f)
        ) {
            Text("▶ Ouvir capítulo")
        }

        OutlinedButton(onClick = { tts.stop() }) {
            Text("Parar")
        }
    }

    HorizontalDivider(color = Gold.copy(alpha = .4f))

    Text(
        "${selectedBook?.name ?: ""} $selectedChapter",
        color = Gold,
        fontSize = 23.sp,
        fontWeight = FontWeight.Bold
    )

    if (verses.isEmpty()) {
        Text(error ?: "Carregando versículos...", color = Muted)
    }

    verses.forEach { verse ->
        val key = "${translation.id}:${selectedBook?.abbrev ?: selectedBookId}:$selectedChapter:${verse.number}"

        Column(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 7.dp)
                .semantics {
                    contentDescription = "Versículo ${verse.number}: ${verse.text}"
                }
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    verse.number.toString(),
                    color = Gold,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    verse.text,
                    color = Cream,
                    fontSize = 17.sp,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        lineHeight = 27.sp
                    ),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    onClick = {
                        tts.speak(
                            "${selectedBook?.name}, capítulo $selectedChapter, versículo ${verse.number}. ${verse.text}"
                        )
                    }
                ) {
                    Text("Ouvir", color = Gold)
                }

                TextButton(
                    onClick = {
                        copyText(
                            context,
                            "${verse.text} (${selectedBook?.name} $selectedChapter:${verse.number})"
                        )
                    }
                ) {
                    Text("Copiar", color = Gold)
                }

                TextButton(onClick = { onFavorite(key) }) {
                    Text(
                        if (key in favorites) "★ Salvo" else "☆ Favoritar",
                        color = if (key in favorites) Gold else Muted
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberTts(): TtsController {
    val context = LocalContext.current
    val controller = remember {
        TtsController(context.applicationContext)
    }

    DisposableEffect(controller) {
        onDispose { controller.shutdown() }
    }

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
        if (ready) {
            engine?.speak(
                text,
                TextToSpeech.QUEUE_FLUSH,
                null,
                "palavra_de_vida_read"
            )
        }
    }

    fun stop() {
        engine?.stop()
    }

    fun shutdown() {
        engine?.stop()
        engine?.shutdown()
        engine = null
    }
}

private fun copyText(context: Context, text: String) {
    val clipboard =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    clipboard.setPrimaryClip(
        ClipData.newPlainText("Versículo bíblico", text)
    )

    Toast.makeText(
        context,
        "Versículo copiado.",
        Toast.LENGTH_SHORT
    ).show()
}

@Composable
fun PageTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title,
            color = Gold,
            fontSize = 25.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            subtitle,
            color = Muted,
            fontSize = 15.sp
        )
    }
}

@Composable
fun ActionCard(
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Card(
        Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                title,
                color = Gold,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Text(description, color = Cream, fontSize = 14.sp)
            Text("Abrir →", color = Muted, fontSize = 13.sp)
        }
    }
}

data class PersonalEntry(
    val id: Long,
    val title: String,
    val theme: String,
    val verses: String,
    val content: String,
    val prayer: String
)

@Composable
fun PersonalContentScreen(
    kind: String,
    prefs: android.content.SharedPreferences
) {
    val context = LocalContext.current
    val storageKey =
        if (kind == "Estudo") "my_studies_v1" else "my_devotionals_v1"

    val entries = remember(storageKey) {
        mutableStateListOf<PersonalEntry>().apply {
            try {
                val array = org.json.JSONArray(
                    prefs.getString(storageKey, "[]")
                )

                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)

                    add(
                        PersonalEntry(
                            obj.getLong("id"),
                            obj.getString("title"),
                            obj.optString("theme"),
                            obj.optString("verses"),
                            obj.optString("content"),
                            obj.optString("prayer")
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    var selectedId by remember { mutableStateOf<Long?>(null) }
    var title by remember { mutableStateOf("") }
    var theme by remember { mutableStateOf("") }
    var verses by remember { mutableStateOf("") }
    var content by remember { mutableStateOf("") }
    var prayer by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }

    fun persist() {
        val array = org.json.JSONArray()

        entries.forEach { entry ->
            array.put(
                org.json.JSONObject().apply {
                    put("id", entry.id)
                    put("title", entry.title)
                    put("theme", entry.theme)
                    put("verses", entry.verses)
                    put("content", entry.content)
                    put("prayer", entry.prayer)
                }
            )
        }

        prefs.edit().putString(storageKey, array.toString()).apply()
    }

    fun clearForm() {
        selectedId = null
        title = ""
        theme = ""
        verses = ""
        content = ""
        prayer = ""
        editing = false
    }

    PageTitle(
        if (kind == "Estudo") "Meus estudos bíblicos" else "Meus devocionais",
        if (kind == "Estudo") "Crie e organize seus estudos das Escrituras."
        else "Crie e guarde suas próprias reflexões e orações."
    )

    Button(
        onClick = {
            clearForm()
            editing = true
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("＋ Criar $kind")
    }

    if (editing) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    if (selectedId == null) "Novo $kind" else "Editar $kind",
                    color = Gold,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    title,
                    { title = it },
                    label = { Text("Título") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    theme,
                    { theme = it },
                    label = { Text("Tema") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    verses,
                    { verses = it },
                    label = { Text("Referências bíblicas") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    content,
                    { content = it },
                    label = {
                        Text(
                            if (kind == "Estudo") "Conteúdo e anotações do estudo"
                            else "Reflexão"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 5
                )

                OutlinedTextField(
                    prayer,
                    { prayer = it },
                    label = {
                        Text(
                            if (kind == "Estudo") "Conclusão / observações"
                            else "Oração"
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )

                Button(
                    onClick = {
                        if (title.isNotBlank()) {
                            val entry = PersonalEntry(
                                selectedId ?: System.currentTimeMillis(),
                                title.trim(),
                                theme.trim(),
                                verses.trim(),
                                content.trim(),
                                prayer.trim()
                            )

                            val index = entries.indexOfFirst {
                                it.id == entry.id
                            }

                            if (index >= 0) {
                                entries[index] = entry
                            } else {
                                entries.add(entry)
                            }

                            persist()
                            clearForm()
                        }
                    },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Salvar $kind")
                }

                OutlinedButton(
                    onClick = { clearForm() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancelar")
                }
            }
        }
    }

    if (entries.isEmpty()) {
        Text(
            "Você ainda não criou nenhum ${kind.lowercase()}. Toque em Criar para começar.",
            color = Muted
        )
    }

    entries.sortedByDescending { it.id }.forEach { entry ->
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(
                    entry.title,
                    color = Gold,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                if (entry.theme.isNotBlank()) {
                    Text("Tema: ${entry.theme}", color = Cream)
                }

                if (entry.verses.isNotBlank()) {
                    Text("Versículos: ${entry.verses}", color = Gold)
                }

                if (entry.content.isNotBlank()) {
                    Text(entry.content, color = Cream)
                }

                if (entry.prayer.isNotBlank()) {
                    Text(
                        if (kind == "Estudo") "Conclusão / observações"
                        else "Oração",
                        color = Gold,
                        fontWeight = FontWeight.Bold
                    )

                    Text(entry.prayer, color = Cream)
                }

                HorizontalDivider(color = Gold.copy(alpha = .3f))

                Button(
                    onClick = {
                        val prompt = """
                            Quero aprofundar este $kind bíblico.
                            Não altere meu texto original.

                            Título: ${entry.title}
                            Tema: ${entry.theme}
                            Referências bíblicas: ${entry.verses}
                            Meu conteúdo: ${entry.content}
                            ${if (kind == "Estudo") "Conclusão e observações:" else "Minha oração:"} ${entry.prayer}

                            Ajude-me a compreender o assunto com profundidade.
                            Apresente contexto histórico e literário, explique as passagens,
                            indique referências bíblicas relacionadas e aplicações práticas.
                            Diferencie o que o texto bíblico afirma das interpretações.
                            Não invente versículos, citações ou dados históricos.
                            Se houver diferentes interpretações cristãs relevantes,
                            explique-as com equilíbrio.
                        """.trimIndent()

                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, prompt)
                        }

                        context.startActivity(
                            Intent.createChooser(intent, "Aprofundar com IA")
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aprofundar com IA")
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = {
                            selectedId = entry.id
                            title = entry.title
                            theme = entry.theme
                            verses = entry.verses
                            content = entry.content
                            prayer = entry.prayer
                            editing = true
                        }
                    ) {
                        Text("Editar", color = Gold)
                    }

                    TextButton(
                        onClick = {
                            entries.remove(entry)
                            persist()
                        }
                    ) {
                        Text("Excluir", color = Color.Red)
                    }
                }
            }
        }
    }
}

@Composable
fun NotesScreen(
    note: String,
    onNoteChange: (String) -> Unit
) {
    PageTitle(
        "Minhas anotações",
        "Suas observações ficam salvas neste aparelho."
    )

    OutlinedTextField(
        value = note,
        onValueChange = onNoteChange,
        label = { Text("Escreva sua anotação") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 7
    )

    Text("Salvamento automático ativado.", color = Gold, fontSize = 13.sp)
}

@Composable
fun FavoritesScreen(
    favorites: Set<String>,
    onRemove: (String) -> Unit
) {
    PageTitle("Favoritos", "Versículos salvos durante a leitura.")

    if (favorites.isEmpty()) {
        Text(
            "Você ainda não salvou versículos. Abra a Bíblia e toque em Favoritar.",
            color = Muted
        )
    } else {
        favorites.sorted().forEach { key ->
            Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        key,
                        color = Cream,
                        modifier = Modifier.weight(1f)
                    )

                    TextButton(onClick = { onRemove(key) }) {
                        Text("Remover", color = Gold)
                    }
                }
            }
        }

        Text(
            "Os favoritos guardam a referência e a tradução. Abra a mesma versão, livro e capítulo na Bíblia para reler.",
            color = Muted,
            fontSize = 13.sp
        )
    }
}

@Composable
fun CharactersScreen() {
    PageTitle(
        "Personagens bíblicos",
        "Conheça algumas figuras das Escrituras."
    )

    listOf(
        "Moisés" to "Liderou o povo de Israel na saída do Egito e recebeu a Lei.",
        "Davi" to "Rei de Israel, conhecido pelos salmos e por sua trajetória registrada em Samuel.",
        "Elias" to "Profeta que confrontou a idolatria no reino de Israel.",
        "Paulo" to "Apóstolo que anunciou o evangelho entre os gentios e escreveu cartas às igrejas."
    ).forEach { (name, description) ->
        ActionCard(name, description) {}
    }
}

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

private val bibleDictionary = listOf(
    BibleDictionaryEntry(
        "Adonai", "Hebraico", "אֲדֹנָי", "Adonai",
        "Senhor; forma reverencial relacionada a senhorio e autoridade.",
        "Título usado para se referir a Deus, ressaltando sua soberania.",
        "Gênesis 15:2; Isaías 6:1; Salmos 8:1",
        "Na leitura judaica, é frequentemente pronunciado no lugar do tetragrama YHWH."
    ),
    BibleDictionaryEntry(
        "Ahavah", "Hebraico", "אַהֲבָה", "Ahavah",
        "Amor, afeição ou dedicação.",
        "Pode descrever amor humano, familiar e o amor relacionado à aliança com Deus.",
        "Deuteronômio 6:5; Cantares 8:7"
    ),
    BibleDictionaryEntry(
        "Amen", "Hebraico", "אָמֵן", "Amen",
        "Verdadeiramente; assim seja; expressão de confirmação.",
        "Expressa concordância, confiança e afirmação da veracidade de uma declaração.",
        "Números 5:22; Deuteronômio 27:15; Neemias 8:6"
    ),
    BibleDictionaryEntry(
        "Berit", "Hebraico", "בְּרִית", "Berit",
        "Aliança, pacto ou compromisso formal.",
        "Termo central para as alianças descritas entre Deus e pessoas ou seu povo.",
        "Gênesis 9:9; Gênesis 15:18; Êxodo 24:8; Jeremias 31:31"
    ),
    BibleDictionaryEntry(
        "Chesed", "Hebraico", "חֶסֶד", "Chesed",
        "Bondade, lealdade, misericórdia ou amor fiel.",
        "Descreve frequentemente a fidelidade amorosa de Deus à sua aliança.",
        "Êxodo 34:6; Salmos 136; Miqueias 7:18-20",
        "A tradução depende do contexto; não existe uma única palavra portuguesa que cubra todos os sentidos."
    ),
    BibleDictionaryEntry(
        "Elohim", "Hebraico", "אֱלֹהִים", "Elohim",
        "Deus; também pode designar seres divinos ou autoridades em determinados contextos.",
        "É um dos principais termos usados no Antigo Testamento para Deus.",
        "Gênesis 1:1; Gênesis 1:26; Salmos 82:1"
    ),
    BibleDictionaryEntry(
        "Emunah", "Hebraico", "אֱמוּנָה", "Emunah",
        "Firmeza, fidelidade, constância ou confiança.",
        "Relaciona-se à fidelidade e à confiança perseverante em Deus.",
        "Habacuque 2:4; Salmos 33:4; Deuteronômio 32:4"
    ),
    BibleDictionaryEntry(
        "Hallelu-Yah", "Hebraico", "הַלְלוּ־יָהּ", "Hallelu-Yah",
        "Louvai a Yah; expressão de louvor.",
        "Convite ou ordem para louvar o Senhor.",
        "Salmos 104:35; Salmos 150:1-6",
        "A expressão combina o verbo halal, louvar, com Yah, forma abreviada do nome divino."
    ),
    BibleDictionaryEntry(
        "Mashiach", "Hebraico", "מָשִׁיחַ", "Mashiach",
        "Ungido; pessoa consagrada por meio da unção.",
        "Designa reis, sacerdotes e, em determinados textos, a figura esperada do Messias.",
        "1 Samuel 16:13; Salmos 2:2; Daniel 9:25-26"
    ),
    BibleDictionaryEntry(
        "Mishpat", "Hebraico", "מִשְׁפָּט", "Mishpat",
        "Juízo, decisão judicial, direito ou justiça.",
        "Refere-se à administração da justiça e ao julgamento correto.",
        "Deuteronômio 16:18-20; Salmos 89:14; Miqueias 6:8"
    ),
    BibleDictionaryEntry(
        "Ruach", "Hebraico", "רוּחַ", "Ruach",
        "Vento, sopro ou espírito.",
        "Pode designar o vento, o fôlego de vida, a disposição interior ou o Espírito de Deus.",
        "Gênesis 1:2; Gênesis 2:7; Ezequiel 37:1-14"
    ),
    BibleDictionaryEntry(
        "Shalom", "Hebraico", "שָׁלוֹם", "Shalom",
        "Paz, integridade, bem-estar ou condição de plenitude.",
        "Não significa apenas ausência de conflito; pode expressar segurança, harmonia e prosperidade.",
        "Números 6:26; Isaías 9:6; Isaías 26:3"
    ),
    BibleDictionaryEntry(
        "Shema", "Hebraico", "שְׁמַע", "Shema",
        "Ouve; escuta; presta atenção.",
        "Abre a declaração de Deuteronômio 6:4, que convoca Israel a ouvir e reconhecer a unicidade do Senhor.",
        "Deuteronômio 6:4-9"
    ),
    BibleDictionaryEntry(
        "Sheol", "Hebraico", "שְׁאוֹל", "Sheol",
        "Termo associado à morada dos mortos.",
        "No Antigo Testamento, designa o domínio ou condição dos mortos; o sentido exato varia conforme o texto.",
        "Jó 14:13; Salmos 16:10; Eclesiastes 9:10"
    ),
    BibleDictionaryEntry(
        "Shabbat", "Hebraico", "שַׁבָּת", "Shabbat",
        "Descanso; cessação do trabalho.",
        "Dia de descanso estabelecido na legislação de Israel e associado à criação e à aliança.",
        "Gênesis 2:2-3; Êxodo 20:8-11; Deuteronômio 5:12-15"
    ),
    BibleDictionaryEntry(
        "Torah", "Hebraico", "תּוֹרָה", "Torah",
        "Instrução, ensino ou lei.",
        "Pode designar a instrução divina e, em sentido específico, os cinco primeiros livros da Bíblia.",
        "Deuteronômio 4:8; Salmos 1:2; Salmos 119"
    ),
    BibleDictionaryEntry(
        "YHWH", "Hebraico", "יהוה", "YHWH",
        "Tetragrama, composto pelas quatro consoantes do nome divino.",
        "Nome próprio de Deus revelado nas Escrituras hebraicas.",
        "Êxodo 3:14-15; Êxodo 6:2-3; Salmos 83:18",
        "A pronúncia antiga exata é objeto de estudo. Yahweh é uma reconstrução acadêmica comum."
    ),
    BibleDictionaryEntry(
        "Tsedaqah", "Hebraico", "צְדָקָה", "Tsedaqah",
        "Justiça, retidão ou comportamento correto.",
        "Pode expressar a justiça de Deus e a conduta justa exigida de seu povo.",
        "Gênesis 15:6; Salmos 24:5; Isaías 1:27"
    ),
    BibleDictionaryEntry(
        "Abba", "Aramaico", "אַבָּא", "Abba",
        "Pai; forma de tratamento familiar e respeitosa.",
        "É preservado no Novo Testamento em orações que expressam relação filial com Deus.",
        "Marcos 14:36; Romanos 8:15; Gálatas 4:6",
        "A palavra aparece em texto grego como transliteração de uma expressão aramaica."
    ),
    BibleDictionaryEntry(
        "Ephphatha", "Aramaico", "אֶפְּתַח", "Ephphatha",
        "Abre-te.",
        "Expressão pronunciada por Jesus no episódio da cura de um homem com dificuldades de audição e fala.",
        "Marcos 7:34"
    ),
    BibleDictionaryEntry(
        "Maranatha", "Aramaico", "מָרַנָא תָא", "Maranatha",
        "Expressão interpretada como 'Nosso Senhor, vem' ou 'Nosso Senhor veio', conforme a análise.",
        "Aparece no encerramento de 1 Coríntios como expressão de expectativa e devoção cristã.",
        "1 Coríntios 16:22",
        "A interpretação depende da análise linguística da expressão aramaica."
    ),
    BibleDictionaryEntry(
        "Raca", "Aramaico", "רֵיקָא", "Raqa",
        "Expressão depreciativa relacionada à ideia de vazio ou falta de valor.",
        "Jesus a menciona ao ensinar sobre insultos, ira e responsabilidade moral.",
        "Mateus 5:22"
    ),
    BibleDictionaryEntry(
        "Talitha koum", "Aramaico", "טְלִיתָא קוּמִי", "Talitha koum",
        "Menina, levanta-te.",
        "Palavras preservadas por Marcos na narrativa em que Jesus restaura a menina à vida.",
        "Marcos 5:41"
    ),
    BibleDictionaryEntry(
        "Mammon", "Aramaico", "מָמוֹנָא", "Mammon",
        "Riqueza ou bens materiais.",
        "É usado por Jesus como representação da riqueza quando esta passa a ocupar o lugar de senhor na vida humana.",
        "Mateus 6:24; Lucas 16:9-13"
    ),
    BibleDictionaryEntry(
        "Agape", "Grego koiné", "ἀγάπη", "Agápē",
        "Amor, afeição ou dedicação.",
        "No Novo Testamento, descreve o amor e a dedicação, incluindo o amor de Deus e o amor ao próximo.",
        "João 3:16; 1 Coríntios 13; 1 João 4:8"
    ),
    BibleDictionaryEntry(
        "Aletheia", "Grego koiné", "ἀλήθεια", "Alētheia",
        "Verdade; realidade em oposição à falsidade.",
        "Pode designar a verdade de Deus, a confiabilidade da mensagem e a verdade revelada em Cristo.",
        "João 1:14; João 8:32; João 14:6"
    ),
    BibleDictionaryEntry(
        "Apostolos", "Grego koiné", "ἀπόστολος", "Apóstolos",
        "Enviado, mensageiro ou representante com uma missão.",
        "Designa especialmente os enviados por Jesus para testemunhar e anunciar o Evangelho.",
        "Marcos 3:14; Atos 1:21-26; Efésios 2:20"
    ),
    BibleDictionaryEntry(
        "Basileia", "Grego koiné", "βασιλεία", "Basileia",
        "Reino, domínio ou governo real.",
        "A expressão Reino de Deus aponta para o governo e a soberania divina.",
        "Mateus 6:33; Marcos 1:15; Lucas 17:20-21"
    ),
    BibleDictionaryEntry(
        "Dikaiosyne", "Grego koiné", "δικαιοσύνη", "Dikaiosýnē",
        "Justiça, retidão ou condição de justo.",
        "É importante nos escritos de Paulo e nos ensinamentos de Jesus sobre a justiça.",
        "Mateus 5:6; Romanos 1:17; Romanos 3:21-26"
    ),
    BibleDictionaryEntry(
        "Dikaiosis", "Grego koiné", "δικαίωσις", "Dikaíōsis",
        "Justificação ou ato de declarar justo.",
        "Termo relacionado à linguagem paulina sobre a justificação diante de Deus.",
        "Romanos 4:25; Romanos 5:18"
    ),
    BibleDictionaryEntry(
        "Ekklēsia", "Grego koiné", "ἐκκλησία", "Ekklēsia",
        "Assembleia ou reunião de pessoas convocadas.",
        "No Novo Testamento, designa a comunidade cristã, local ou universal.",
        "Mateus 16:18; Atos 2:42; 1 Coríntios 12:27"
    ),
    BibleDictionaryEntry(
        "Eleos", "Grego koiné", "ἔλεος", "Éleos",
        "Misericórdia, compaixão ou piedade.",
        "Descreve a misericórdia demonstrada por Deus e a compaixão que deve existir entre as pessoas.",
        "Mateus 9:13; Lucas 10:37; Efésios 2:4"
    ),
    BibleDictionaryEntry(
        "Euangelion", "Grego koiné", "εὐαγγέλιον", "Euangélion",
        "Boa notícia ou anúncio de boas novas.",
        "Designa a mensagem cristã sobre Jesus Cristo, sua morte e ressurreição.",
        "Marcos 1:1; Romanos 1:16; 1 Coríntios 15:1-4"
    ),
    BibleDictionaryEntry(
        "Hagios", "Grego koiné", "ἅγιος", "Hágios",
        "Santo; separado ou consagrado.",
        "É aplicado a Deus, ao Espírito Santo e às pessoas pertencentes a Deus.",
        "Mateus 1:18; 1 Pedro 1:15-16; Apocalipse 4:8"
    ),
    BibleDictionaryEntry(
        "Hagiasmos", "Grego koiné", "ἁγιασμός", "Hagiasmós",
        "Santificação ou consagração.",
        "Descreve a condição e o processo de separação para Deus e crescimento em santidade.",
        "Romanos 6:19; 1 Tessalonicenses 4:3-7; Hebreus 12:14"
    ),
    BibleDictionaryEntry(
        "Hamartia", "Grego koiné", "ἁμαρτία", "Hamartía",
        "Pecado ou transgressão.",
        "Termo central para a condição e as ações humanas contrárias à vontade de Deus.",
        "Romanos 3:23; Romanos 6:23; 1 João 3:4"
    ),
    BibleDictionaryEntry(
        "Charis", "Grego koiné", "χάρις", "Cháris",
        "Graça, favor ou benefício concedido.",
        "No ensino cristão, está ligada à bondade de Deus e à salvação que não é conquistada por mérito humano.",
        "Romanos 3:24; Efésios 2:8-9; Tito 2:11"
    ),
    BibleDictionaryEntry(
        "Koinonia", "Grego koiné", "κοινωνία", "Koinōnía",
        "Comunhão, participação ou compartilhamento.",
        "Descreve a participação dos cristãos na fé e a comunhão entre os membros da comunidade.",
        "Atos 2:42; 1 Coríntios 1:9; 1 João 1:3"
    ),
    BibleDictionaryEntry(
        "Logos", "Grego koiné", "λόγος", "Lógos",
        "Palavra, discurso, mensagem ou razão.",
        "Em João 1, identifica Jesus Cristo como o Verbo que estava com Deus e era Deus.",
        "João 1:1-14; Apocalipse 19:13"
    ),
    BibleDictionaryEntry(
        "Metanoia", "Grego koiné", "μετάνοια", "Metánoia",
        "Mudança de mente ou reconsideração.",
        "É usado para o arrependimento, que envolve mudança de orientação diante de Deus.",
        "Mateus 3:8; Atos 2:38; 2 Coríntios 7:10"
    ),
    BibleDictionaryEntry(
        "Pistis", "Grego koiné", "πίστις", "Pístis",
        "Fé, confiança ou fidelidade.",
        "Pode expressar confiança em Deus, crença e fidelidade.",
        "Romanos 1:17; Hebreus 11:1; Tiago 2:17"
    ),
    BibleDictionaryEntry(
        "Pneuma", "Grego koiné", "πνεῦμα", "Pneuma",
        "Espírito, sopro ou vento.",
        "Pode se referir ao Espírito Santo, ao espírito humano ou ao vento, conforme o contexto.",
        "João 3:5-8; João 4:24; Atos 2:4"
    ),
    BibleDictionaryEntry(
        "Soteria", "Grego koiné", "σωτηρία", "Sōtēría",
        "Salvação, libertação ou preservação.",
        "Refere-se à salvação oferecida por Deus e à libertação realizada por meio de Cristo.",
        "Lucas 19:9; Atos 4:12; Efésios 1:13"
    ),
    BibleDictionaryEntry(
        "Soter", "Grego koiné", "σωτήρ", "Sōtḗr",
        "Salvador ou libertador.",
        "Título aplicado a Deus e a Jesus Cristo.",
        "Lucas 2:11; Tito 2:13; 2 Pedro 1:1"
    ),
    BibleDictionaryEntry(
        "Centurio", "Latim / Romano", "Centurio", "Centurio",
        "Centurião; oficial que comandava uma centúria no exército romano.",
        "O Novo Testamento menciona centuriões em narrativas sobre Jesus e a expansão da Igreja.",
        "Mateus 8:5-13; Marcos 15:39; Atos 10:1",
        "O termo é latino e pertence à organização militar romana."
    ),
    BibleDictionaryEntry(
        "Civitas", "Latim / Romano", "Civitas", "Civitas",
        "Cidadania, comunidade política ou corpo de cidadãos.",
        "Ajuda a compreender a linguagem de cidadania e pertencimento no mundo romano.",
        "Atos 22:25-29; Filipenses 3:20"
    ),
    BibleDictionaryEntry(
        "Denarius", "Latim / Romano", "Denarius", "Denarius",
        "Denário; moeda romana de prata.",
        "Aparece em narrativas sobre impostos, pagamentos e parábolas.",
        "Mateus 18:28; Mateus 20:2; Mateus 22:19"
    ),
    BibleDictionaryEntry(
        "Imperator", "Latim / Romano", "Imperator", "Imperator",
        "Comandante militar; título associado ao poder imperial romano.",
        "Ajuda a entender o ambiente político do Império Romano no período do Novo Testamento.",
        "Lucas 2:1; João 19:12-15",
        "A Bíblia grega usa termos próprios para César e para o imperador; Imperator é o termo latino."
    ),
    BibleDictionaryEntry(
        "Legio", "Latim / Romano", "Legio", "Legio",
        "Legião; grande unidade militar romana.",
        "A palavra aparece em um episódio de libertação narrado nos Evangelhos.",
        "Marcos 5:9; Lucas 8:30",
        "O nome Legião é usado na narrativa como referência à grande quantidade."
    ),
    BibleDictionaryEntry(
        "Pax", "Latim", "Pax", "Pax",
        "Paz; ausência de guerra ou condição de tranquilidade.",
        "É uma equivalência latina comum para o conceito de paz, embora não seja a palavra original dos textos hebraicos e gregos.",
        "João 14:27; Romanos 5:1",
        "No contexto romano, Pax também aparece como conceito político e imperial."
    ),
    BibleDictionaryEntry(
        "Praetorium", "Latim / Romano", "Praetorium", "Praetorium",
        "Pretório; sede ou residência oficial de autoridade romana.",
        "O termo aparece nos relatos da prisão e julgamento de Jesus e em outros textos do Novo Testamento.",
        "Mateus 27:27; João 18:28; Filipenses 1:13"
    ),
    BibleDictionaryEntry(
        "Testamentum", "Latim", "Testamentum", "Testamentum",
        "Testamento, disposição formal ou aliança.",
        "É o termo latino tradicional que deu origem à nomenclatura Antigo Testamento e Novo Testamento.",
        "Mateus 26:28; 2 Coríntios 3:6; Hebreus 9:15",
        "A expressão grega diathēkē pode significar aliança ou disposição testamentária conforme o contexto."
    ),
    BibleDictionaryEntry(
        "Verbum", "Latim", "Verbum", "Verbum",
        "Palavra ou expressão.",
        "Na tradição latina, Verbum é usado para traduzir o grego Logos em João 1.",
        "João 1:1-14",
        "É uma tradução latina, não a palavra original do Evangelho de João."
    )
)

@Composable
fun DictionaryScreen() {
    var search by remember { mutableStateOf("") }
    var selectedLanguage by remember { mutableStateOf("Todos") }
    var selected by remember { mutableStateOf<BibleDictionaryEntry?>(null) }

    val languages = listOf(
        "Todos",
        "Hebraico",
        "Aramaico",
        "Grego koiné",
        "Latim",
        "Latim / Romano"
    )

    val filtered = bibleDictionary
        .filter {
            selectedLanguage == "Todos" ||
                it.language == selectedLanguage
        }
        .filter {
            it.word.contains(search, ignoreCase = true) ||
                it.original.contains(search, ignoreCase = true) ||
                it.transliteration.contains(search, ignoreCase = true) ||
                it.definition.contains(search, ignoreCase = true) ||
                it.biblicalMeaning.contains(search, ignoreCase = true) ||
                it.references.contains(search, ignoreCase = true) ||
                it.language.contains(search, ignoreCase = true)
        }
        .sortedBy { it.word }

    PageTitle(
        "Dicionário bíblico",
        "Consulte termos das línguas bíblicas e do mundo romano."
    )

    OutlinedTextField(
        value = search,
        onValueChange = {
            search = it
            selected = null
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Pesquisar palavra, idioma ou significado") },
        singleLine = true
    )

    Text("Filtrar por idioma", color = Gold, fontWeight = FontWeight.Bold)

    var languageMenu by remember { mutableStateOf(false) }

    Box {
        OutlinedButton(
            onClick = { languageMenu = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(selectedLanguage)
            Spacer(Modifier.weight(1f))
            Text("▼")
        }

        DropdownMenu(
            expanded = languageMenu,
            onDismissRequest = { languageMenu = false }
        ) {
            languages.forEach { language ->
                DropdownMenuItem(
                    text = { Text(language) },
                    onClick = {
                        selectedLanguage = language
                        selected = null
                        languageMenu = false
                    }
                )
            }
        }
    }

    if (selected != null) {
        val entry = selected!!

        TextButton(onClick = { selected = null }) {
            Text("← Voltar à lista", color = Gold)
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    entry.word,
                    color = Gold,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(entry.language, color = Muted)

                HorizontalDivider(color = Gold.copy(alpha = .4f))

                Text("Forma original", color = Gold, fontWeight = FontWeight.Bold)
                Text(entry.original, color = Cream, fontSize = 23.sp)

                Text("Transliteração", color = Gold, fontWeight = FontWeight.Bold)
                Text(entry.transliteration, color = Cream)

                Text("Definição", color = Gold, fontWeight = FontWeight.Bold)
                Text(entry.definition, color = Cream)

                Text("Uso bíblico", color = Gold, fontWeight = FontWeight.Bold)
                Text(entry.biblicalMeaning, color = Cream)

                Text("Referências bíblicas", color = Gold, fontWeight = FontWeight.Bold)
                Text(entry.references, color = Cream)

                if (entry.notes.isNotBlank()) {
                    Text("Nota linguística e histórica", color = Gold, fontWeight = FontWeight.Bold)
                    Text(entry.notes, color = Cream)
                }
            }
        }
    } else {
        Text(
            "${filtered.size} verbetes encontrados",
            color = Muted
        )

        filtered.forEach { entry ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selected = entry },
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        entry.word,
                        color = Gold,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "${entry.language} • ${entry.original}",
                        color = Muted,
                        fontSize = 12.sp
                    )

                    Text(entry.definition, color = Cream)

                    Text(
                        "Consultar verbete →",
                        color = Gold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            Text("Nenhum verbete encontrado.", color = Muted)
        }
    }
}

data class SongEntry(
    val number: Int,
    val title: String,
    val category: String,
    val lyrics: String = ""
)

private fun loadHarpaSongs(context: Context): List<SongEntry> {
    val jsonText = context.assets.open("harpa_crista_640_hinos.json")
        .bufferedReader(Charsets.UTF_8)
        .use { it.readText() }

    val root = org.json.JSONObject(jsonText)
    val result = mutableListOf<SongEntry>()

    for (number in 1..640) {
        val item = root.optJSONObject(number.toString()) ?: continue

        val fullTitle = item.optString("hino", "Hino $number")
        val title = fullTitle.substringAfter(" - ", fullTitle).trim()
        val chorus = item.optString("coro", "").trim()
        val versesObject = item.optJSONObject("verses")

        val verseLines = mutableListOf<Pair<Int, String>>()
        if (versesObject != null) {
            val keys = versesObject.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val verseNumber = key.toIntOrNull() ?: continue
                val verseText = versesObject.optString(key, "")
                    .replace(Regex("\\s*<br\\s*/?>\\s*", RegexOption.IGNORE_CASE), "\n")
                    .trim()
                if (verseText.isNotBlank()) {
                    verseLines.add(verseNumber to verseText)
                }
            }
        }

        val lyrics = buildString {
            verseLines.sortedBy { it.first }.forEach { (verseNumber, verseText) ->
                if (isNotEmpty()) append("\n\n")
                append("Estrofe ")
                append(verseNumber)
                append("\n")
                append(verseText)
            }

            if (chorus.isNotBlank()) {
                val formattedChorus = chorus
                    .replace(Regex("\\s*<br\\s*/?>\\s*", RegexOption.IGNORE_CASE), "\n")
                    .trim()

                if (isNotEmpty()) append("\n\n")
                append("Coro\n")
                append(formattedChorus)
            }
        }

        result.add(
            SongEntry(
                number = number,
                title = title.ifBlank { "Hino $number" },
                category = "Harpa Cristã",
                lyrics = lyrics
            )
        )
    }

    return result
}

@Composable
fun SongsScreen(prefs: android.content.SharedPreferences) {
    val tts = rememberTts()
    val context = LocalContext.current

    var harpaSongs by remember { mutableStateOf<List<SongEntry>>(emptyList()) }
    var harpaLoading by remember { mutableStateOf(true) }
    var harpaError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(context) {
        harpaLoading = true
        harpaError = null
        try {
            harpaSongs = withContext(Dispatchers.IO) {
                loadHarpaSongs(context.applicationContext)
            }
            if (harpaSongs.isEmpty()) {
                harpaError = "O arquivo JSON foi carregado, mas não contém hinos válidos."
            }
        } catch (e: Exception) {
            harpaSongs = emptyList()
            harpaError = "Não foi possível carregar a Harpa. Confira se harpa_crista_640_hinos.json está em app/src/main/assets."
        } finally {
            harpaLoading = false
        }
    }

    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("Harpa Cristã") }
    var selected by remember { mutableStateOf<SongEntry?>(null) }
    var showAddForm by remember { mutableStateOf(false) }

    val customSongs = remember {
        mutableStateListOf<SongEntry>().apply {
            try {
                val array = org.json.JSONArray(
                    prefs.getString(SONGS_PREF, "[]")
                )

                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(
                        SongEntry(
                            item.getInt("number"),
                            item.getString("title"),
                            "Corinho",
                            item.optString("lyrics")
                        )
                    )
                }
            } catch (_: Exception) {
            }
        }
    }

    var favorites by remember {
        mutableStateOf(
            prefs.getStringSet(
                SONG_FAVORITES_PREF,
                emptySet()
            )?.toSet() ?: emptySet()
        )
    }

    var newTitle by remember { mutableStateOf("") }
    var newLyrics by remember { mutableStateOf("") }

    fun saveCustomSongs() {
        val array = org.json.JSONArray()

        customSongs.forEach {
            array.put(
                org.json.JSONObject().apply {
                    put("number", it.number)
                    put("title", it.title)
                    put("lyrics", it.lyrics)
                }
            )
        }

        prefs.edit()
            .putString(SONGS_PREF, array.toString())
            .apply()
    }

    fun toggleFavorite(song: SongEntry) {
        val key = "${song.category}:${song.number}:${song.title}"

        favorites = if (key in favorites) {
            favorites - key
        } else {
            favorites + key
        }

        prefs.edit()
            .putStringSet(
                SONG_FAVORITES_PREF,
                favorites.toMutableSet()
            )
            .apply()
    }

    val allSongs = harpaSongs + customSongs

    val filteredSongs = allSongs.filter { song ->
        val key = "${song.category}:${song.number}:${song.title}"

        val matchesCategory =
            category == "Todos" ||
                song.category == category ||
                (category == "Favoritos" && key in favorites)

        val matchesSearch =
            search.isBlank() ||
                song.title.contains(search, ignoreCase = true) ||
                song.number.toString().contains(search) ||
                song.lyrics.contains(search, ignoreCase = true)

        matchesCategory && matchesSearch
    }.sortedWith(
        compareBy<SongEntry> { it.category }.thenBy { it.number }
    )

    PageTitle(
        "Harpa Cristã e corinhos",
        "Hinário, cânticos e recursos de acessibilidade."
    )

    if (harpaLoading) {
        Text("Carregando os hinos da Harpa Cristã...", color = Muted)
    } else if (harpaError != null) {
        Text(harpaError!!, color = Gold, fontSize = 13.sp)
    } else {
        Text("${harpaSongs.size} hinos da Harpa carregados.", color = Muted, fontSize = 13.sp)
    }

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        listOf("Harpa Cristã", "Corinho", "Favoritos", "Todos")
            .forEach { option ->
                val label = if (option == "Harpa Cristã") "Harpa" else option

                FilterChip(
                    selected = category == option,
                    onClick = {
                        category = option
                        selected = null
                    },
                    label = { Text(label) }
                )
            }
    }

    OutlinedTextField(
        value = search,
        onValueChange = {
            search = it
            selected = null
        },
        label = { Text("Pesquisar número, título ou letra") },
        modifier = Modifier.fillMaxWidth(),
        singleLine = true
    )

    Button(
        onClick = {
            showAddForm = !showAddForm
            selected = null
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(if (showAddForm) "Fechar cadastro" else "＋ Cadastrar corinho")
    }

    if (showAddForm) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Panel)
        ) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Novo corinho",
                    color = Gold,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text("Título do corinho") },
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = newLyrics,
                    onValueChange = { newLyrics = it },
                    label = { Text("Letra autorizada (opcional)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 4
                )

                Button(
                    onClick = {
                        if (newTitle.isNotBlank()) {
                            customSongs.add(
                                SongEntry(
                                    number = customSongs.size + 1,
                                    title = newTitle.trim(),
                                    category = "Corinho",
                                    lyrics = newLyrics.trim()
                                )
                            )

                            saveCustomSongs()
                            newTitle = ""
                            newLyrics = ""
                            showAddForm = false
                        }
                    },
                    enabled = newTitle.isNotBlank(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Salvar corinho")
                }
            }
        }
    }

    if (selected != null) {
        val song = selected!!
        val key = "${song.category}:${song.number}:${song.title}"
        val isFavorite = key in favorites

        TextButton(onClick = { selected = null }) {
            Text("← Voltar ao catálogo", color = Gold)
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = Panel),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    if (song.category == "Harpa Cristã")
                        "Harpa Cristã nº ${song.number}"
                    else
                        "Corinho",
                    color = Muted
                )

                Text(
                    song.title,
                    color = Gold,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )

                HorizontalDivider(color = Gold.copy(alpha = .4f))

                if (song.lyrics.isNotBlank()) {
                    Text(
                        song.lyrics,
                        color = Cream,
                        fontSize = 17.sp,
                        lineHeight = 27.sp
                    )

                    Button(
                        onClick = {
                            tts.speak("${song.title}. ${song.lyrics}")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("▶ Ouvir letra")
                    }
                } else {
                    Text(
                        "A letra ainda não foi cadastrada nesta versão.",
                        color = Muted
                    )

                    Text(
                        "Quando você adicionar uma letra de uso autorizado, poderá ouvi-la por voz.",
                        color = Cream
                    )
                }

                OutlinedButton(
                    onClick = { toggleFavorite(song) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        if (isFavorite)
                            "★ Remover dos favoritos"
                        else
                            "☆ Adicionar aos favoritos"
                    )
                }

                OutlinedButton(
                    onClick = {
                        tts.speak(
                            "${song.category}. Número ${song.number}. ${song.title}"
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Ouvir título")
                }

                if (song.category == "Corinho") {
                    TextButton(
                        onClick = {
                            customSongs.remove(song)
                            val array = org.json.JSONArray()
                            customSongs.forEach {
                                array.put(
                                    org.json.JSONObject().apply {
                                        put("number", it.number)
                                        put("title", it.title)
                                        put("lyrics", it.lyrics)
                                    }
                                )
                            }
                            prefs.edit().putString(SONGS_PREF, array.toString()).apply()
                            selected = null
                        }
                    ) {
                        Text("Excluir corinho", color = Color.Red)
                    }
                }
            }
        }
    } else {
        Text(
            "${filteredSongs.size} cânticos encontrados",
            color = Muted
        )

        filteredSongs.forEach { song ->
            val key = "${song.category}:${song.number}:${song.title}"
            val isFavorite = key in favorites

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selected = song },
                colors = CardDefaults.cardColors(containerColor = Panel)
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(15.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            if (song.category == "Harpa Cristã")
                                "Hino ${song.number}"
                            else
                                "Corinho",
                            color = Muted,
                            fontSize = 12.sp
                        )

                        Text(
                            song.title,
                            color = Gold,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            if (song.lyrics.isNotBlank())
                                "Letra cadastrada"
                            else
                                "Somente título e identificação",
                            color = Muted,
                            fontSize = 12.sp
                        )
                    }

                    TextButton(onClick = { toggleFavorite(song) }) {
                        Text(
                            if (isFavorite) "★" else "☆",
                            color = Gold,
                            fontSize = 22.sp
                        )
                    }
                }
            }
        }

        if (filteredSongs.isEmpty()) {
            Text(
                "Nenhum cântico encontrado nesta categoria.",
                color = Muted
            )
        }
    }

    HorizontalDivider(color = Gold.copy(alpha = .4f))

    Text(
        "Atenção aos direitos autorais",
        color = Gold,
        fontWeight = FontWeight.Bold
    )

    Text(
        "O catálogo contém títulos e numeração. Letras, partituras e gravações devem ser adicionadas somente quando estiverem em domínio público ou houver autorização para uso.",
        color = Muted,
        fontSize = 13.sp
    )

    Text(
        "A numeração pode variar entre edições do hinário. Confira a edição utilizada pela sua igreja.",
        color = Muted,
        fontSize = 12.sp
    )
}
