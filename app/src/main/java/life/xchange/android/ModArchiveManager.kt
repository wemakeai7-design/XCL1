package life.xchange.android

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.util.zip.ZipInputStream

/** SAF-based ZIP handling. Extraction is constrained to Mods/<archive-name>/ and rejects traversal. */
object ModArchiveManager {
    data class Result(val installedFolder: String, val files: Int)

    fun inspect(context: Context, archive: Uri): List<String> {
        val result = mutableListOf<String>()
        context.contentResolver.openInputStream(archive).use { input ->
            requireNotNull(input) { "Cannot open selected archive" }
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (!entry.isDirectory) result += entry.name
                    zip.closeEntry()
                }
            }
        }
        return result
    }

    fun install(context: Context, gameTree: Uri, archive: Uri, archiveLabel: String): Result {
        val root = DocumentFile.fromTreeUri(context, gameTree) ?: error("Game folder is unavailable")
        val mods = root.findFile("Mods")?.takeIf { it.isDirectory } ?: root.createDirectory("Mods")
            ?: error("Cannot create Mods directory. Check folder permission.")
        val safeName = archiveLabel.substringBeforeLast('.', archiveLabel)
            .replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifBlank { "Imported Mod" }
        require(safeName != "." && safeName != "..") { "Invalid archive name" }
        require(mods.findFile(safeName) == null) { "A mod named '$safeName' is already installed. Remove it first." }
        val destination = mods.createDirectory(safeName) ?: error("Cannot create mod folder")
        var count = 0
        try {
            context.contentResolver.openInputStream(archive).use { input ->
                requireNotNull(input) { "Cannot open selected archive" }
                ZipInputStream(input).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val normalized = entry.name.replace('\\', '/').trimEnd('/')
                        val parts = normalized.split('/')
                        require(!entry.name.startsWith('/') && parts.none { it == ".." || it.isEmpty() } ) {
                            "Unsafe path in archive: ${entry.name}"
                        }
                        var parent = destination
                        for (part in parts.dropLast(1)) {
                            parent = parent.findFile(part)?.takeIf { it.isDirectory }
                                ?: parent.createDirectory(part) ?: error("Cannot create folder $part")
                        }
                        if (entry.isDirectory) {
                            if (parts.isNotEmpty()) parent.findFile(parts.last()) ?: parent.createDirectory(parts.last())
                        } else {
                            val filename = parts.last()
                            require(parent.findFile(filename) == null) { "Duplicate archive path: ${entry.name}" }
                            val mime = if (filename.endsWith(".js", true)) "text/javascript" else "application/octet-stream"
                            val target = parent.createFile(mime, filename) ?: error("Cannot create ${entry.name}")
                            context.contentResolver.openOutputStream(target.uri).use { output ->
                                requireNotNull(output) { "Cannot write ${entry.name}" }
                                zip.copyTo(output)
                            }
                            count++
                        }
                        zip.closeEntry()
                    }
                }
            }
        } catch (e: Exception) {
            destination.delete()
            throw e
        }
        return Result("Mods/$safeName", count)
    }

    fun remove(context: Context, gameTree: Uri, modFolderName: String): Boolean {
        val root = DocumentFile.fromTreeUri(context, gameTree) ?: return false
        val mods = root.findFile("Mods")?.takeIf { it.isDirectory } ?: return false
        return mods.findFile(modFolderName)?.delete() ?: false
    }
}
