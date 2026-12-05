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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class EmanuelChatMessage(
    val text: String,
    val isUser: Boolean
)

@Composable
fun EmanuelChat(
    online: EmanuelOnline,
    offline: EmanuelOffline,
    mode: EmanuelMode,
    memory: EmanuelMemory,
    modifier: Modifier = Modifier
) {
    val messages = remember(memory) {
        mutableStateListOf<EmanuelChatMessage>()
    }

    var input by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var historyLoaded by remember(memory) { mutableStateOf(false) }
    var messageSequence by remember { mutableStateOf(0L) }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val navy = Color(0xFF080D1B)
    val panel = Color(0xFF111A2E)
    val gold = Color(0xFFD9B66F)
    val cream = Color(0xFFF2EBDD)

    // Recupera o histórico salvo no banco compartilhado pelos dois modos.
    LaunchedEffect(memory) {
        historyLoaded = false

        try {
            val savedMessages = withContext(Dispatchers.IO) {
                memory.recallByCategory("chat")
            }

            messages.clear()

            savedMessages
                .sortedBy { it.key }
                .forEach { entry ->
                    val separator = entry.value.indexOf('\n')

                    if (separator > 0) {
                        val role = entry.value.substring(0, separator)
                        val messageText = entry.value.substring(separator + 1)

                        if (messageText.isNotBlank() && (role == "USER" || role == "EMANUEL")) {
                            messages.add(
                                EmanuelChatMessage(
                                    text = messageText,
                                    isUser = role == "USER"
                                )
                            )
                        }
                    }
                }

            historyLoaded = true

            if (messages.isNotEmpty()) {
                listState.animateScrollToItem(messages.lastIndex)
            }
        } catch (exception: Exception) {
            error = "Não foi possível recuperar a conversa: ${exception.message ?: "erro de memória"}"
            historyLoaded = true
        }
    }

    fun saveMessage(role: String, text: String) {
        messageSequence++
        val key = "chat_${System.currentTimeMillis()}_${messageSequence.toString().padStart(4, '0')}"
        memory.remember(
            key = key,
            value = "$role\n$text",
            category = "chat"
        )
    }

    fun sendMessage() {
        val text = input.trim()

        if (text.isEmpty() || loading || !historyLoaded) return

        messages.add(EmanuelChatMessage(text, true))
        saveMessage("USER", text)

        input = ""
        loading = true
        error = ""

        val callback: (String) -> Unit = { response ->
            scope.launch {
                try {
                    saveMessage("EMANUEL", response)
                    messages.add(EmanuelChatMessage(response, false))

                    listState.animateScrollToItem(messages.lastIndex)
                } catch (exception: Exception) {
                    error = "A resposta chegou, mas não foi possível salvá-la na memória."
                    messages.add(EmanuelChatMessage(response, false))
                } finally {
                    loading = false
                }
            }
        }

        val errorCallback: (String) -> Unit = { message ->
            scope.launch {
                error = message
                loading = false
            }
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
            if (messages.isNotEmpty()) {
                listState.animateScrollToItem(messages.lastIndex)
            }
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
                        EmanuelMode.ONLINE -> "Online • IA em nuvem"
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
                    text = if (mode == EmanuelMode.ONLINE) "ONLINE" else "OFFLINE",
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
            if (!historyLoaded) {
                item {
                    Text(
                        text = "Carregando memória...",
                        color = gold,
                        modifier = Modifier.padding(top = 24.dp)
                    )
                }
            } else if (messages.isEmpty()) {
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
                enabled = !loading && historyLoaded,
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
                enabled = input.isNotBlank() && !loading && historyLoaded
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = "Enviar mensagem",
                    tint = if (input.isNotBlank() && !loading && historyLoaded)
                        gold
                    else
                        Color.Gray
                )
            }
        }
    }
}
