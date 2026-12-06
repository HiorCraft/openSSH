package dev.hiorcraft.openssh.terminal

import com.jediterm.terminal.model.JediTerminal
import com.jediterm.terminal.model.TerminalLine
import com.jediterm.terminal.model.TerminalTextBuffer
import com.jediterm.terminal.util.CharUtils

/**
 * Erkennt ausgeführte Shell-Befehle für den Verlauf.
 *
 * Gelesen wird nicht die Tastatur, sondern die Bildschirmzeile in dem Moment, in dem die Shell
 * nach Enter in die nächste Zeile springt. So stimmen auch per Pfeiltaste oder Tab ergänzte
 * Befehle, und verdeckte Eingaben (Passwörter) tauchen nie auf. Antworten auf Rückfragen und
 * Eingaben in Datenbank-Konsolen fallen heraus, weil davor kein Shell-Prompt steht.
 */
internal class CommandTracker(private val onCommand: (String) -> Unit) {

    private class Start(val line: TerminalLine, val column: Int)

    private lateinit var terminal: JediTerminal
    private lateinit var buffer: TerminalTextBuffer

    private var start: Start? = null
    private var edited = false
    private var enterPending = false
    private var endColumn = 0

    fun attach(terminal: JediTerminal, buffer: TerminalTextBuffer) {
        this.terminal = terminal
        this.buffer = buffer
    }

    /** Vor dem Absenden einer Benutzereingabe aufrufen. */
    fun onInput(data: String) = locked {
        if (buffer.isUsingAlternateBuffer) return@locked
        // Zeilenumbrüche in eingefügtem Text führen bei „bracketed paste“ noch nichts aus
        val keys = data.replace(bracketedPaste, "")
        if (start == null && !enterPending) start = Start(buffer.getLine(row()), terminal.cursorX - 1)
        if (keys.any { it.code < 0x20 && it !in "\r\n\t\b" }) edited = true
        when {
            '\r' in keys || '\n' in keys -> { enterPending = true; endColumn = 0 }
            '\u0003' in keys || '\u0004' in keys -> reset()
        }
    }

    /** Vor einem Wagenrücklauf: Hier endet der Befehl, falls gleich ein Zeilenvorschub folgt. */
    fun beforeCarriageReturn() = locked {
        if (enterPending && terminal.cursorX > 1) endColumn = terminal.cursorX - 1
    }

    /** Vor einem Zeilenvorschub, wenn der Cursor noch in der Befehlszeile steht. */
    fun beforeNewLine() = locked {
        if (!enterPending) return@locked
        val command = if (buffer.isUsingAlternateBuffer) null else readCommand()
        reset()
        if (command != null) runCatching { onCommand(command) }
    }

    private fun readCommand(): String? {
        var first = row()
        val last = first
        while (first > -buffer.historyLinesCount && buffer.getLine(first - 1).isWrapped) first--
        val lines = (first..last).map(buffer::getLine)

        // Hinter dem Cursor stehen nur Vorschläge oder ein rechter Prompt – außer der Cursor wurde bewegt
        val texts = lines.mapIndexed { i, line ->
            val text = line.text
            if (i < lines.lastIndex) text.padEnd(buffer.width) else if (edited || endColumn == 0) text else text.take(endColumn)
        }
        val full = texts.joinToString("")
        val startIndex = start?.let { s -> lines.indexOfFirst { it === s.line }.takeIf { it >= 0 }?.let { it * buffer.width + s.column } }
        // Nach Cursorbewegungen kann ein rechter Prompt mitgelesen sein: lieber auslassen als einen falschen Befehl merken
        return extract(full, startIndex)?.takeUnless { edited && rightPrompt in it }
    }

    private fun reset() {
        start = null
        edited = false
        enterPending = false
        endColumn = 0
    }

    private fun row() = (terminal.cursorY - 1).coerceIn(0, buffer.height - 1)

    private inline fun locked(block: () -> Unit) {
        buffer.lock()
        try {
            block()
        } finally {
            buffer.unlock()
        }
    }

    companion object {
        private val bracketedPaste = Regex("\u001B\\[200~.*?\u001B\\[201~", RegexOption.DOT_MATCHES_ALL)
        private val rightPrompt = Regex(" {8,}")
        private val commonPrompt = Regex("^(\\S*[@:~/\\\\].*?[#$%>❯]) ")

        /**
         * Trennt den Prompt vom Befehl. [startIndex] ist die Cursorposition bei der ersten Eingabe;
         * fehlt sie (z.B. nach Strg+L), wird ein üblicher `user@host:~$ `-Prompt gesucht.
         */
        internal fun extract(line: String, startIndex: Int?): String? {
            val text = line.replace('\u0000', ' ')
            val index = startIndex?.takeIf { it <= text.length && isPrompt(text.take(it)) }
                ?: commonPrompt.find(text)?.takeIf { isPrompt(it.value) }?.range?.last?.plus(1)
                ?: return null
            val raw = text.substring(index)
            // Wie bei bash (ignorespace): Ein Leerzeichen davor hält den Befehl aus dem Verlauf
            if (raw.startsWith(" ")) return null
            return raw.filter { it != CharUtils.DWC }.trim().ifEmpty { null }
        }

        /** `true` für Shell-Prompts, `false` für Rückfragen, Folgezeilen (`> `) und `mysql>`, `db=#`, `>>>`. */
        internal fun isPrompt(prefix: String): Boolean {
            val p = prefix.trim()
            return when {
                p.isEmpty() -> false
                p.startsWith("➜") -> true
                p.last() == '>' -> p.any { it in "@~/\\" }
                p.last() == '#' -> p.length < 2 || p[p.length - 2] !in "=-("
                else -> p.last() in "$%❯✗λ»›"
            }
        }
    }
}
