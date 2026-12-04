
package br.com.palavradevida

import android.os.Bundle
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val Navy = Color(0xFF080D1B)
private val Panel = Color(0xFF111A2E)
private val Gold = Color(0xFFD9B66F)
private val Cream = Color(0xFFF2EBDD)
private val Muted = Color(0xFF9AACC4)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences(
            "palavra_de_vida",
            MODE_PRIVATE
        )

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

data class BibleBook(
    val id: Int,
    val abbrev: String,
    val name: String
)

data class BibleVerse(
    val number: Int,
    val text: String
)

private val bibleBookOrder = listOf(
    "gn", "ex", "lv", "nm", "dt", "js", "jz", "rt",
    "1sm", "2sm", "1rs", "2rs", "1cr", "2cr", "ed",
    "ne", "et", "job", "sl", "pv", "ec", "ct", "is",
    "jr", "lm", "ez", "dn", "os", "jl", "am", "ob",
    "jn", "mq", "na", "hc", "sf", "ag", "zc", "ml",
    "mt", "mc", "lc", "jo", "at", "rm", "1co", "2co",
    "gl", "ef", "fp", "cl", "1ts", "2ts", "1tm",
    "2tm", "tt", "fm", "hb", "tg", "1pe", "2pe",
    "1jo", "2jo", "3jo", "jd", "ap"
)

private object BibleDatabase {

    private fun open(context: Context): SQLiteDatabase {
        val file = File(context.filesDir, "bible.sqlite")

        if (!file.exists() || file.length() == 0L) {
            file.delete()

            context.assets.open("bible.sqlite").use { input ->
                file.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
        }

        if (!file.exists() || file.length() == 0L) {
            throw IllegalStateException(
                "O arquivo bible.sqlite não foi encontrado nos assets."
            )
        }

        return SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
    }

    suspend fun getBooks(context: Context): List<BibleBook> =
        withContext(Dispatchers.IO) {
            val db = open(context)

            try {
                val result = mutableListOf<BibleBook>()

                db.rawQuery(
                    "SELECT id, abbrev, name FROM books",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        result.add(
                            BibleBook(
                                cursor.getInt(0),
                                cursor.getString(1),
                                cursor.getString(2)
                            )
                        )
                    }
                }

                result.sortedBy {
                    val position = bibleBookOrder.indexOf(it.abbrev)
                    if (position < 0) Int.MAX_VALUE else position
                }
            } finally {
                db.close()
            }
        }

    suspend fun getChapters(
        context: Context,
        bookId: Int
    ): List<Int> = withContext(Dispatchers.IO) {
        val db = open(context)

        try {
            val result = mutableListOf<Int>()

            db.rawQuery(
                "SELECT number FROM chapters WHERE book_id = ? ORDER BY number",
                arrayOf(bookId.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result.add(cursor.getInt(0))
                }
            }

            result
        } finally {
            db.close()
        }
    }

    suspend fun getVerses(
        context: Context,
        bookId: Int,
        chapterNumber: Int
    ): List<BibleVerse> = withContext(Dispatchers.IO) {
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

            db.rawQuery(
                query,
                arrayOf(bookId.toString(), chapterNumber.toString())
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    result.add(
                        BibleVerse(
                            cursor.getInt(0),
                            cursor.getString(1)
                        )
                    )
                }
            }

            result
        } finally {
            db.close()
        }
    }
}

@Composable
fun PalavraDeVidaApp(prefs: SharedPreferences) {
    var page by remember { mutableStateOf("Início") }

    var note by remember {
        mutableStateOf(prefs.getString("note", "") ?: "")
    }

    var favorite by remember {
        mutableStateOf(prefs.getBoolean("favorite", false))
    }

    LaunchedEffect(note, favorite) {
        prefs.edit()
            .putString("note", note)
            .putBoolean("favorite", favorite)
            .apply()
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
                                symbols[index],
                                fontSize = 22.sp,
                                color = if (page == title) Gold else Muted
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            when (page) {
                "Início" -> {
                    PageTitle(
                        "PALAVRA DE VIDA",
                        "Alimente sua fé a cada dia."
                    )

                    ActionCard("Bíblia", "Leia as Escrituras completas.") {
                        page = "Bíblia"
                    }

                    ActionCard("Devocional diário", "Uma reflexão para seu dia.") {
                        page = "Devocional"
                    }

                    ActionCard("Estudos bíblicos", "Estude passagens e temas.") {
                        page = "Estudos"
                    }

                    ActionCard("Biblioteca", "Personagens e dicionário bíblico.") {
                        page = "Biblioteca"
                    }

                    ActionCard("Minhas anotações", "Consulte suas anotações salvas.") {
                        page = "Anotações"
                    }

                    ActionCard("Versículo favorito", "Acesse seu versículo salvo.") {
                        page = "Favoritos"
                    }
                }

                "Bíblia" -> BibleScreen()

                "Estudos" -> StudyScreen()

                "Biblioteca" -> {
                    PageTitle("Biblioteca", "Explore conteúdos bíblicos.")

                    ActionCard("Personagens bíblicos", "Conheça histórias e ensinamentos.") {
                        page = "Personagens"
                    }

                    ActionCard("Dicionário bíblico", "Consulte termos das Escrituras.") {
                        page = "Dicionário"
                    }

                    ActionCard("Anotações", "Escreva e guarde suas observações.") {
                        page = "Anotações"
                    }

                    ActionCard("Favoritos", "Seus versículos salvos.") {
                        page = "Favoritos"
                    }
                }

                "Devocional" -> DevotionalScreen()

                "Anotações" -> NotesScreen(
                    note = note,
                    onNoteChange = { note = it }
                )

                "Favoritos" -> FavoritesScreen(
                    favorite = favorite,
                    onFavorite = { favorite = !favorite }
                )

                "Personagens" -> CharactersScreen()

                "Dicionário" -> DictionaryScreen()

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

@Composable
fun BibleScreen() {
    val context = LocalContext.current

    var books by remember { mutableStateOf<List<BibleBook>>(emptyList()) }
    var chapters by remember { mutableStateOf<List<Int>>(emptyList()) }
    var verses by remember { mutableStateOf<List<BibleVerse>>(emptyList()) }

    var selectedBookId by remember { mutableStateOf(-1) }
    var selectedChapter by remember { mutableStateOf(1) }

    var booksLoading by remember { mutableStateOf(true) }
    var chapterLoading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var chapterMenuOpen by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            books = BibleDatabase.getBooks(context)

            if (books.isNotEmpty()) {
                selectedBookId = books.first().id
            } else {
                error = "Nenhum livro foi encontrado no banco bíblico."
            }
        } catch (e: Exception) {
            error = "Erro ao abrir a Bíblia: ${e.message}"
        } finally {
            booksLoading = false
        }
    }

    LaunchedEffect(selectedBookId) {
        if (selectedBookId >= 0) {
            try {
                chapterLoading = true
                chapters = BibleDatabase.getChapters(context, selectedBookId)
                selectedChapter = chapters.firstOrNull() ?: 1
            } catch (e: Exception) {
                error = "Erro ao carregar capítulos: ${e.message}"
                chapters = emptyList()
            } finally {
                chapterLoading = false
            }
        }
    }

    LaunchedEffect(selectedBookId, selectedChapter) {
        if (selectedBookId >= 0) {
            try {
                verses = BibleDatabase.getVerses(
                    context,
                    selectedBookId,
                    selectedChapter
                )
                error = null
            } catch (e: Exception) {
                verses = emptyList()
                error = "Erro ao carregar versículos: ${e.message}"
            }
        }
    }

    val selectedBook = books.firstOrNull {
        it.id == selectedBookId
    }

    PageTitle("Bíblia Sagrada", "Almeida 1911")

    if (booksLoading) {
        CircularProgressIndicator(color = Gold)
        Text("Carregando os livros bíblicos...", color = Muted)
        return
    }

    if (books.isEmpty()) {
        Text(error ?: "Não foi possível carregar os livros.", color = Gold)
        return
    }

    Box {
        Button(
            onClick = { menuOpen = true },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(selectedBook?.name ?: "Escolher livro")
            Spacer(Modifier.width(8.dp))
            Text("▼")
        }

        DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
            modifier = Modifier.heightIn(max = 420.dp)
        ) {
            books.forEach { book ->
                DropdownMenuItem(
                    text = { Text(book.name) },
                    onClick = {
                        selectedBookId = book.id
                        menuOpen = false
                    }
                )
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        TextButton(
            onClick = {
                if (selectedChapter > 1) selectedChapter--
            },
            enabled = selectedChapter > 1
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
                if (selectedChapter < chapters.size) {
                    selectedChapter++
                }
            },
            enabled = selectedChapter < chapters.size
        ) {
            Text("Próximo →", color = Gold)
        }
    }

    if (chapters.isNotEmpty()) {
        Text("Escolha o capítulo", color = Muted)

        Box {
            OutlinedButton(onClick = { chapterMenuOpen = true }) {
                Text("Capítulo $selectedChapter")
                Text(" ▼")
            }

            DropdownMenu(
                expanded = chapterMenuOpen,
                onDismissRequest = { chapterMenuOpen = false },
                modifier = Modifier.heightIn(max = 350.dp)
            ) {
                chapters.forEach { chapter ->
                    DropdownMenuItem(
                        text = { Text(chapter.toString()) },
                        onClick = {
                            selectedChapter = chapter
                            chapterMenuOpen = false
                        }
                    )
                }
            }
        }
    }

    HorizontalDivider(color = Gold.copy(alpha = 0.4f))

    Text(
        "${selectedBook?.name ?: ""} $selectedChapter",
        color = Gold,
        fontSize = 23.sp,
        fontWeight = FontWeight.Bold
    )

    if (chapterLoading) {
        CircularProgressIndicator(color = Gold)
    } else if (verses.isEmpty()) {
        Text(
            error ?: "Nenhum versículo encontrado.",
            color = Muted
        )
    } else {
        verses.forEach { verse ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                    )
                )
            }
        }
    }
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
        Text(subtitle, color = Muted, fontSize = 15.sp)
    }
}

@Composable
fun ActionCard(
    title: String,
    description: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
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

@Composable
fun StudyScreen() {
    var topic by remember { mutableStateOf("") }
    var generated by remember { mutableStateOf(false) }

    PageTitle("Estudos bíblicos", "Prepare seu estudo das Escrituras.")

    OutlinedTextField(
        value = topic,
        onValueChange = {
            topic = it
            generated = false
        },
        label = { Text("Digite um tema ou passagem bíblica") },
        modifier = Modifier.fillMaxWidth(),
        minLines = 2
    )

    Button(
        onClick = { generated = topic.isNotBlank() },
        enabled = topic.isNotBlank()
    ) {
        Text("Montar roteiro de estudo")
    }

    if (generated) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(
                Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Estudo: $topic", color = Gold, fontSize = 20.sp)

                Text("1. Leitura", color = Gold, fontWeight = FontWeight.Bold)
                Text("Leia a passagem bíblica relacionada ao tema.")

                Text("2. Contexto", color = Gold, fontWeight = FontWeight.Bold)
                Text("Observe quem escreveu, para quem e em qual situação.")

                Text("3. Compreensão", color = Gold, fontWeight = FontWeight.Bold)
                Text("Identifique a mensagem principal do texto.")

                Text("4. Aplicação", color = Gold, fontWeight = FontWeight.Bold)
                Text("Reflita sobre como aplicar o ensinamento à vida.")

                Text("5. Reflexão", color = Gold, fontWeight = FontWeight.Bold)
                Text("Quais perguntas o texto desperta?")
            }
        }
    }
}

@Composable
fun DevotionalScreen() {
    PageTitle("Devocional diário", "Um momento de reflexão.")

    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp)) {
            Text("Confiança em Deus", color = Gold, fontSize = 20.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                "A confiança em Deus não depende da ausência de dificuldades. " +
                    "Ela nasce do conhecimento de Seu caráter e de Sua Palavra.",
                color = Cream,
                fontSize = 16.sp,
                style = MaterialTheme.typography.bodyLarge.copy(
                    lineHeight = 25.sp
                )
            )
            Spacer(Modifier.height(12.dp))
            Text("Leia: Provérbios 3:5-6", color = Gold)
        }
    }
}

@Composable
fun NotesScreen(
    note: String,
    onNoteChange: (String) -> Unit
) {
    PageTitle("Minhas anotações", "Suas observações ficam salvas neste aparelho.")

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
    favorite: Boolean,
    onFavorite: () -> Unit
) {
    PageTitle("Favoritos", "Seus versículos guardados.")

    if (favorite) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
            Column(Modifier.padding(18.dp)) {
                Text(
                    "O Senhor é o meu pastor; nada me faltará.",
                    color = Cream,
                    fontSize = 18.sp
                )
                Text("Salmos 23:1", color = Gold)
            }
        }

        Button(onClick = onFavorite) {
            Text("Remover favorito")
        }
    } else {
        Text("Você ainda não salvou esse versículo.", color = Muted)
    }
}

@Composable
fun CharactersScreen() {
    PageTitle("Personagens bíblicos", "Conheça algumas figuras das Escrituras.")

    listOf(
        "Moisés" to "Liderou o povo de Israel na saída do Egito.",
        "Davi" to "Rei de Israel e autor de muitos salmos.",
        "Elias" to "Profeta que confrontou a idolatria em Israel.",
        "Paulo" to "Apóstolo que anunciou o evangelho entre os gentios."
    ).forEach { (name, description) ->
        ActionCard(name, description) {}
    }
}

@Composable
fun DictionaryScreen() {
    PageTitle("Dicionário bíblico", "Alguns termos para começar.")

    listOf(
        "Aliança" to "Compromisso estabelecido por Deus.",
        "Graça" to "Favor concedido sem merecimento.",
        "Evangelho" to "Boa notícia da salvação em Jesus Cristo.",
        "Redenção" to "Ato de libertar ou resgatar."
    ).forEach { (word, meaning) ->
        ActionCard(word, meaning) {}
    }
}
