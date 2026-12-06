package dev.hiorcraft.openssh.app.ui.home

import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.hiorcraft.openssh.app.data.AuthType
import dev.hiorcraft.openssh.app.data.HostEntry
import dev.hiorcraft.openssh.app.state.AppState
import dev.hiorcraft.openssh.app.ui.ConfirmDialog
import dev.hiorcraft.openssh.app.ui.TextInputDialog
import dev.hiorcraft.openssh.app.ui.components.Avatar
import dev.hiorcraft.openssh.app.ui.components.Card
import dev.hiorcraft.openssh.app.ui.components.Dropdown
import dev.hiorcraft.openssh.app.ui.components.EmptyState
import dev.hiorcraft.openssh.app.ui.components.FormField
import dev.hiorcraft.openssh.app.ui.components.PasswordField
import dev.hiorcraft.openssh.app.ui.components.SearchField
import dev.hiorcraft.openssh.app.ui.components.SectionHeader
import dev.hiorcraft.openssh.app.ui.components.ToolButton
import dev.hiorcraft.openssh.app.ui.theme.extraColors
import kotlinx.coroutines.launch

/** Anzeigename eines Ordners; "" sind Hosts ohne Ordner. */
private fun folderLabel(folder: String) = folder.ifEmpty { "Ohne Ordner" }

@Composable
fun HostsScreen(app: AppState) {
    val hosts by app.hosts.items.collectAsState()
    val settings by app.settings.collectAsState()
    var query by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<HostEntry?>(null) }
    /** Ordner, in dem gerade ein neuer Host angelegt wird. */
    var creatingIn by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<HostEntry?>(null) }
    var moving by remember { mutableStateOf<HostEntry?>(null) }
    var newFolder by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<String?>(null) }
    var deletingFolder by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val folders = settings.hostFolders.sortedBy { it.lowercase() }
    val byFolder = hosts.groupBy { it.group.ifBlank { "" } }
    val sections = if ("" in byFolder) folders + "" else folders
    val searching = query.isNotBlank()
    val visible = sections.map { folder ->
        folder to byFolder[folder].orEmpty().filter { h ->
            !searching || listOf(h.label, h.host, h.username, h.group, h.notes).any { it.contains(query, ignoreCase = true) }
        }.sortedBy { it.label.lowercase() }
    }.filter { (_, items) -> !searching || items.isNotEmpty() }

    Column(Modifier.fillMaxSize().padding(28.dp)) {
        SectionHeader("Hosts", "${hosts.size} gespeichert") {
            SearchField(query, { query = it }, "Suchen…", Modifier.width(280.dp))
            OutlinedButton(onClick = { newFolder = true }) {
                Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Neuer Ordner")
            }
            Button(onClick = { creatingIn = "" }) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Neuer Host")
            }
        }
        if (sections.isEmpty()) {
            EmptyState(Icons.Filled.Dns, "Noch keine Hosts", "Lege deinen ersten Server an, um dich per SSH oder SFTP zu verbinden.") {
                Button(onClick = { creatingIn = "" }) { Text("Host anlegen") }
            }
        } else if (visible.isEmpty()) {
            EmptyState(Icons.Filled.Dns, "Keine Treffer", "Kein Host passt zu „$query“.")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(300.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                visible.forEach { (folder, items) ->
                    // Bei einer Suche immer aufklappen, sonst blieben Treffer verborgen
                    val expanded = searching || folder !in settings.collapsedFolders
                    item(span = { GridItemSpan(maxLineSpan) }, key = "folder-$folder") {
                        FolderHeader(
                            folder = folder,
                            count = items.size,
                            expanded = expanded,
                            onToggle = { if (!searching) app.folders.toggleCollapsed(folder) },
                            onAddHost = { creatingIn = folder },
                            onRename = { renamingFolder = folder },
                            onDelete = { deletingFolder = folder },
                        )
                    }
                    if (expanded && items.isEmpty()) {
                        item(span = { GridItemSpan(maxLineSpan) }, key = "empty-$folder") {
                            Text(
                                "Noch keine Hosts in diesem Ordner",
                                Modifier.padding(start = 24.dp),
                                style = MaterialTheme.typography.bodySmall,
                                color = extraColors.subtle,
                            )
                        }
                    }
                    if (expanded) {
                        items(items, key = { it.id }) { host ->
                            HostCard(
                                host = host,
                                onConnect = { app.openTerminal(host) },
                                onSftp = { app.openSftp(host) },
                                onSplit = { app.openSplit(host) },
                                onEdit = { editing = host },
                                onMove = { moving = host },
                                onDuplicate = { scope.launch { app.saveHost(host.copy(id = dev.hiorcraft.openssh.app.data.newId(), label = host.label + " (Kopie)", lastConnected = null), null) } },
                                onForgetHostKey = { app.forgetHostKey(host) },
                                onDelete = { deleting = host },
                            )
                        }
                    }
                }
            }
        }
    }

    if (creatingIn != null || editing != null) {
        HostEditorDialog(
            app = app,
            initial = editing,
            initialFolder = editing?.group ?: creatingIn.orEmpty(),
            folders = folders,
            onDismiss = { creatingIn = null; editing = null },
        )
    }
    deleting?.let { host ->
        ConfirmDialog(
            title = "Host löschen?",
            message = "„${host.label}“ und das gespeicherte Passwort werden entfernt.",
            onConfirm = { scope.launch { app.deleteHost(host) } },
            onDismiss = { deleting = null },
        )
    }
    moving?.let { host ->
        MoveHostDialog(host, folders, onMove = { app.folders.move(host.id, it) }, onDismiss = { moving = null })
    }
    if (newFolder) {
        TextInputDialog(
            "Neuer Ordner",
            "Name, z.B. Dev Network",
            confirmLabel = "Anlegen",
            onConfirm = { name ->
                if (folders.any { it.equals(name, ignoreCase = true) }) app.notify("Der Ordner „$name“ existiert bereits") else app.folders.ensure(name)
            },
            onDismiss = { newFolder = false },
        )
    }
    renamingFolder?.let { folder ->
        TextInputDialog(
            "Ordner umbenennen",
            "Name",
            initial = folder,
            confirmLabel = "Umbenennen",
            onConfirm = { name ->
                if (!app.folders.rename(folder, name)) app.notify("Der Ordner „$name“ existiert bereits")
            },
            onDismiss = { renamingFolder = null },
        )
    }
    deletingFolder?.let { folder ->
        ConfirmDialog(
            title = "Ordner löschen?",
            message = "„$folder“ wird entfernt. Die Hosts darin bleiben erhalten und liegen danach unter „${folderLabel("")}“.",
            onConfirm = { app.folders.delete(folder) },
            onDismiss = { deletingFolder = null },
        )
    }
}

@Composable
private fun FolderHeader(
    folder: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
    onAddHost: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val isFolder = folder.isNotEmpty()
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    ContextMenuArea(items = {
        buildList {
            add(ContextMenuItem("Neuer Host", onAddHost))
            if (isFolder) {
                add(ContextMenuItem("Umbenennen", onRename))
                add(ContextMenuItem("Ordner löschen", onDelete))
            }
        }
    }) {
        // Ohne indication, sonst erscheint beim Überfahren ein Balken über die ganze Breite
        Row(Modifier.fillMaxWidth().height(38.dp).hoverable(interaction).clickable(interactionSource = null, indication = null, onClick = onToggle), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (expanded) Icons.Filled.ExpandMore else Icons.Filled.ChevronRight, null, Modifier.size(18.dp), tint = extraColors.subtle)
            Spacer(Modifier.width(4.dp))
            if (isFolder) {
                Icon(if (expanded) Icons.Filled.FolderOpen else Icons.Filled.Folder, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                folderLabel(folder),
                Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleSmall,
                color = if (isFolder) MaterialTheme.colorScheme.onSurface else extraColors.subtle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(8.dp))
            Text("$count", style = MaterialTheme.typography.labelSmall, color = extraColors.subtle)
            if (isFolder && hovered) {
                Spacer(Modifier.width(8.dp))
                ToolButton(Icons.Filled.Add, "Neuer Host in diesem Ordner", tint = extraColors.subtle, onClick = onAddHost)
                ToolButton(Icons.Filled.Edit, "Ordner umbenennen", tint = extraColors.subtle, onClick = onRename)
                ToolButton(Icons.Filled.Delete, "Ordner löschen", tint = extraColors.subtle, onClick = onDelete)
            }
        }
    }
}

@Composable
private fun MoveHostDialog(host: HostEntry, folders: List<String>, onMove: (String) -> Unit, onDismiss: () -> Unit) {
    var target by remember { mutableStateOf(host.group) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("„${host.label}“ verschieben") },
        text = {
            Column(Modifier.width(420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FolderField(target, { target = it }, folders, Modifier.fillMaxWidth())
            }
        },
        confirmButton = { Button(onClick = { onMove(target); onDismiss() }) { Text("Verschieben") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}

@Composable
private fun HostCard(
    host: HostEntry,
    onConnect: () -> Unit,
    onSftp: () -> Unit,
    onSplit: () -> Unit,
    onEdit: () -> Unit,
    onMove: () -> Unit,
    onDuplicate: () -> Unit,
    onForgetHostKey: () -> Unit,
    onDelete: () -> Unit,
) {
    ContextMenuArea(items = {
        listOf(
            ContextMenuItem("Terminal öffnen", onConnect),
            ContextMenuItem("SFTP öffnen", onSftp),
            ContextMenuItem("Terminal + SFTP", onSplit),
            ContextMenuItem("Bearbeiten", onEdit),
            ContextMenuItem("In Ordner verschieben…", onMove),
            ContextMenuItem("Duplizieren", onDuplicate),
            ContextMenuItem("Host-Schlüssel vergessen", onForgetHostKey),
            ContextMenuItem("Löschen", onDelete),
        )
    }) {
        val interaction = remember { MutableInteractionSource() }
        val hovered by interaction.collectIsHoveredAsState()
        Card(Modifier.hoverable(interaction), onClick = onConnect) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(host.label)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(host.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(host.address, style = MaterialTheme.typography.bodySmall, color = extraColors.subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // Erst beim Überfahren, damit die Übersicht ruhig bleibt und die Adresse Platz hat
                if (hovered) {
                    ToolButton(Icons.Filled.Folder, "SFTP", onClick = onSftp)
                    ToolButton(Icons.Filled.VerticalSplit, "Terminal + SFTP", onClick = onSplit)
                    ToolButton(Icons.Filled.Edit, "Bearbeiten", onClick = onEdit)
                }
            }
        }
    }
}

/** Ordner aus der Liste wählen oder einen neuen Namen eintippen; leer = ohne Ordner. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolderField(value: String, onValueChange: (String) -> Unit, folders: List<String>, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val name = value.trim()
    val exists = folders.any { it.equals(name, ignoreCase = true) }
    // Steht schon ein vorhandener Ordner im Feld, alle zum Wechseln anbieten; beim Tippen filtern
    val matches = if (name.isEmpty() || exists) folders else folders.filter { it.contains(name, ignoreCase = true) }
    fun choose(folder: String) { onValueChange(folder); expanded = false }

    ExposedDropdownMenuBox(expanded, { expanded = it }, modifier) {
        OutlinedTextField(
            value = value,
            onValueChange = { onValueChange(it); expanded = true },
            modifier = Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            label = { Text("Ordner") },
            placeholder = { Text("Auswählen oder neu eingeben") },
            singleLine = true,
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            textStyle = MaterialTheme.typography.bodyMedium,
        )
        if (folders.isNotEmpty() || name.isNotEmpty()) {
            ExposedDropdownMenu(expanded, { expanded = false }) {
                if (name.isNotEmpty() && !exists) {
                    DropdownMenuItem(
                        text = { Text("„$name“ neu anlegen", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null, Modifier.size(18.dp)) },
                        onClick = { choose(name) },
                    )
                }
                matches.forEach { folder ->
                    DropdownMenuItem(
                        text = { Text(folder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Folder, null, Modifier.size(18.dp)) },
                        onClick = { choose(folder) },
                    )
                }
                if (name.isNotEmpty()) DropdownMenuItem(text = { Text(folderLabel(""), color = extraColors.subtle) }, onClick = { choose("") })
            }
        }
    }
}

@Composable
private fun HostEditorDialog(app: AppState, initial: HostEntry?, initialFolder: String, folders: List<String>, onDismiss: () -> Unit) {
    val keys by app.keys.items.collectAsState()
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf(initial?.label ?: "") }
    var group by remember { mutableStateOf(initialFolder) }
    var host by remember { mutableStateOf(initial?.host ?: "") }
    var port by remember { mutableStateOf((initial?.port ?: 22).toString()) }
    var user by remember { mutableStateOf(initial?.username ?: "root") }
    var authType by remember { mutableStateOf(initial?.authType ?: AuthType.PASSWORD) }
    var keyId by remember { mutableStateOf(initial?.keyId ?: keys.firstOrNull()?.id) }
    var password by remember { mutableStateOf("") }
    var hasStoredPassword by remember { mutableStateOf(false) }
    var startup by remember { mutableStateOf(initial?.startupCommand ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }

    LaunchedEffect(initial) { if (initial != null) hasStoredPassword = app.hasHostPassword(initial) }

    val portNumber = port.toIntOrNull()
    val valid = host.isNotBlank() && user.isNotBlank() && portNumber != null && portNumber in 1..65535 &&
        (!authType.usesKey || authType == AuthType.KEY_THEN_PASSWORD || keyId != null)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Neuer Host" else "Host bearbeiten") },
        text = {
            Column(Modifier.width(560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormField("Name", label, { label = it }, Modifier.weight(1f), placeholder = host.ifBlank { "Mein Server" })
                    FolderField(group, { group = it }, folders, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FormField("Host / IP", host, { host = it.trim() }, Modifier.weight(3f), placeholder = "server.example.org")
                    FormField("Port", port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), isError = portNumber == null || portNumber !in 1..65535)
                }
                FormField("Benutzer", user, { user = it.trim() })
                Dropdown("Anmeldung", AuthType.entries, authType, { authType = it }, display = { it.label })
                if (authType.usesKey) {
                    if (keys.isEmpty()) {
                        Text("Noch keine Schlüssel importiert – unter „Schlüssel“ hinzufügen.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Dropdown("Schlüssel", keys.map { it.id }, keyId ?: keys.first().id, { keyId = it }, display = { id ->
                            keys.firstOrNull { it.id == id }?.let { "${it.name} · ${it.algorithm}" } ?: "–"
                        })
                    }
                }
                if (authType.usesPassword) {
                    PasswordField(
                        "Passwort",
                        password,
                        { password = it },
                        supporting = when {
                            hasStoredPassword && password.isEmpty() -> "Gespeichert – leer lassen, um es zu behalten"
                            else -> "Leer lassen, um beim Verbinden gefragt zu werden. Gespeichert wird im Windows-Tresor."
                        },
                    )
                }
                FormField("Befehl nach dem Login (optional)", startup, { startup = it }, placeholder = "z.B. cd /var/www && ls")
                FormField("Notizen", notes, { notes = it }, singleLine = false, minLines = 2)
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = {
                val entry = (initial ?: HostEntry(label = "", host = "", username = "")).copy(
                    label = label.ifBlank { host },
                    group = group.trim(),
                    host = host,
                    port = portNumber ?: 22,
                    username = user,
                    authType = authType,
                    keyId = if (authType.usesKey) keyId else null,
                    startupCommand = startup.trim(),
                    notes = notes,
                )
                scope.launch {
                    app.saveHost(entry, password.takeIf { it.isNotEmpty() })
                    onDismiss()
                }
            }) { Text("Speichern") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Abbrechen") } },
    )
}
