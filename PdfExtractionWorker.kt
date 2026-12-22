package com.eduvista.max.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.eduvista.max.data.*
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class PdfExtractionWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val id = inputData.getString("bookId") ?: return@withContext Result.failure()
        val dao = EduDatabase.get(applicationContext).dao()
        val book = dao.book(id) ?: return@withContext Result.failure()
        val file = File(book.filePath)
        if (!file.isFile || file.length() < 8) {
            dao.updateBook(book.copy(extractionStatus="Failed", extractionMessage="The PDF file is missing or empty."))
            return@withContext Result.failure()
        }
        try {
            val header = file.inputStream().use { input -> ByteArray(1024).also { input.read(it) }.toString(Charsets.ISO_8859_1) }
            require(header.contains("%PDF-")) { "The selected file does not have a valid PDF header." }
            dao.updateBook(book.copy(extractionStatus="Extracting", extractionMessage="Opening PDF safely…"))
            PDFBoxResourceLoader.init(applicationContext)
            PDDocument.load(file).use { doc ->
                if (doc.isEncrypted) throw IllegalArgumentException("This PDF is password-protected. Import an unlocked copy.")
                val total = doc.numberOfPages
                require(total > 0) { "This PDF contains no pages." }
                // Do not destroy the previous extraction until the replacement file has
                // passed header, parser, encryption and page-count validation.
                // Saved learning progress and exam history are intentionally preserved.
                dao.deleteChaptersForBook(id)
                dao.deletePagesForBook(id)
                val title = doc.documentInformation?.title?.trim()?.takeIf { it.isNotBlank() } ?: book.title
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                val batch = ArrayList<ExtractedPageEntity>(20)
                val chapters = mutableListOf<ChapterEntity>()
                val chapterPattern = Regex("(?im)^\\s*((?:chapter|unit|lesson)\\s+[0-9ivxlcdm০-৯]+[^\\n]{0,120}|(?:অধ্যায়|অধ্যায়|পাঠ|ইউনিট)\\s*[০-৯0-9]+[^\\n]{0,120})\\s*$")
                var activeTitle = "Introduction"
                var startPage = 1
                var chapterIndex = 0
                var nonEmpty = 0
                val chapterText = StringBuilder()
                fun flush(endPage: Int) {
                    val value = chapterText.toString().trim()
                    val contentOnly = value.replace(Regex("\\[Page \\d+\\]"), "").trim()
                    if (contentOnly.isNotBlank()) chapters += ChapterEntity("$id-ch${++chapterIndex}", id, activeTitle, startPage, endPage.coerceAtLeast(startPage), value)
                    chapterText.setLength(0)
                }
                for (page in 1..total) {
                    if (isStopped) {
                        dao.updateBook(book.copy(pageCount=total, extractionStatus="Cancelled", extractionMessage="Extraction cancelled. You can retry this book."))
                        return@withContext Result.failure()
                    }
                    stripper.startPage = page
                    stripper.endPage = page
                    val raw = stripper.getText(doc).replace('\u0000', ' ').replace(Regex("[\\t ]+"), " ").trim()
                    if (raw.isNotBlank()) nonEmpty++
                    batch += ExtractedPageEntity(id, page, raw)
                    chapterText.appendLine("[Page $page]")
                    raw.lines().forEach { line ->
                        val match = chapterPattern.matchEntire(line.trim())
                        if (match != null) {
                            flush(page - 1)
                            activeTitle = match.groupValues[1].trim()
                            startPage = page
                        } else if (line.isNotBlank()) chapterText.appendLine(line.trim())
                    }
                    if (batch.size >= 20 || page == total) {
                        dao.insertPages(batch.toList())
                        batch.clear()
                    }
                    setProgress(workDataOf("currentPage" to page, "totalPages" to total, "percent" to (page * 100 / total)))
                    if (page % 12 == 0 || page == total) {
                        dao.updateBook(book.copy(title=title,pageCount=total,extractionStatus="Extracting",extractionMessage="Extracted $page of $total pages…"))
                    }
                }
                if (nonEmpty == 0) {
                    dao.updateBook(book.copy(title=title,pageCount=total,extractionStatus="Failed",extractionMessage="No selectable text was found. This appears to be a scanned/image-only PDF; OCR is required."))
                    return@withContext Result.success()
                }
                flush(total)
                if (chapters.isEmpty()) {
                    // A book without recognized chapter headings remains one honest, page-indexed section.
                    // The page rows are already saved; build a single chapter from the captured text.
                    chapters += ChapterEntity("$id-ch1", id, "Full book", 1, total, chapterText.toString())
                }
                dao.updateBook(book.copy(title=title,pageCount=total,extractionStatus="Saving",extractionMessage="Saving chapter index…"))
                dao.insertChapters(chapters)
                dao.updateBook(book.copy(title=title,pageCount=total,extractionStatus="Completed",extractionMessage="Extracted selectable text from $nonEmpty of $total pages; indexed ${chapters.size} section(s)."))
            }
            Result.success()
        } catch (e: Exception) {
            dao.updateBook(book.copy(extractionStatus="Failed", extractionMessage=e.message ?: "PDF extraction failed. The file may be damaged or unsupported."))
            Result.failure()
        }
    }
}
