package life.xchange.model.mod

import com.charleskorn.kaml.EmptyYamlDocumentException
import life.xchange.ModFileType
import life.xchange.charSetSafeRead
import life.xchange.compatibility.ModMetadata
import life.xchange.tweePassages
import life.xchange.util.walk
import java.nio.file.Path
import kotlin.io.path.name
import kotlin.sequences.flatMap

class DirectoryMod(path: Path, name: ModName = ModName(path.name)) : Mod(path, name) {
    override val metadata: ModMetadata? by lazy {
        try {
            path.walk().find { it.name.endsWith(".meta") }?.let {
                try {
                    ModMetadata.loadFromString(it.charSetSafeRead())
                } catch (_: EmptyYamlDocumentException) {
                    null
                }
            }
        } catch (e: Exception) {
            metadataReadFailure = "${e::class.simpleName}: ${e.message}"
            null
        }
    }

    override val passages: Set<Passage> by lazy {
        path.walk()
            .filter { ModFileType.from(it) == ModFileType.TWEE }
            .map(Path::charSetSafeRead)
            .flatMap(String::tweePassages)
            .toSet()
    }
}