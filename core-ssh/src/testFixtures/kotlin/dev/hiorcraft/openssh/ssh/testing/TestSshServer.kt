package dev.hiorcraft.openssh.ssh.testing

import org.apache.sshd.common.file.virtualfs.VirtualFileSystemFactory
import org.apache.sshd.server.Environment
import org.apache.sshd.server.ExitCallback
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.channel.ChannelSession
import org.apache.sshd.server.command.Command
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.sftp.server.SftpSubsystemFactory
import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.PublicKey
import kotlin.concurrent.thread

/**
 * Eingebetteter SSH-Server für Integrationstests.
 *
 * - Passwort-Login: [USER] / [PASSWORD]
 * - Public-Key-Login: alle Schlüssel in [authorizedKeys]
 * - Exec: `echo <text>`, `fail` (stderr + Exit-Code 3), `whoami`
 * - Shell: schreibt "welcome", spiegelt jede Zeile als `> zeile` zurück, `exit` beendet sie
 * - SFTP mit [sftpRoot] als Wurzelverzeichnis, Local Port Forwarding erlaubt
 */
class TestSshServer(
    val sftpRoot: Path = Files.createTempDirectory("openssh-sftp"),
    hostKeyFile: Path = Files.createTempFile("openssh-hostkey", ".ser").also { Files.delete(it) },
    /** Shell mit Prompt und Echo statt der einfachen Spiegel-Shell, für manuelle Tests der App. */
    demoShell: Boolean = false,
) : Closeable {
    val authorizedKeys: MutableSet<PublicKey> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    private val server: SshServer = SshServer.setUpDefaultServer().apply {
        host = "127.0.0.1"
        port = 0
        keyPairProvider = SimpleGeneratorHostKeyProvider(hostKeyFile)
        setPasswordAuthenticator { user, password, _ -> user == USER && password == PASSWORD }
        setPublickeyAuthenticator { user, key, _ -> user == USER && authorizedKeys.any { it == key } }
        setCommandFactory { _, command -> ExecCommand(command) }
        setShellFactory { if (demoShell) DemoShell() else EchoShell() }
        subsystemFactories = listOf(SftpSubsystemFactory())
        fileSystemFactory = VirtualFileSystemFactory(sftpRoot)
        forwardingFilter = AcceptAllForwardingFilter.INSTANCE
    }

    val port: Int get() = server.port

    fun start(port: Int = 0): TestSshServer = apply {
        server.port = port
        server.start()
    }

    override fun close() {
        server.stop(true)
    }

    companion object {
        const val USER = "tester"
        const val PASSWORD = "s3cret!"
    }
}

private abstract class StreamCommand : Command {
    protected lateinit var input: InputStream
    protected lateinit var out: OutputStream
    protected lateinit var err: OutputStream
    protected lateinit var exit: ExitCallback

    override fun setInputStream(`in`: InputStream) { input = `in` }
    override fun setOutputStream(out: OutputStream) { this.out = out }
    override fun setErrorStream(err: OutputStream) { this.err = err }
    override fun setExitCallback(callback: ExitCallback) { exit = callback }
    override fun destroy(channel: ChannelSession) = Unit
}

private class ExecCommand(private val command: String) : StreamCommand() {
    override fun start(channel: ChannelSession, env: Environment) {
        thread(isDaemon = true) {
            val code = when {
                command.startsWith("echo ") -> { out.write((command.removePrefix("echo ") + "\n").toByteArray()); 0 }
                command == "whoami" -> { out.write((channel.session.username + "\n").toByteArray()); 0 }
                command == "fail" -> { err.write("boom\n".toByteArray()); 3 }
                else -> { err.write("unknown command\n".toByteArray()); 127 }
            }
            out.flush()
            err.flush()
            exit.onExit(code)
        }
    }
}

private class EchoShell : StreamCommand() {
    override fun start(channel: ChannelSession, env: Environment) {
        thread(isDaemon = true) {
            out.write("welcome\r\n".toByteArray()); out.flush()
            val reader = input.bufferedReader()
            while (true) {
                val line = reader.readLine()?.trimEnd('\r') ?: break
                if (line == "exit") break
                out.write("> $line\r\n".toByteArray()); out.flush()
            }
            exit.onExit(0)
        }
    }
}

/** Verhält sich am Prompt wie eine echte Shell; `sudo` fragt verdeckt nach einem Passwort. */
private class DemoShell : StreamCommand() {
    private fun print(text: String) { out.write(text.toByteArray()); out.flush() }

    private fun readLine(echo: Boolean): String? {
        val line = StringBuilder()
        while (true) {
            when (val c = input.read()) {
                -1 -> return null
                '\r'.code, '\n'.code -> { print("\r\n"); return line.toString() }
                3 -> { print("^C\r\n"); return "" }
                8, 127 -> if (line.isNotEmpty()) { line.setLength(line.length - 1); if (echo) print("\b \b") }
                else -> { line.append(c.toChar()); if (echo) print(c.toChar().toString()) }
            }
        }
    }

    override fun start(channel: ChannelSession, env: Environment) {
        thread(isDaemon = true) {
            print("  IPv4 address for eth0: 192.0.2.58\r\n  IPv6 address for eth0: 2001:db8:c015:5caa::1\r\nLast login: Thu Oct 15 17:52:12 2026 from 10.0.1.4\r\n")
            while (true) {
                print("tester@demo:~$ ")
                val line = readLine(echo = true) ?: break
                if (line == "exit") break
                if (line.startsWith("sudo")) { print("[sudo] password for tester: "); readLine(echo = false) ?: break }
                if (line.isNotBlank()) print("ok: $line\r\n")
            }
            exit.onExit(0)
        }
    }
}
