// SPDX-License-Identifier: GPL-3.0-or-later
package code.name.monkey.retromusic.personal

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.security.MessageDigest

/** Local file selected by the listener. Only write a new document, never replace a song. */
object ImportTrack {
    suspend fun copy(context: Context, input: Uri, tree: Uri) {
        val resolver = context.contentResolver
        val mime = requireNotNull(resolver.getType(input)).also { require(it.startsWith("audio/")) }
        val name = requireNotNull(resolver.query(input,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)).use {
            require(it.moveToFirst())
            it.getString(0)
        }
        save(context,tree,name,mime,input) { requireNotNull(resolver.openInputStream(input)) }
    }

    suspend fun save(context: Context, tree: Uri, name: String, mime: String, input: Uri? = null,
                     open: () -> java.io.InputStream) {
        val resolver = context.contentResolver
        require(name.isNotBlank() && '/' !in name && '\\' !in name && !name.any { it.isISOControl() })
        require(name.substringAfterLast('.').lowercase() in setOf("mp3","m4a","wav","flac","aac","opus","ogg","aiff"))
        val id = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,id)
        requireNotNull(resolver.query(children,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)).use {
            while (it.moveToNext()) require(!name.equals(it.getString(0),true))
        }
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree,id)
        val output = requireNotNull(DocumentsContract.createDocument(resolver,parent,mime,name))
        require(output != input)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(128*1024)
            var size = 0L
            open().use { source ->
                requireNotNull(resolver.openOutputStream(output)).use { dest ->
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = source.read(buffer)
                        if (n < 0) break
                        size += n
                        require(n > 0 && size <= 1024L*1024*1024)
                        digest.update(buffer,0,n)
                        dest.write(buffer,0,n)
                    }
                }
            }
            val original = digest.digest()
            requireNotNull(resolver.openInputStream(output)).use { source ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = source.read(buffer)
                    if (n < 0) break
                    require(n > 0)
                    digest.update(buffer,0,n)
                }
            }
            currentCoroutineContext().ensureActive()
            require(size > 0 && original.contentEquals(digest.digest()))
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver,output) }
            throw e
        }
    }
}
