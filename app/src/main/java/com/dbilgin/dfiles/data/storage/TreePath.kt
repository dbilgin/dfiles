package com.dbilgin.dfiles.data.storage

import android.net.Uri
import android.provider.DocumentsContract
import com.dbilgin.dfiles.data.sftp.serverRoot
import java.util.Base64

// A document ID is opaque. It can contain slashes and need not resemble the display name.
// Each segment records the ID and label so navigating up never requires guessing a parent.
private fun encode(text: String) = Base64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
private fun decode(text: String) = String(Base64.getUrlDecoder().decode(text), Charsets.UTF_8)

fun String.connectedRoot(): String? = if (startsWith("saf://")) "saf://" + drop(6).substringBefore('/') else serverRoot()

internal object TreePath {
    fun root(tree: String) = "saf://" + encode(tree)
    fun tree(path: String) = Uri.parse(decode(path.drop(6).substringBefore('/')))
    fun child(parent: String, id: String, name: String) = "$parent/${encode(id)}:${encode(name)}"
    fun name(segment: String) = decode(segment.substringAfterLast(':'))
    fun id(segment: String) = decode(segment.substringBefore(':'))
    fun document(path: String): Uri {
        val tree = tree(path)
        val id = if (path == path.connectedRoot()) DocumentsContract.getTreeDocumentId(tree)
            else id(path.substringAfterLast('/'))
        return DocumentsContract.buildDocumentUriUsingTree(tree, id)
    }
    fun identity(path: String) = document(path).let { it.authority to DocumentsContract.getDocumentId(it) }
    fun display(path: String) = path.substringAfter(path.connectedRoot()!!).split('/')
        .filter(String::isNotEmpty).joinToString("/", prefix = "/") { name(it) }
}
