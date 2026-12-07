package life.xchange.model.mod

import com.charleskorn.kaml.EmptyYamlDocumentException
import life.xchange.charSetSafeRead
import life.xchange.compatibility.ModMetadata
import life.xchange.tweePassages
import java.nio.file.Path
import kotlin.io.path.name

class TweeMod(path: Path, name: ModName = ModName(path.name)) : Mod(path, name) {
    private val text by lazy { path.charSetSafeRead() }
    private val comment by lazy {
        text.lineSequence()
            .dropWhile { !it.startsWith(":: ") && !it.startsWith("# meta") }
            .takeWhile {
                !it.startsWith(":: ") && !it.startsWith("# /meta")
            }
            .joinToString("\n")
    }

    override val metadata: ModMetadata? by lazy {
        try {
            ModMetadata.loadFromString(comment)
        } catch (_: EmptyYamlDocumentException) {
            null
        } catch (e: Exception) {
            metadataReadFailure = "${e::class.simpleName}: ${e.message}"
            null
        }
    }

    override val passages: Set<Passage> by lazy {
        text.tweePassages.toSet()
    }
}