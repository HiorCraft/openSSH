package dev.hiorcraft.openssh.app.ui.session

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hiorcraft.openssh.app.state.AppState
import dev.hiorcraft.openssh.app.ui.ConfirmDialog
import dev.hiorcraft.openssh.app.ui.components.SearchField
import dev.hiorcraft.openssh.app.ui.components.ToolButton
import dev.hiorcraft.openssh.app.ui.theme.MonoFont
import dev.hiorcraft.openssh.app.ui.theme.extraColors

/** Seitenleiste neben einem SSH-Terminal. Klick fügt den Befehl ein, der Abspielknopf führt ihn aus. */
@Composable
fun SessionPanel(app: AppState, enabled: Boolean, onSend: (String, Boolean) -> Unit) {
    val history by app.history.items.collectAsState()
    val snippets by app.snippets.items.collectAsState()
    var showSnippets by rememberSaveable { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }

    VerticalDivider(color = extraColors.divider)
    Column(Modifier.width(300.dp).fillMaxHeight().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val accent = MaterialTheme.colorScheme.primary
            ToolButton(Icons.Filled.History, "Verlauf", tint = accent.takeIf { !showSnippets }) { showSnippets = false }
            ToolButton(Icons.Filled.Code, "Snippets", tint = accent.takeIf { showSnippets }) { showSnippets = true }
            Text(if (showSnippets) "Snippets" else "Verlauf", Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleSmall)
            if (!showSnippets && history.isNotEmpty()) ToolButton(Icons.Filled.DeleteSweep, "Verlauf leeren") { confirmClear = true }
        }
        SearchField(query, { query = it }, "Suchen…", Modifier.fillMaxWidth())

        if (showSnippets) {
            val shown = snippets
                .filter { it.name.contains(query, true) || it.command.contains(query, true) }
                .sortedBy { it.name.lowercase() }
            if (shown.isEmpty()) Hint(if (snippets.isEmpty()) "Noch keine Snippets. Auf der Startseite kannst du welche anlegen." else "Keine Treffer")
            LazyColumn {
                items(shown, key = { it.id }) { s -> CommandRow(s.name, s.command, enabled, onSend) }
            }
        } else {
            val shown = history.filter { it.contains(query, true) }
            if (shown.isEmpty()) Hint(if (history.isEmpty()) "Hier erscheinen die Befehle, die du in SSH-Terminals ausführst." else "Keine Treffer")
            LazyColumn {
                items(shown, key = { it }) { command -> CommandRow(null, command, enabled, onSend) { app.history.remove(command) } }
            }
        }
    }

    if (confirmClear) {
        ConfirmDialog("Verlauf leeren?", "Alle ${history.size} gespeicherten Befehle werden entfernt.", onConfirm = { app.history.clear() }, onDismiss = { confirmClear = false })
    }
}

@Composable
private fun Hint(text: String) = Text(text, Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, color = extraColors.subtle)

@Composable
private fun CommandRow(title: String?, command: String, enabled: Boolean, onSend: (String, Boolean) -> Unit, onRemove: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(if (hovered) extraColors.cardHover else Color.Transparent)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = enabled) { onSend(command, false) }
            .heightIn(min = 38.dp)
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                command,
                fontFamily = MonoFont,
                style = MaterialTheme.typography.bodySmall,
                color = if (title != null) extraColors.subtle else MaterialTheme.colorScheme.onSurface,
                maxLines = if (hovered) 4 else 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hovered) {
            ToolButton(Icons.Filled.PlayArrow, "Ausführen", enabled = enabled, tint = MaterialTheme.colorScheme.primary.takeIf { enabled }) { onSend(command, true) }
            if (onRemove != null) ToolButton(Icons.Filled.Close, "Aus dem Verlauf entfernen", onClick = onRemove)
        } else {
            Spacer(Modifier.width(8.dp))
        }
    }
}
