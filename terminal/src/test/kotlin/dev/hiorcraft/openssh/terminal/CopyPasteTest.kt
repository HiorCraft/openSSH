package dev.hiorcraft.openssh.terminal

import com.jediterm.terminal.TerminalCopyPasteHandler
import com.jediterm.terminal.TtyConnector
import com.jediterm.terminal.model.StyleState
import com.jediterm.terminal.model.TerminalTextBuffer
import com.jediterm.terminal.ui.JediTermWidget
import com.jediterm.terminal.ui.TerminalPanel
import com.jediterm.terminal.ui.settings.SettingsProvider
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

@EnabledOnOs(OS.WINDOWS)
class CopyPasteTest {

    /** Ersetzt die Zwischenablage, damit der Test die des Benutzers nicht überschreibt. */
    private class FakeClipboard(var text: String? = null) : TerminalCopyPasteHandler {
        override fun setContents(text: String, useSystemSelectionClipboardIfAvailable: Boolean) { this.text = text }
        override fun getContents(useSystemSelectionClipboardIfAvailable: Boolean): String? = text
    }

    /** Gibt einmal „hallo“ aus und merkt sich alles, was an die Shell geht. */
    private class FakeShell : TtyConnector {
        val sent = LinkedBlockingQueue<String>()
        private val closed = CountDownLatch(1)
        private var greeted = false

        override fun read(buf: CharArray, offset: Int, length: Int): Int {
            if (!greeted) {
                greeted = true
                "hallo".toCharArray().copyInto(buf, offset)
                return 5
            }
            closed.await()
            return -1
        }

        override fun write(bytes: ByteArray) { sent += String(bytes) }
        override fun write(string: String) { sent += string }
        override fun isConnected() = closed.count > 0
        override fun waitFor(): Int { closed.await(); return 0 }
        override fun ready() = !greeted
        override fun getName() = "fake"
        override fun close() = closed.countDown()
    }

    private fun withTerminal(clipboard: FakeClipboard, block: (JediTermWidget, FakeShell) -> Unit) {
        val shell = FakeShell()
        lateinit var widget: JediTermWidget
        SwingUtilities.invokeAndWait {
            widget = object : JediTermWidget(80, 24, ThemedSettingsProvider(TerminalSettings(fontFamily = "Monospaced"))) {
                override fun createTerminalPanel(settings: SettingsProvider, style: StyleState, buffer: TerminalTextBuffer): TerminalPanel =
                    object : TerminalPanel(settings, buffer, style) {
                        override fun createCopyPasteHandler(): TerminalCopyPasteHandler = clipboard
                    }
            }
            widget.setTtyConnector(shell)
            widget.start()
        }
        try {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while ("hallo" !in widget.terminalTextBuffer.getLine(0).text && System.nanoTime() < deadline) Thread.sleep(10)
            block(widget, shell)
        } finally {
            shell.close()
            widget.close()
        }
    }

    /** Tastendruck samt zugehörigem KEY_TYPED, so wie AWT ihn liefert. */
    private fun JediTermWidget.pressCtrl(key: Int) = SwingUtilities.invokeAndWait {
        val control = (key - KeyEvent.VK_A + 1).toChar()
        val panel = terminalPanel
        panel.processKeyEvent(KeyEvent(panel, KeyEvent.KEY_PRESSED, 0, InputEvent.CTRL_DOWN_MASK, key, control))
        panel.processKeyEvent(KeyEvent(panel, KeyEvent.KEY_TYPED, 0, InputEvent.CTRL_DOWN_MASK, KeyEvent.VK_UNDEFINED, control))
    }

    @Test
    fun `Strg+C kopiert die Auswahl und bricht ohne Auswahl ab`() {
        val clipboard = FakeClipboard()
        withTerminal(clipboard) { widget, shell ->
            SwingUtilities.invokeAndWait { widget.terminalPanel.selectAll() }
            assertNotNull(widget.terminalPanel.selection)
            widget.pressCtrl(KeyEvent.VK_C)
            assertEquals("hallo", clipboard.text?.trim())
            assertNull(widget.terminalPanel.selection)
            assertNull(shell.sent.poll(300, TimeUnit.MILLISECONDS))

            widget.pressCtrl(KeyEvent.VK_C)
            assertEquals("", shell.sent.poll(5, TimeUnit.SECONDS))
        }
    }

    @Test
    fun `Strg+V fuegt genau einmal ein`() {
        withTerminal(FakeClipboard("ls -la")) { widget, shell ->
            widget.pressCtrl(KeyEvent.VK_V)
            assertEquals("ls -la", shell.sent.poll(5, TimeUnit.SECONDS))
            assertNull(shell.sent.poll(300, TimeUnit.MILLISECONDS))
        }
    }
}
