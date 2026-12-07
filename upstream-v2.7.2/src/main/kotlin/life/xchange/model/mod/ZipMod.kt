package life.xchange.model.mod

import com.charleskorn.kaml.EmptyYamlDocumentException
import life.xchange.ModFileType
import life.xchange.charSetSafeRead
import life.xchange.compatibility.ModMetadata
import life.xchange.rootDir
import life.xchange.tweePassages
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlin.io.path.name
import kotlin.sequences.flatMap

class ZipMod(path: Path, name: ModName = ModName(path.name)) : Mod(path, name) {
    fun <R> withZipFile(action: (ZipFile) -> R) = ZipFile(path.toFile()).use(action)

    override val metadata: ModMetadata? by lazy {
        try {
            withZipFile { zip ->
                zip.entries().asSequence().find { it.name.endsWith(".meta") }?.let {
                    try {
                        ModMetadata.loadFromString(zip.charSetSafeRead(it))
                    } catch (_: EmptyYamlDocumentException) {
                        null
                    }
                }
            }
        } catch (e: Exception) {
            metadataReadFailure = "${e::class.simpleName}: ${e.message}"
            null
        }
    }

    override val passages: Set<Passage> by lazy {
        withZipFile { zip ->
            zip.entries().asSequence()
                .filter { e -> ModFileType.from(rootDir.resolve(e.name)) == ModFileType.TWEE }
                .map(zip::charSetSafeRead)
                .flatMap(String::tweePassages)
                .toSet()
        }
    }
}