package com.shohlabs.langlearn.ui.duels

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.shohlabs.langlearn.R
import com.shohlabs.langlearn.ui.components.AppCard

enum class DuelsSegment { CHAIN, LEAGUES, SPRINT }

private data class DuelMove(
    val player: String,
    val word: String,
    val isBot: Boolean = false,
)

private val SAMPLE_BOT_VOCAB = mapOf(
    'e' to listOf("egg", "elephant", "eagle", "earth", "example"),
    'g' to listOf("garden", "green", "glass", "giant", "gift"),
    'n' to listOf("night", "notebook", "nature", "number", "nest"),
    't' to listOf("tree", "train", "table", "tiger", "town"),
    'd' to listOf("dushanbe", "day", "door", "desk", "duck"),
    'k' to listOf("key", "kitchen", "king", "kite", "kitten"),
    'r' to localizedBotWordsR(),
)

private fun localizedBotWordsR(): List<String> = listOf("rain", "river", "road", "room", "ruler")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DuelsHubScreen(
    onStartWeeklySprint: () -> Unit,
    headerActions: @Composable () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var segment by rememberSaveable { mutableStateOf(DuelsSegment.CHAIN) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Word Chain Bot State
    var typedWord by remember { mutableStateOf("") }
    val moveHistory = remember { mutableStateListOf(DuelMove("Practice Bot", "dushanbe", isBot = true)) }
    var userScore by remember { mutableIntStateOf(0) }
    var botScore by remember { mutableIntStateOf(0) }
    var isBotThinking by remember { mutableStateOf(false) }

    val lastLetter = remember(moveHistory.size) {
        moveHistory.lastOrNull()?.word?.trim()?.lowercase()?.lastOrNull() ?: 'e'
    }

    fun submitUserMove() {
        val input = typedWord.trim().lowercase()
        if (input.isBlank() || isBotThinking) return

        if (input.firstOrNull() != lastLetter) {
            Toast.makeText(context, "Word must start with letter '${lastLetter.uppercase()}'!", Toast.LENGTH_SHORT).show()
            return
        }

        if (moveHistory.any { it.word.lowercase() == input }) {
            Toast.makeText(context, "Word '$input' was already used in this duel!", Toast.LENGTH_SHORT).show()
            return
        }

        moveHistory.add(DuelMove("You", input, isBot = false))
        userScore += input.length * 10
        typedWord = ""
        isBotThinking = true

        // Bot Response
        scope.launch {
            delay(1200L)
            val nextReqChar = input.lastOrNull() ?: 'e'
            val candidates = SAMPLE_BOT_VOCAB[nextReqChar] ?: listOf("apple", "orange", "end", "entry")
            val botWord = candidates.firstOrNull { w -> moveHistory.none { it.word.lowercase() == w } } ?: "word"
            moveHistory.add(DuelMove("Practice Bot", botWord, isBot = true))
            botScore += botWord.length * 10
            isBotThinking = false
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(stringResource(R.string.tab_duels), fontWeight = FontWeight.Bold) },
                actions = { headerActions() },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = segment == DuelsSegment.CHAIN,
                    onClick = { segment = DuelsSegment.CHAIN },
                    label = { Text(stringResource(R.string.duels_segment_chain)) },
                )
                FilterChip(
                    selected = segment == DuelsSegment.LEAGUES,
                    onClick = { segment = DuelsSegment.LEAGUES },
                    label = { Text(stringResource(R.string.duels_segment_leagues)) },
                )
                FilterChip(
                    selected = segment == DuelsSegment.SPRINT,
                    onClick = { segment = DuelsSegment.SPRINT },
                    label = { Text(stringResource(R.string.duels_segment_sprint)) },
                )
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (segment) {
                    DuelsSegment.CHAIN -> {
                        item(key = "bot_header") {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Icon(
                                                Icons.Filled.SmartToy,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(24.dp),
                                            )
                                            Text(
                                                "1v1 Practice Bot Duel",
                                                style = MaterialTheme.typography.titleMedium,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }

                                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                            Text("You: $userScore XP", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                            Text("Bot: $botScore XP", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                                        }
                                    }

                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            text = "Target Letter: '${lastLetter.uppercase()}'",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 14.dp),
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        OutlinedTextField(
                                            value = typedWord,
                                            onValueChange = { typedWord = it },
                                            enabled = !isBotThinking,
                                            singleLine = true,
                                            placeholder = { Text("Word starting with '${lastLetter.uppercase()}'") },
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                            keyboardActions = KeyboardActions(onSend = { submitUserMove() }),
                                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = MaterialTheme.colorScheme.primary),
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        IconButton(
                                            onClick = { submitUserMove() },
                                            enabled = typedWord.isNotBlank() && !isBotThinking,
                                        ) {
                                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Move", tint = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "history_header") {
                            Text("Duel Move History", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }

                        items(moveHistory.reversed()) { move ->
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (move.isBot) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${move.player}: ${move.word}",
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Surface(
                                        shape = CircleShape,
                                        color = if (move.isBot) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                    ) {
                                        Text(
                                            text = "+${move.word.length * 10} XP",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color.White,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    DuelsSegment.LEAGUES -> {
                        item {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.EmojiEvents,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            "Per-Language Leagues (Bronze–Diamond)",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        "Separate skill ratings per language. Zero pay-to-win and optional public visibility.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    DuelsSegment.SPRINT -> {
                        item {
                            AppCard {
                                Column(
                                    modifier = Modifier.padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Icon(
                                            Icons.Filled.Bolt,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp),
                                        )
                                        Text(
                                            "Weekly Vocabulary Sprint",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                    Text(
                                        "Test your fast lexical recall in a focused 10-card round.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Button(onClick = onStartWeeklySprint) {
                                        Text(stringResource(R.string.study_action))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
