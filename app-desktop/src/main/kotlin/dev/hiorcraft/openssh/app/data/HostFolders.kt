package dev.hiorcraft.openssh.app.data

/**
 * Ordner für Hosts. Die Zuordnung steht in [HostEntry.group] (leer = ohne Ordner); die Ordnerliste liegt
 * zusätzlich in den Einstellungen, damit auch leere Ordner erhalten bleiben.
 */
class HostFolders(private val hosts: JsonListStore<HostEntry>, private val settings: SettingsStore) {

    init {
        // Gruppen aus älteren Versionen übernehmen
        val missing = hosts.items.value.map { it.group }.filter { it.isNotBlank() }.distinct() - settings.settings.value.hostFolders.toSet()
        if (missing.isNotEmpty()) settings.update { it.copy(hostFolders = it.hostFolders + missing) }
    }

    private val names: List<String> get() = settings.settings.value.hostFolders

    /** Legt den Ordner bei Bedarf an und liefert seinen Namen; Groß-/Kleinschreibung erzeugt keine Duplikate. */
    fun ensure(name: String): String {
        val wanted = name.trim()
        if (wanted.isEmpty() || wanted in names) return wanted
        names.firstOrNull { it.equals(wanted, ignoreCase = true) }?.let { return it }
        settings.update { it.copy(hostFolders = it.hostFolders + wanted) }
        return wanted
    }

    /** `false`, wenn bereits ein anderer Ordner so heißt. */
    fun rename(old: String, new: String): Boolean {
        val wanted = new.trim()
        if (wanted.isEmpty() || names.any { it != old && it.equals(wanted, ignoreCase = true) }) return false
        hosts.updateAll { if (it.group == old) it.copy(group = wanted) else it }
        settings.update { s ->
            s.copy(
                hostFolders = s.hostFolders.map { if (it == old) wanted else it },
                collapsedFolders = s.collapsedFolders.map { if (it == old) wanted else it }.toSet(),
            )
        }
        return true
    }

    /** Entfernt nur den Ordner; enthaltene Hosts landen unter „Ohne Ordner“. */
    fun delete(name: String) {
        hosts.updateAll { if (it.group == name) it.copy(group = "") else it }
        settings.update { it.copy(hostFolders = it.hostFolders - name, collapsedFolders = it.collapsedFolders - name) }
    }

    fun move(hostId: String, folder: String) {
        val target = ensure(folder)
        hosts.updateAll { if (it.id == hostId) it.copy(group = target) else it }
    }

    fun toggleCollapsed(name: String) = settings.update {
        it.copy(collapsedFolders = if (name in it.collapsedFolders) it.collapsedFolders - name else it.collapsedFolders + name)
    }
}
