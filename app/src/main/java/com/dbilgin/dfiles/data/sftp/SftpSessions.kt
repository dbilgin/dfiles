package com.dbilgin.dfiles.data.sftp

import com.jcraft.jsch.JSchException
import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class CodeRequest(val address: String) {
    private val answer = CompletableDeferred<String?>()
    fun respond(code: String?) { answer.complete(code) }
    suspend fun await() = answer.await()
}

/** One SSH login per profile, with independent channels for concurrent file operations. */
internal class SftpSessions(private val scope: CoroutineScope, private val idleMillis: Long = 300_000) {
    private class Entry(val connection: Connection, val credentials: Credentials) {
        var channels = 0
        var expiry: Job? = null
        fun close() {
            expiry?.cancel()
            connection.close()
        }
    }

    private val sessions = mutableMapOf<String, Entry>()
    private val lock = Mutex()
    private val pending = MutableStateFlow<CodeRequest?>(null)
    val challenge = pending.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            try {
                awaitCancellation()
            } finally {
                withContext(NonCancellable) {
                    lock.withLock {
                        sessions.values.forEach { it.close() }
                        sessions.clear()
                    }
                }
            }
        }
    }

    // JSch invokes this callback synchronously on the connecting IO worker. Keep the
    // original handshake alive while the UI waits, and link cancellation to its caller.
    private fun requestCode(server: Server, job: Job): String? {
        val request = CodeRequest(server.address)
        pending.value = request
        return try {
            runBlocking(job) { withTimeoutOrNull(90_000) { request.await() } }
        } finally {
            pending.value = null
        }
    }

    suspend fun open(server: Server, credentials: Credentials, allowLogin: Boolean = true): SftpVolume = lock.withLock {
        val job = currentCoroutineContext().job
        job.ensureActive()
        val previous = sessions[server.id]
        if (previous != null) {
            val ssh = previous.connection
            val sameEndpoint = ssh.server.copy(name = server.name, remember = server.remember) == server
            if (sameEndpoint && previous.credentials === credentials && ssh.connected) {
                try {
                    return@withLock lease(previous)
                } catch (_: JSchException) {
                    // A stale connection can fail to open a channel. No file operation has started.
                    if (previous.channels != 0) throw IOException("Could not open another SFTP channel.")
                }
            }
            if (!allowLogin) throw IOException("Refresh to sign in again.")
            sessions.remove(server.id)?.close()
        }
        job.ensureActive()
        if (!allowLogin) throw IOException("Refresh to sign in again.")
        val ssh = Connection(server, credentials) { requestCode(server, job) }
        try {
            job.ensureActive()
            scope.ensureActive()
            val entry = Entry(ssh, credentials)
            val volume = lease(entry)
            sessions[server.id] = entry
            volume
        } catch (e: Exception) {
            ssh.close()
            throw e
        }
    }

    private fun lease(entry: Entry): SftpVolume {
        val volume = SftpVolume(entry.connection) {
            scope.launch(Dispatchers.IO) {
                lock.withLock {
                    val id = entry.connection.server.id
                    entry.channels--
                    if (sessions[id] !== entry || entry.channels != 0) return@withLock
                    entry.expiry = scope.launch(Dispatchers.IO) {
                        delay(idleMillis)
                        lock.withLock {
                            if (sessions[id] === entry && entry.channels == 0) sessions.remove(id)?.close()
                        }
                    }
                }
            }
        }
        entry.expiry?.cancel()
        entry.channels++
        return volume
    }

    suspend fun forget(id: String, credentials: Credentials? = null) = lock.withLock {
        if (credentials == null || sessions[id]?.credentials === credentials) sessions.remove(id)?.close()
    }
}
