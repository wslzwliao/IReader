package ireader.domain.usecases.epub

import android.content.Context
import ireader.core.source.LocalSource
import ireader.core.source.model.MangaInfo
import ireader.core.source.model.Text
import ireader.domain.data.repository.BookRepository
import ireader.domain.data.repository.ChapterRepository
import ireader.domain.models.entities.Book
import ireader.domain.models.entities.Chapter
import ireader.domain.storage.CacheManager
import ireader.domain.storage.StorageManager
import ireader.domain.usecases.file.FileSaver
import ireader.domain.usecases.files.GetSimpleStorage
import ireader.domain.utils.extensions.currentTimeToLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.parser.Parser
import java.io.File
import java.util.zip.ZipFile

/**
 * Android EPUB import using pure Kotlin with ZipFile and Ksoup
 * Handles content:// URIs by copying to temp file first
 */
actual class ImportEpub(
    private val bookRepository: BookRepository,
    private val chapterRepository: ChapterRepository,
    private val fileSaver: FileSaver,
    private val simpleStorage: GetSimpleStorage,
    private val cacheManager: CacheManager,
    private val storageManager: StorageManager,
    context: Context  // Use application context to avoid memory leaks
) {
    // Store application context which is safe to hold
    private val appContext: Context = context.applicationContext

    actual suspend fun parse(uris: List<ireader.domain.models.common.Uri>) = withContext(Dispatchers.IO) {
        val errors = mutableListOf<Pair<String, String>>()
        
        uris.forEach { uri ->
            try {
                importFile(uri)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val filePath = uri.androidUri.path ?: uri.toString()
                errors.add(filePath to (e.message ?: "Unknown error"))
                ireader.core.log.Log.debug { "Failed to import $filePath: ${e.message}" }
            }
        }
        
        if (errors.isNotEmpty()) {
            val errorMessage = errors.joinToString("\n") { (path, error) ->
                "${File(path).name}: $error"
            }
            throw Exception("Failed to import ${errors.size} file(s):\n$errorMessage")
        }
    }
    
    private fun getDisplayName(uri: ireader.domain.models.common.Uri): String {
        val cursor = appContext.contentResolver.query(
            uri.androidUri,
            arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )
        return cursor?.use {
            if (it.moveToFirst()) {
                val index = it.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0) it.getString(index) else null
            } else null
        } ?: uri.androidUri.lastPathSegment ?: "Imported book"
    }

    private suspend fun importFile(uri: ireader.domain.models.common.Uri) {
        val displayName = getDisplayName(uri)
        val extension = displayName.substringAfterLast('.', "").lowercase()
        if (extension == "txt") {
            importTxt(uri, displayName)
        } else {
            importEpub(uri)
        }
    }

    private suspend fun importTxt(uri: ireader.domain.models.common.Uri, displayName: String) {
        val bytes = fileSaver.readSource(uri).buffer().use { it.readByteArray() }
        if (bytes.isEmpty()) throw Exception("TXT file is empty")
        val text = decodeTxt(bytes).replace("\r\n", "\n").replace('\r', '\n').trimStart('\uFEFF')
        if (text.isBlank()) throw Exception("TXT file contains no readable text")

        val title = displayName.substringBeforeLast('.', displayName).ifBlank { "Imported TXT" }
        val author = "Unknown"
        val key = generateBookKey(title, author)
        val bookId = Book(
            title = title,
            key = key,
            favorite = true,
            sourceId = LocalSource.SOURCE_ID,
            cover = "",
            author = author,
            status = MangaInfo.PUBLISHING_FINISHED,
            description = "TXT 导入",
            lastUpdate = currentTimeToLong()
        ).let { bookRepository.upsert(it) }

        val headings = TXT_CHAPTER_HEADING.findAll(text).toList()
        val chapters = mutableListOf<Pair<String, String>>()
        if (headings.isEmpty()) {
            chapters += "正文" to text
        } else {
            val preface = text.substring(0, headings.first().range.first).trim()
            if (preface.isNotBlank()) chapters += "前言" to preface
            headings.forEachIndexed { index, heading ->
                val bodyStart = heading.range.last + 1
                val bodyEnd = headings.getOrNull(index + 1)?.range?.first ?: text.length
                val body = text.substring(bodyStart, bodyEnd).trim()
                if (body.isNotBlank()) chapters += heading.value.trim() to body
            }
            if (chapters.isEmpty()) chapters += "正文" to text
        }

        val batch = mutableListOf<Chapter>()
        chapters.forEachIndexed { index, pair ->
            val chapterTitle = pair.first
            val body = pair.second
            val paragraphs = body.split(Regex("\n[\t \u3000]*\n+"))
                .map(String::trim)
                .filter(String::isNotBlank)
            val content = (paragraphs.ifEmpty { listOf(body) }).map { Text(it) }
            batch += Chapter(
                name = chapterTitle.ifBlank { "第 " + (index + 1) + " 章" },
                key = key + "_chapter_" + index,
                bookId = bookId,
                content = content,
                number = index.toFloat(),
                dateUpload = currentTimeToLong()
            )
            if (batch.size >= 50) {
                chapterRepository.insertChapters(batch.toList())
                batch.clear()
            }
        }
        if (batch.isNotEmpty()) chapterRepository.insertChapters(batch)
        if (chapters.isEmpty()) throw Exception("No readable chapters found in TXT")
        ireader.core.log.Log.debug { "Successfully imported TXT: " + title + " (" + chapters.size + " chapters)" }
    }

    private fun decodeTxt(bytes: ByteArray): String {
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
        return when {
            bytes.size >= 3 && bytes.copyOfRange(0, 3).contentEquals(utf8Bom) ->
                bytes.copyOfRange(3, bytes.size).toString(Charsets.UTF_8)
            bytes.size >= 2 && bytes.copyOfRange(0, 2).contentEquals(utf16LeBom) ->
                bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16LE)
            bytes.size >= 2 && bytes.copyOfRange(0, 2).contentEquals(utf16BeBom) ->
                bytes.copyOfRange(2, bytes.size).toString(Charsets.UTF_16BE)
            else -> {
                val decoder = Charsets.UTF_8.newDecoder()
                    .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                    .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                try {
                    decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                } catch (_: Exception) {
                    java.nio.charset.Charset.forName("GB18030").decode(java.nio.ByteBuffer.wrap(bytes)).toString()
                }
            }
        }
    }

    private suspend fun importEpub(uri: ireader.domain.models.common.Uri) {
        // For content:// URIs, we need to copy to a temp file first
        val tempFile = File(appContext.cacheDir, "temp_epub_${currentTimeToLong()}.epub")
        
        try {
            // Copy content to temp file using Okio
            fileSaver.readSource(uri).buffer().use { source ->
                FileSystem.SYSTEM.sink(tempFile.toOkioPath()).buffer().use { sink ->
                    sink.writeAll(source)
                }
            }
            
            if (!tempFile.exists() || tempFile.length() == 0L) {
                throw Exception("Failed to read EPUB file")
            }
            
            ZipFile(tempFile).use { zip ->
                // Parse OPF file to get metadata and spine
                val opfEntry = findOpfFile(zip) ?: throw Exception("No OPF file found in EPUB")
                val opfContent = zip.getInputStream(opfEntry).bufferedReader().readText()
                val opfDoc = Ksoup.parse(opfContent, Parser.xmlParser())
                
                // Extract metadata
                val metadata = extractMetadata(opfDoc)
                val title = metadata["title"] ?: tempFile.nameWithoutExtension
                val author = metadata["author"] ?: "Unknown"
                val description = metadata["description"] ?: ""
                
                // Generate unique key
                val key = generateBookKey(title, author)
                bookRepository.delete(key)
                
                // Extract cover
                val coverPath = extractCover(zip, opfDoc, key)
                
                // Create book
                val bookId = Book(
                    title = title,
                    key = key,
                    favorite = true,
                    sourceId = LocalSource.SOURCE_ID,
                    cover = coverPath,
                    author = author,
                    status = MangaInfo.PUBLISHING_FINISHED,
                    description = description,
                    lastUpdate = currentTimeToLong()
                ).let { bookRepository.upsert(it) }
                
                // Extract and insert chapters in streaming batches
                val chapterCount = extractAndInsertChapters(zip, opfDoc, bookId, key)
                if (chapterCount == 0) {
                    throw Exception("No readable content found in EPUB")
                }
                
                ireader.core.log.Log.debug { "Successfully imported: $title ($chapterCount chapters)" }
            }
        } finally {
            // Clean up temp file
            if (tempFile.exists()) {
                tempFile.delete()
            }
        }
    }
    
    private fun findOpfFile(zip: ZipFile): java.util.zip.ZipEntry? {
        // Read container.xml to find OPF location
        val containerEntry = zip.getEntry("META-INF/container.xml")
        if (containerEntry != null) {
            val containerXml = zip.getInputStream(containerEntry).bufferedReader().readText()
            val doc = Ksoup.parse(containerXml, Parser.xmlParser())
            val rootfile = doc.selectFirst("rootfile[full-path]")
            val opfPath = rootfile?.attr("full-path")
            if (opfPath != null) {
                return zip.getEntry(opfPath)
            }
        }
        
        // Fallback: search for .opf files
        return zip.entries().asSequence().find { it.name.endsWith(".opf") }
    }
    
    private fun extractMetadata(opfDoc: Document): Map<String, String> {
        val metadata = mutableMapOf<String, String>()
        
        opfDoc.selectFirst("metadata")?.let { meta ->
            meta.selectFirst("dc|title, title")?.text()?.let { metadata["title"] = it }
            meta.selectFirst("dc|creator, creator")?.text()?.let { metadata["author"] = it }
            meta.selectFirst("dc|description, description")?.text()?.let { metadata["description"] = it }
        }
        
        return metadata
    }
    
    private fun extractCover(zip: ZipFile, opfDoc: Document, key: String): String {
        val cacheDir = cacheManager.getCacheSubDirectory("library_covers")
        val coverFile = cacheDir / "$key.jpg"
        
        try {
            // Try to find cover image reference
            val coverItem = opfDoc.select("item[properties*=cover-image], item[id=cover], item[id=cover-image]").firstOrNull()
            val coverHref = coverItem?.attr("href")
            
            if (coverHref != null) {
                val opfPath = findOpfFile(zip)?.name ?: ""
                val basePath = if (opfPath.contains("/")) opfPath.substringBeforeLast("/") + "/" else ""
                val fullPath = basePath + coverHref
                
                zip.getEntry(fullPath)?.let { entry ->
                    zip.getInputStream(entry).use { input ->
                        FileSystem.SYSTEM.sink(coverFile).buffer().use { sink ->
                            sink.write(input.readBytes())
                        }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ireader.core.log.Log.debug { "Failed to extract cover: ${e.message}" }
        }
        
        return coverFile.toString()
    }
    
    private suspend fun extractAndInsertChapters(zip: ZipFile, opfDoc: Document, bookId: Long, key: String): Int {
        val opfPath = findOpfFile(zip)?.name ?: ""
        val basePath = if (opfPath.contains("/")) opfPath.substringBeforeLast("/") + "/" else ""
        
        // Get spine items
        val spineItems = opfDoc.select("spine itemref")
        val manifestItems = opfDoc.select("manifest item").associateBy { it.attr("id") }
        
        val batch = mutableListOf<Chapter>()
        var totalInserted = 0
        val batchSize = 50
        
        spineItems.forEachIndexed { index, itemref ->
            val idref = itemref.attr("idref")
            val manifestItem = manifestItems[idref]
            val href = manifestItem?.attr("href") ?: return@forEachIndexed
            
            val fullPath = basePath + href
            val entry = zip.getEntry(fullPath) ?: return@forEachIndexed
            
            try {
                val html = zip.getInputStream(entry).bufferedReader().readText()
                val doc = Ksoup.parse(html)
                
                // Extract title
                val title = doc.selectFirst("h1, h2, h3, title")?.text()?.trim()
                    ?: "Chapter ${index + 1}"
                
                // Extract content
                val content = extractTextContent(doc)
                
                if (content.isNotEmpty()) {
                    batch.add(
                        Chapter(
                            name = title,
                            key = "${key}_chapter_$index",
                            bookId = bookId,
                            content = content,
                            number = index.toFloat(),
                            dateUpload = currentTimeToLong()
                        )
                    )
                    
                    if (batch.size >= batchSize) {
                        chapterRepository.insertChapters(batch)
                        totalInserted += batch.size
                        batch.clear()
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ireader.core.log.Log.debug { "Failed to extract chapter $index: ${e.message}" }
            }
        }
        
        if (batch.isNotEmpty()) {
            chapterRepository.insertChapters(batch)
            totalInserted += batch.size
            batch.clear()
        }
        
        return totalInserted
    }
    
    private fun extractTextContent(doc: Document): List<Text> {
        return EpubTextExtractor.extractTextContent(doc)
    }
    
    private val TXT_CHAPTER_HEADING = Regex(
        """(?im)^\s*(第[0-9０-９一二三四五六七八九十百千万零〇两]+[章节回卷部篇][^\r\n]*|序章|序幕|楔子|前言|终章|尾声|后记|番外(?:篇)?(?:[0-9０-９一二三四五六七八九十]*)?|Chapter\s+\d+[^\r\n]*|Prologue|Epilogue)\s*$"""
    )

    private fun generateBookKey(title: String, author: String): String {
        val sanitized = "${title}_${author}".replace(Regex("[^a-zA-Z0-9]"), "_")
        val timestamp = currentTimeToLong()
        return "${sanitized}_$timestamp"
    }

    actual fun getCacheSize(): String {
        return cacheManager.getCacheSize()
    }

    actual fun removeCache() {
        cacheManager.clearAllCache()
    }
}
