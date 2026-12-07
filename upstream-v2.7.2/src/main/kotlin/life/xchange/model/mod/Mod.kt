package life.xchange.model.mod

import life.xchange.*
import life.xchange.compatibility.ModMetadata
import life.xchange.compatibility.Version
import java.nio.file.Path
import kotlin.io.path.name

val disallowedCharacters = """[\\/:*?"<>|\x00-\x1f]""".toRegex()
val String.sanitized: String get() = replace(disallowedCharacters, "")

interface ModInfo {
    val name: String
    val version: Version?
    val metadataReadFailure: String?
    val baseDirectory: Path get() = unpackedDir.resolve(name.sanitized)
}

sealed class Mod(
    val path: Path,
    val fileName: ModName = ModName(path.name),
) : ModInfo {
    companion object {
        fun from(path: Path, name: ModName = ModName(path.name)): Mod? = when (ModFileType.from(path)) {
            ModFileType.XCL, ModFileType.ZIP -> ZipMod(path, name)
            ModFileType.TWEE -> TweeMod(path, name)
            ModFileType.JS -> JSMod(path, name)
            else -> null
        }
    }
    abstract val passages: Set<Passage>
    override var metadataReadFailure: String? = null
        protected set
    open val metadata: ModMetadata? get() = null

    override val version: Version? get() = metadata?.version?.takeUnless { it == "null" }?.let(::Version)
    override val name get() = metadata?.name ?: fileName.value

    override fun equals(other: Any?): Boolean = other is Mod && fileName == other.fileName
    override fun hashCode(): Int = fileName.hashCode()
    override fun toString(): String = "$name version ${metadata?.version} ($fileName)"
}

interface Passage {
    val name: PassageName
    val tags: List<String>
    var filePath: String?
    val passageText: String
}

@JvmInline
value class ModName(val value: String) {
  override fun toString() = value
}

@JvmInline
value class PassageName(val value: String) {
  override fun toString() = value
}