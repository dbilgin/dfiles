package com.dbilgin.dfiles.data.sftp

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.JSchException
import com.jcraft.jsch.SftpException
import java.io.Closeable
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

data class Server(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val port: Int,
    val username: String,
    val directory: String,
    val useKey: Boolean,
    val remember: Boolean,
    val fingerprint: String = ""
) {
    val root get() = "sftp://$id"
    val address get() = "$username@$host:$port"
    init {
        require(host.isNotBlank() && host.none { it.isWhitespace() || it in "/@?#" } && !host.contains("://")) {
            "Enter a hostname or IP address without a URL or username"
        }
        require(port in 1..65535) { "Enter a port between 1 and 65535" }
        require(username.isNotBlank()) { "Enter your username" }
        require(directory.startsWith('/') && directory.split('/').none { it == ".." || it == "." || '\u0000' in it }) {
            "Enter an absolute folder path, such as / or /documents"
        }
    }

    fun remotePath(path: String): String {
        require(path == root || path.startsWith("$root/"))
        val suffix = path.removePrefix(root)
        if (suffix.isNotEmpty()) suffix.drop(1).split('/').forEach(::checkName)
        return (directory.trimEnd('/') + suffix).ifEmpty { "/" }
    }
}

fun String.serverRoot(): String? = if (startsWith("sftp://")) "sftp://" + drop(7).substringBefore('/') else null

internal fun checkName(name: String) {
    require(name.isNotEmpty() && name != "." && name != ".." && '/' !in name && '\u0000' !in name) {
        "Invalid file name"
    }
}

// Deliberately avoid data-class toString for secrets.
class Credentials(val password: String, val privateKey: ByteArray? = null)

class UnknownHostKey(val fingerprint: String) : IOException("Verify the server's SSH key")
class ChangedHostKey(val received: String) : IOException("SSH host key changed. Connection blocked. Verify the server before adding it again. Received $received")

fun Exception.sftpMessage(): String = when (this) {
    is SecurityException -> "Access denied. Reconnect the folder in Settings or check its permissions."
    is SftpException -> when (id) {
        ChannelSftp.SSH_FX_PERMISSION_DENIED -> "Permission denied by the SFTP server"
        ChannelSftp.SSH_FX_NO_SUCH_FILE -> "File or folder not found on the server"
        else -> "SFTP operation failed. Check permissions and the connection."
    }
    is JSchException -> when {
        message.orEmpty().contains("Auth", true) -> "Sign-in failed. Check your username and credentials."
        message.orEmpty().contains("key", true) -> "Could not use that SSH key or passphrase"
        else -> "Cannot connect. Check the server address, port and network."
    }
    else -> message ?: "Storage operation failed"
}

// JSch interprets glob and escape characters even in single-file operations.
internal fun literal(path: String) = buildString {
    for (c in path) {
        if (c == '*' || c == '?' || c == '\\') append('\\')
        append(c)
    }
}

internal class Connection(
    val server: Server,
    credentials: Credentials,
    askCode: () -> String? = { null }
) : Closeable {
    private val client = JSch()
    private val session = client.getSession(server.username, server.host, server.port)
    val connected get() = session.isConnected

    fun openChannel(): ChannelSftp {
        val channel = session.openChannel("sftp") as ChannelSftp
        try {
            channel.connect(12_000)
            return channel
        } catch (e: Exception) {
            channel.disconnect()
            throw e
        }
    }

    init {
        var rejected: IOException? = null
        // This check runs during key exchange, before user authentication.
        session.hostKeyRepository = object : HostKeyRepository by client.hostKeyRepository {
            override fun check(host: String, key: ByteArray): Int {
                val hash = MessageDigest.getInstance("SHA-256").digest(key)
                val fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash)
                if (server.fingerprint == fingerprint) return HostKeyRepository.OK
                rejected = if (server.fingerprint.isEmpty()) UnknownHostKey(fingerprint) else ChangedHostKey(fingerprint)
                return HostKeyRepository.CHANGED
            }
        }
        val login = InteractiveLogin(if (server.useKey) null else credentials.password, askCode)
        try {
            session.userInfo = login
            session.setConfig("MaxAuthTries", "1")
            session.setConfig("StrictHostKeyChecking", "yes")
            if (server.useKey) {
                val key = requireNotNull(credentials.privateKey) { "Choose an SSH private key" }
                client.addIdentity("dfiles", key.copyOf(), null, credentials.password.takeIf { it.isNotEmpty() }?.toByteArray())
                session.setConfig("PreferredAuthentications", "publickey,keyboard-interactive")
            } else {
                require(credentials.password.isNotEmpty()) { "Enter your password" }
                session.setConfig("PreferredAuthentications", "keyboard-interactive,password")
            }
            session.timeout = 20_000
            session.connect(12_000)
            login.failure?.let { throw IOException(it) }
            session.serverAliveInterval = 20_000
            session.serverAliveCountMax = 2
        } catch (e: Exception) {
            close()
            rejected?.let { throw it }
            login.failure?.let { throw IOException(it) }
            if (login.askedForCode && e is JSchException && e.message.orEmpty().contains("auth", true)) {
                throw IOException("Sign-in failed. Check your credentials and try a fresh verification code.")
            }
            throw e
        } finally {
            session.userInfo = null
            client.removeAllIdentity()
        }
    }

    override fun close() {
        session.disconnect()
        client.removeAllIdentity()
    }
}
