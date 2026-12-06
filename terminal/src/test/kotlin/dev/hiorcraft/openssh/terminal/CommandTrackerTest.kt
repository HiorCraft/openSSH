package dev.hiorcraft.openssh.terminal

import com.jediterm.terminal.HyperlinkStyle
import com.jediterm.terminal.TtyConnector
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.io.PipedReader
import java.io.PipedWriter
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IpHighlighterTest {
    private fun find(line: String) = IpHighlighter.find(line).map { line.substring(it) }

    @Test
    fun `findet IPv4 und IPv6`() {
        assertEquals(listOf("10.0.1.4"), find("Last login: Thu Oct 15 17:52:12 2026 from 10.0.1.4"))
        assertEquals(listOf("192.0.2.58"), find("ssh root@192.0.2.58:22"))
        assertEquals(listOf("74.220.58.0"), find("ufw allow from 74.220.58.0/24 to any"))
        assertEquals(listOf("2a01:4f8:c015:5caa::1"), find("IPv6 address for eth0: 2a01:4f8:c015:5caa::1"))
        assertEquals(listOf("::1"), find("listen [::1]:80"))
        assertEquals(listOf("fe80::1"), find("from fe80::1: icmp"))
        assertEquals(listOf("2001:db8:0:1:2:3:4:5"), find("2001:db8:0:1:2:3:4:5"))
    }

    @Test
    fun `ignoriert Uhrzeiten, MAC-Adressen und Versionsnummern`() {
        for (line in listOf("17:52:12", "aa:bb:cc:dd:ee:ff", "v1.2.3.4", "1.2.3", "300.1.1.1", "1.2.3.4.5", "std::string", "a :: b", "root:x:0:0::/root")) {
            assertEquals(emptyList(), find(line), line)
        }
    }
}

class CommandExtractTest {
    private fun at(prompt: String, command: String) = CommandTracker.extract(prompt + command, prompt.length)

    @Test
    fun `trennt Befehl und Prompt`() {
        assertEquals("ls -la", at("root@ubuntu:~# ", "ls -la"))
        assertEquals("git status", at("➜  repo git:(main) ✗ ", "git status"))
        assertEquals("ls", at("❯ ", "ls"))
        assertEquals("echo a # b", CommandTracker.extract("root@ubuntu:~# echo a # b", null))
    }

    @Test
    fun `merkt keine Antworten, Datenbank-Eingaben und Befehle mit Leerzeichen davor`() {
        assertNull(at("Continue? [Y/n] ", "y"))
        assertNull(at("API token: ", "geheim"))
        assertNull(at("mysql> ", "SET PASSWORD = 'geheim'"))
        assertNull(at("postgres=# ", "ALTER USER x PASSWORD 'geheim'"))
        assertNull(at("> ", "EOF"))
        assertNull(at("root@ubuntu:~# ", " export TOKEN=geheim"))
        assertNull(at("root@ubuntu:~# ", ""))
    }
}

@EnabledOnOs(OS.WINDOWS)
class CommandTrackerTest {

    private class ScriptedShell : TtyConnector {
        private val reader = PipedReader(8192)
        val output = PipedWriter(reader)
        @Volatile private var open = true
        fun print(text: String) { output.write(text); output.flush() }
        override fun read(buf: CharArray, offset: Int, length: Int): Int = reader.read(buf, offset, length)
        override fun write(bytes: ByteArray) = Unit
        override fun write(string: String) = Unit
        override fun isConnected() = open
        override fun waitFor() = 0
        override fun ready() = reader.ready()
        override fun getName() = "scripted"
        override fun close() { open = false; output.close() }
    }

    private val commands = CopyOnWriteArrayList<String>()

    private fun session(block: (TerminalController, ScriptedShell) -> Unit) {
        val shell = ScriptedShell()
        TerminalController(TerminalSettings(fontFamily = "Monospaced"), shell, columns = 40, rows = 10, onCommand = commands::add).use {
            it.start()
            block(it, shell)
        }
    }

    private fun await(condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!condition()) {
            assertTrue(System.nanoTime() < deadline, "Zeit abgelaufen, Verlauf: $commands")
            Thread.sleep(5)
        }
    }

    /** Gibt [text] aus und wartet, bis der Emulator ihn verarbeitet hat. */
    private fun TerminalController.show(shell: ScriptedShell, text: String, expected: String) {
        shell.print(text)
        await { widget.terminalTextBuffer.let { b -> (0 until b.height).any { b.getLine(it).text.endsWith(expected) } } }
    }

    private fun TerminalController.type(text: String) = widget.terminalStarter!!.sendString(text, true)

    @Test
    fun `spaetes Echo und Passwoerter`() = session { terminal, shell ->
        terminal.show(shell, "root@h:~# ", "root@h:~# ")
        // Enter geht raus, bevor das Echo da ist
        terminal.type("sudo ls")
        terminal.type("\r")
        shell.print("sudo ls\r\n")
        await { commands == listOf("sudo ls") }
        terminal.show(shell, "[sudo] password for root: ", "root: ")
        terminal.type("geheim")
        terminal.type("\r")
        terminal.show(shell, "\r\nfertig", "fertig")
        assertEquals(listOf("sudo ls"), commands.toList())
    }

    @Test
    fun `Pfeiltaste, Vorschlagstext und umbrochene Zeilen`() = session { terminal, shell ->
        terminal.show(shell, "root@h:~# ", "root@h:~# ")
        terminal.type("\u001B[A")
        terminal.show(shell, "uptime", "uptime")
        terminal.type("\r")
        shell.print("\r\n")
        await { commands.lastOrNull() == "uptime" }

        // Vorschlag hinter dem Cursor („ls“ + grau „ -la /tmp“) gehört nicht zum Befehl
        terminal.show(shell, "root@h:~# ", "root@h:~# ")
        terminal.type("ls")
        terminal.show(shell, "ls -la /tmp\u001B[9D", "/tmp")
        terminal.type("\r")
        shell.print("\r\n")
        await { commands.lastOrNull() == "ls" }

        val long = "echo " + "abcdefghi ".repeat(6) + "ende"
        terminal.show(shell, "root@h:~# ", "root@h:~# ")
        terminal.type(long)
        terminal.show(shell, long, "ende")
        terminal.type("\r")
        shell.print("\r\n")
        await { commands.lastOrNull() == long }
    }

    @Test
    fun `Eingaben in Vollbildprogrammen werden ignoriert`() = session { terminal, shell ->
        terminal.show(shell, "\u001B[?1049h\u001B[Hroot@h:~# ", "root@h:~# ")
        terminal.type("text\r")
        terminal.show(shell, "text\r\nweiter", "weiter")
        assertTrue(commands.isEmpty())
    }

    @Test
    fun `IP-Adressen werden in der Ausgabe eingefaerbt`() = session { terminal, shell ->
        terminal.show(shell, "from 10.0.1.4 ok\r\nfertig", "fertig")
        val buffer = terminal.widget.terminalTextBuffer
        assertEquals("from 10.0.1.4 ok", buffer.getLine(0).text)
        val style = buffer.getStyleAt(6, 0)
        assertIs<HyperlinkStyle>(style)
        assertEquals(TerminalTheme.PowerShell.ipAddress, style.foreground!!.toColor().rgb and 0xFFFFFF)
        assertFalse(buffer.getStyleAt(1, 0) is HyperlinkStyle)
        assertFalse(buffer.getStyleAt(14, 0) is HyperlinkStyle)
    }
}
