package dev.hiorcraft.openssh.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import java.nio.file.Files
import java.nio.file.Path

/** Zuletzt in SSH-Terminals ausgeführte Befehle, neueste zuerst und ohne Duplikate. */
class CommandHistory(private val file: Path, private val limit: Int = 500) {
    private val serializer = ListSerializer(String.serializer())
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<String>> = _items.asStateFlow()

    private fun load(): List<String> {
        if (!Files.exists(file)) return emptyList()
        return try {
            json.decodeFromString(serializer, Files.readString(file)).distinct()
        } catch (e: Exception) {
            backupBroken(file)
            emptyList()
        }
    }

    fun add(command: String) = change { list -> (listOf(command) + (list - command)).take(limit) }

    fun remove(command: String) = change { it - command }

    fun clear() = change { emptyList() }

    @Synchronized
    private fun change(transform: (List<String>) -> List<String>) {
        _items.value = transform(_items.value)
        writeAtomically(file, json.encodeToString(serializer, _items.value))
    }
}
