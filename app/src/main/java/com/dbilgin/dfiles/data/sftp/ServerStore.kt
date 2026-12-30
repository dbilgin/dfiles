package com.dbilgin.dfiles.data.sftp

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A single authenticated, device-bound file. No credentials in preferences or backups. */
class ServerStore(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "sftp-servers"))
    private val secrets = mutableMapOf<String, Credentials>()
    private val profiles = MutableStateFlow<List<Server>>(emptyList())
    val servers = profiles.asStateFlow()
    @Volatile var unreadable = false
        private set

    private val key by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "dfiles-sftp"
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    @Synchronized fun load() {
        if (!file.baseFile.exists()) return
        try {
            val bytes = file.readFully()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
            val items = JSONArray(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
            profiles.value = List(items.length()) { index ->
                val row = items.getJSONObject(index)
                val id = row.getString("id")
                if (row.getBoolean("remember")) {
                    secrets[id] = Credentials(row.getString("secret"),
                        row.optString("key").takeIf { it.isNotEmpty() }?.let { Base64.getDecoder().decode(it) })
                }
                Server(id, row.getString("name"), row.getString("host"), row.getInt("port"),
                    row.getString("username"), row.getString("directory"), row.getBoolean("useKey"),
                    row.getBoolean("remember"), row.getString("fingerprint"))
            }
        } catch (_: Exception) {
            unreadable = true
        }
    }

    @Synchronized fun credentials(server: Server) = secrets[server.id]

    @Synchronized fun save(server: Server, credentials: Credentials?) {
        check(!unreadable) { "Could not unlock saved servers on this device" }
        val next = profiles.value.filterNot { it.id == server.id } + if (credentials == null) emptyList() else listOf(server)
        val rows = JSONArray()
        for (profile in next) {
            val row = JSONObject().put("id", profile.id).put("name", profile.name)
                .put("host", profile.host).put("port", profile.port).put("username", profile.username)
                .put("directory", profile.directory).put("useKey", profile.useKey)
                .put("remember", profile.remember).put("fingerprint", profile.fingerprint)
            if (profile.remember) {
                val auth = requireNotNull(if (profile.id == server.id) credentials else secrets[profile.id])
                row.put("secret", auth.password)
                auth.privateKey?.let { row.put("key", Base64.getEncoder().encodeToString(it)) }
            }
            rows.put(row)
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.iv + cipher.doFinal(rows.toString().toByteArray())
        val stream = file.startWrite()
        try {
            stream.write(encrypted)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
        if (credentials == null) secrets.remove(server.id) else secrets[server.id] = credentials
        profiles.value = next
    }

    fun server(path: String) = profiles.value.find { it.root == path.serverRoot() }

    internal fun connect(path: String): Connection {
        val profile = requireNotNull(server(path)) { "Server removed" }
        val auth = requireNotNull(credentials(profile)) { "Select this server again to sign in" }
        return Connection(profile, auth)
    }
}
