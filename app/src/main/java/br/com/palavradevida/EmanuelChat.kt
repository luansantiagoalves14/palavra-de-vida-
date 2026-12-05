
package br.com.palavradevida

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private data class EmanuelChatMessage(
    val text: String,
    val isUser: Boolean
)

@Composable
fun EmanuelChat(
    online: EmanuelOnline,
    offline: EmanuelOffline,
    mode: EmanuelMode,
    modifier: Modifier = Modifier
) {
    val messages = remember {
        mutableStateListOf<EmanuelChatMessage>()
    }

    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val navy = Color(0xFF080D1B)
    val panel = Color(0xFF111A2E)
    val gold = Color(0xFFD9B66F)
    val cream = Color(0xFFF2EBDD)

    fun sendMessage() {
        val text = input.trim()

        if (text.isEmpty() || loading) return

        messages.add(EmanuelChatMessage(text, true))
        input = ""
        loading = true
        error = ""

        val callback: (String) -> Unit = { response ->
            messages.add(EmanuelChatMessage(response, false))
            loading = false

            scope.launch {
                listState.animateScrollToItem(
                    messages.lastIndex
                )
            }
        }

        val errorCallback: (String) -> Unit = { message ->
            error = message
            loading = false
        }

        when (mode) {
            EmanuelMode.ONLINE -> {
                online.sendMessage(
                    message = text,
                    onResponse = callback,
                    onError = errorCallback
                )
            }

            EmanuelMode.OFFLINE -> {
                offline.sendMessage(
                    message = text,
                    onResponse = callback,
                    onError = errorCallback
                )
            }
        }

        scope.launch {
            listState.animateScrollToItem(
                messages.lastIndex
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(navy)
    ) {

        // Cabeçalho

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(panel)
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = "Emanuel",
                    color = gold,
                    fontSize = 23.sp
                )

                Text(
                    text = when (mode) {
                        EmanuelMode.ONLINE -> "Online • GPT-6 + Grok"
                        EmanuelMode.OFFLINE -> "Offline • Modelo local"
                    },
                    color = cream.copy(alpha = 0.7f),
                    fontSize = 12.sp
                )
            }

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (mode == EmanuelMode.ONLINE)
                    Color(0xFF174D3B)
                else
                    Color(0xFF51401D)
            ) {
                Text(
                    text = if (mode == EmanuelMode.ONLINE)
                        "ONLINE"
                    else
                        "OFFLINE",
                    color = cream,
                    modifier = Modifier.padding(
                        horizontal = 12.dp,
                        vertical = 6.dp
                    ),
                    fontSize = 11.sp
                )
            }
        }

        // Conversa

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp),
            state = listState,
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {

            if (messages.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 90.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "Emanuel",
                            color = gold,
                            fontSize = 30.sp
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = "Como posso ajudar você hoje?",
                            color = cream.copy(alpha = 0.75f),
                            fontSize = 15.sp
                        )
                    }
                }
            }

            items(messages) { message ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (message.isUser)
                        Arrangement.End
                    else
                        Arrangement.Start
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (message.isUser)
                            Color(0xFF26344D)
                        else
                            panel,
                        modifier = Modifier.widthIn(max = 310.dp)
                    ) {
                        Text(
                            text = message.text,
                            color = cream,
                            modifier = Modifier.padding(14.dp),
                            fontSize = 15.sp
                        )
                    }
                }
            }

            if (loading) {
                item {
                    Text(
                        text = "Emanuel está pensando...",
                        color = gold,
                        fontSize = 13.sp
                    )
                }
            }
        }

        // Erros

        if (error.isNotEmpty()) {
            Text(
                text = error,
                color = Color(0xFFFF8A80),
                modifier = Modifier.padding(
                    horizontal = 16.dp,
                    vertical = 6.dp
                ),
                fontSize = 12.sp
            )
        }

        // Campo de mensagem

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(panel)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text("Converse com Emanuel...")
                },
                enabled = !loading,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = cream,
                    unfocusedTextColor = cream,
                    focusedBorderColor = gold,
                    unfocusedBorderColor = Color.Gray,
                    focusedPlaceholderColor = cream.copy(alpha = 0.5f),
                    unfocusedPlaceholderColor = cream.copy(alpha = 0.5f),
                    cursorColor = gold
                ),
                maxLines = 4
            )

            Spacer(Modifier.width(8.dp))

            IconButton(
                onClick = { sendMessage() },
                enabled = input.isNotBlank() && !loading
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = "Enviar mensagem",
                    tint = if (input.isNotBlank() && !loading)
                        gold
                    else
                        Color.Gray
                )
            }
        }
    }
}
