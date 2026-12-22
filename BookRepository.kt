package com.eduvista.max.data

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

private val Context.store by preferencesDataStore("eduvista_settings")
data class PdfImportResult(val bookId: String, val duplicate: Boolean)

class BookRepository(private val context: Context, private val dao: EduDao) {
    val books: Flow<List<BookEntity>> = dao.observeBooks()
    val activeBookId: Flow<String?> = context.store.data.map { it[stringPreferencesKey("active_book_id")] }
    suspend fun setActive(id: String?) { context.store.edit { p -> if (id == null) p.remove(stringPreferencesKey("active_book_id")) else p[stringPreferencesKey("active_book_id")] = id } }
    suspend fun importPdf(uri: Uri): Result<PdfImportResult> = withContext(Dispatchers.IO) {
        var copiedFile: File? = null
        runCatching {
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME); if (i >= 0 && c.moveToFirst()) c.getString(i) else null
            } ?: "Textbook.pdf"
            require(name.endsWith(".pdf", true)) { "Please select a PDF file." }
            val target = File(context.filesDir, "books/${UUID.randomUUID()}_${name.replace(Regex("[^A-Za-z0-9._-]"), "_")}").apply { parentFile?.mkdirs() }
            copiedFile = target
            context.contentResolver.openInputStream(uri).use { input -> requireNotNull(input) { "Cannot read the selected file." }; target.outputStream().use { input.copyTo(it) } }
            val digest = MessageDigest.getInstance("SHA-256")
            target.inputStream().buffered().use { stream -> val buffer = ByteArray(64 * 1024); while (true) { val n = stream.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) } }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            val existing = dao.duplicate(hash)
            if (existing != null) {
                target.delete()
                copiedFile = null
                return@runCatching PdfImportResult(existing.id, duplicate = true)
            }
            val id = UUID.randomUUID().toString()
            dao.insertBook(BookEntity(id, name.substringBeforeLast('.'), name, target.absolutePath, hash, extractionStatus = "Waiting", extractionMessage = "Waiting to extract text"))
            copiedFile = null
            PdfImportResult(id, duplicate = false)
        }.onFailure {
            copiedFile?.delete()
        }
    }
    suspend fun deleteBook(book: BookEntity) = withContext(Dispatchers.IO) {
        dao.deleteBookAndProgress(book.id) // One Room transaction; child chapter/page rows cascade.
        File(book.filePath).delete()
    }
}
