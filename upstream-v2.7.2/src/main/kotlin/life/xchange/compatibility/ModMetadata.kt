package life.xchange.compatibility

import com.charleskorn.kaml.Yaml
import com.charleskorn.kaml.YamlConfiguration
import kotlinx.serialization.Serializable
import java.io.OutputStream


@Serializable
data class ModMetadata(
    val metaVersion: Int,
    val name: String,
    val version: String,
    val author: String,
    val baseGameVersion: VersionSpec? = null,
    val url: String? = null,
    val loversLabId: Int? = null,
    val requiredMods: List<OtherModReference> = listOf(),
    val compatibleMods: List<OtherModReference> = listOf(),
    val incompatibleMods: List<OtherModReference> = listOf(),
    val equivalentMods: List<OtherModReference> = listOf(),
) {
    companion object {
        fun loadFromString(yaml: String): ModMetadata? {
            if (yaml.isEmpty()) return null
            return Yaml(configuration = YamlConfiguration(strictMode = false)).decodeFromString(serializer(), yaml)
        }
    }

    fun streamTo(stream: OutputStream) {
        Yaml.default.encodeToStream(serializer(), this, stream)
    }
}

@Serializable
class Version(private val versionString: String) : Comparable<Version> {
    private val versionParts: List<String> = """\d+|[a-z]+""".toRegex(RegexOption.IGNORE_CASE)
        .findAll(versionString)
        .map(MatchResult::value)
        .toList()

    private fun compareVersions(one: String, other: String): Int = when {
        one.all(Char::isDigit) && other.all(Char::isDigit) -> one.toInt().compareTo(other.toInt())
        else -> one.lowercase().compareTo(other.lowercase())
    }

    enum class Matches { NONE, MAJOR, MINOR, PATCH }

    fun similarityTo(other: Version) = versionParts.zip(other.versionParts).takeWhile { (a, b) -> a == b }.size
    fun matchesAtLeast(other: Version, target: Matches) = similarityTo(other) >= target.ordinal
    fun differsAt(other: Version, target: Matches) = similarityTo(other) < target.ordinal

    override fun compareTo(other: Version): Int {
        val myParts = versionParts
        val otherParts = other.versionParts
        repeat(maxOf(myParts.size, otherParts.size)) {
            val mine = myParts.getOrElse(it) { "0" }
            val theirs = otherParts.getOrElse(it) { "0" }
            val compare = compareVersions(mine, theirs)
            if (compare != 0) return compare
        }
        return 0
    }

    override fun equals(other: Any?): Boolean = other is Version && compareTo(other) == 0
    override fun hashCode(): Int = versionParts.hashCode()
    override fun toString(): String = versionString
}

@Serializable
data class OtherModReference(val name: String, val loversLabId: Int? = null, val version: VersionSpec? = null, val loadMyMod: ModLoadOrder? = null)

@Serializable
data class VersionSpec(val exactly: String? = null, val atLeast: String? = null, val atMost: String? = null, val before: String? = null) {
    fun matchesVersion(version: Version?): Boolean = version == null || matchesVersion(version.toString())

    fun matchesVersion(version: String): Boolean {
        if (exactly != null) return version == exactly
        val v = Version(version)
        if (atLeast != null && v < Version(atLeast)) return false
        if (atMost != null && v > Version(atMost)) return false
        return before == null || v < Version(before)
    }


    override fun toString(): String {
        if (exactly != null) {
            return "$exactly (exactly)"
        }
        if (atLeast != null && atMost != null) {
            return "between $atLeast and $atMost"
        }
        if (atLeast != null && before != null) {
            return "at least $atLeast and before $before"
        }
        if (atLeast != null) {
            return "$atLeast or newer"
        }
        if (atMost != null) {
            return "$atMost or older"
        }
        if (before != null) {
            return "before $before"
        }
        return "any"
    }
}

val VersionSpec?.minimumVersion: Version
    get() = when {
        this?.exactly != null -> Version(exactly)
        this?.atLeast != null -> Version(atLeast)
        else -> Version("0")
    }

enum class ModRelationship {
    REQUIRED, COMPATIBLE, INCOMPATIBLE, EQUIVALENT
}

enum class ModLoadOrder {
    BEFORE, AFTER, ANY
}