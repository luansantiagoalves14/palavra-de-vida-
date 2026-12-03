
package br.com.palavradevida

import android.os.Bundle
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

@Composable
fun PalavraDeVidaApp(prefs: SharedPreferences) {
    var page by remember { mutableStateOf("Início") }

    var note by remember {
        mutableStateOf(prefs.getString("note", "") ?: "")
    }

    var favorite by remember {
        mutableStateOf(
            prefs.getBoolean("favorite", false)
        )
    }

    LaunchedEffect(note, favorite) {
        prefs.edit()
            .putString("note", note)
            .putBoolean("favorite", favorite)
            .apply()
    }

    val tabs = listOf("Início", "Bíblia", "Estudos", "Biblioteca")
    val icons = listOf(
        Icons.Default.Home,
        Icons.Default.MenuBook,
        Icons.Default.School,
        Icons.Default.Bookmark
    )

    Scaffold(
        containerColor = Navy,
        bottomBar = {
            NavigationBar(containerColor = Panel) {
                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(
                        selected = page == title,
                        onClick = { page = title },
                        icon = {
                            Icon(icons[index], contentDescription = title)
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
                    PageTitle("PALAVRA DE VIDA", "Alimente sua fé a cada dia.")

                    ActionCard("Bíblia", "Leia e explore as Escrituras.") {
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

                "Bíblia" -> BibleScreen(
                    favorite = favorite,
                    onFavorite = { favorite = !favorite }
                )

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
        colors = CardDefaults.cardColors(
            containerColor = Panel
        )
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
fun BibleScreen(
    favorite: Boolean,
    onFavorite: () -> Unit
) {
    var book by remember { mutableStateOf("Salmos") }
    var chapter by remember { mutableIntStateOf(23) }

    PageTitle("Bíblia", "Navegue pela leitura bíblica.")

    OutlinedTextField(
        value = book,
        onValueChange = { book = it },
        label = { Text("Livro bíblico") },
        modifier = Modifier.fillMaxWidth()
    )

    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
    ) {
        Button(onClick = {
            if (chapter > 1) chapter--
        }) {
            Text("Anterior")
        }

        Text(
            "Capítulo $chapter",
            color = Cream,
            fontWeight = FontWeight.Bold
        )

        Button(onClick = { chapter++ }) {
            Text("Próximo")
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = Panel)) {
        Column(Modifier.padding(18.dp)) {
            Text("$book $chapter", color = Gold, fontSize = 20.sp)
            Spacer(Modifier.height(12.dp))
            Text(
                "O Senhor é o meu pastor; nada me faltará.",
                color = Cream,
                fontSize = 18.sp,
                lineHeight = 27.sp
            )
            Text("Salmos 23:1", color = Muted)
        }
    }

    Button(onClick = onFavorite) {
        Text(
            if (favorite) "Remover dos favoritos"
            else "Salvar versículo nos favoritos"
        )
    }

    Text(
        "Esta é uma demonstração inicial da leitura. " +
        "A Bíblia completa e a seleção de traduções serão integradas depois.",
        color = Muted,
        fontSize = 13.sp
    )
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

        Text(
            "Este roteiro é gerado localmente. A integração com IA será uma etapa posterior.",
            color = Muted,
            fontSize = 13.sp
        )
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
                lineHeight = 25.sp
            )
            Spacer(Modifier.height(12.dp))
            Text("Leia: Provérbios 3:5-6", color = Gold)
            Spacer(Modifier.height(12.dp))
            Text(
                "Reflexão: em quais decisões você precisa buscar a direção de Deus?",
                color = Cream
            )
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

    Text(
        "Salvamento automático ativado.",
        color = Gold,
        fontSize = 13.sp
    )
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
