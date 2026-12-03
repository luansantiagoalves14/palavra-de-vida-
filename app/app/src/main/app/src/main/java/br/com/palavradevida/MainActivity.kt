package br.com.palavradevida

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
                PalavraDeVidaApp()
            }
        }
    }
}

@Composable
fun PalavraDeVidaApp() {
    var selectedTab by remember { mutableIntStateOf(0) }

    val tabs = listOf(
        "Início",
        "Bíblia",
        "Estudos",
        "Biblioteca"
    )

    Scaffold(
        containerColor = Navy,
        bottomBar = {
            NavigationBar(
                containerColor = Panel,
                contentColor = Gold
            ) {
                val icons = listOf(
                    Icons.Default.Home,
                    Icons.Default.MenuBook,
                    Icons.Default.School,
                    Icons.Default.Bookmark
                )

                tabs.forEachIndexed { index, title ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = {
                            Icon(
                                imageVector = icons[index],
                                contentDescription = title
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
        when (selectedTab) {
            0 -> HomeScreen(Modifier.padding(padding))
            1 -> SimpleScreen(
                "Bíblia",
                "A leitura das Escrituras será organizada aqui.",
                Modifier.padding(padding)
            )
            2 -> SimpleScreen(
                "Estudos bíblicos",
                "Planos de 7, 30, 90 e 365 dias.",
                Modifier.padding(padding)
            )
            3 -> SimpleScreen(
                "Biblioteca",
                "Dicionário, personagens, anotações e favoritos.",
                Modifier.padding(padding)
            )
        }
    }
}

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text(
                "PALAVRA DE VIDA",
                color = Gold,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp
            )

            Spacer(Modifier.height(8.dp))

            Text(
                "Alimente sua fé\na cada dia.",
                color = Cream,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 36.sp
            )
        }

        item {
            SectionCard(
                title = "Versículo do dia",
                content = "“Lâmpada para os meus pés é tua palavra e luz para o meu caminho.”\n\nSalmos 119:105"
            )
        }

        item {
            SectionCard(
                title = "Devocional diário",
                content = "Separe alguns minutos para ler, compreender e aplicar a Palavra de Deus."
            )
        }

        item {
            SectionCard(
                title = "Estudo personalizado",
                content = "Escolha um versículo e prepare um estudo bíblico com contexto, explicação e aplicação."
            )
        }

        item {
            SectionCard(
                title = "Continue crescendo",
                content = "Explore os planos de leitura, personagens bíblicos e temas das Escrituras."
            )
        }
    }
}

@Composable
fun SimpleScreen(
    title: String,
    description: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            title,
            color = Gold,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold
        )

        Text(
            description,
            color = Muted,
            fontSize = 16.sp
        )
    }
}

@Composable
fun SectionCard(
    title: String,
    content: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = Panel
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                title,
                color = Gold,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )

            Text(
                content,
                color = Cream,
                fontSize = 15.sp,
                lineHeight = 23.sp
            )
        }
    }
}
