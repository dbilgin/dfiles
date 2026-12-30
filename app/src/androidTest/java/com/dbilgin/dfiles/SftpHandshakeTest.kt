package com.dbilgin.dfiles

import androidx.test.platform.app.InstrumentationRegistry
import com.dbilgin.dfiles.data.sftp.*
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Optional deployment smoke test. An untrusted key terminates the handshake before authentication. */
class SftpHandshakeTest {
    @Test fun verifyHost() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.containsKey("sftpHost") && args.containsKey("fingerprint"))
        val host = args.getString("sftpHost")!!
        val server = Server(name = host, host = host, port = args.getString("sftpPort", "22").toInt(),
            username = "fixture", directory = "/", useKey = false, remember = false)
        try {
            Connection(server, Credentials("unused")).close()
            error("Unverified host was accepted")
        } catch (e: UnknownHostKey) {
            assertEquals(args.getString("fingerprint"), e.fingerprint)
        }
    }
}
