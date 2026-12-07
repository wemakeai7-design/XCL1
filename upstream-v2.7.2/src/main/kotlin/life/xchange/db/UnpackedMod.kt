package life.xchange.db

import kotlinx.serialization.json.Json
import life.xchange.compatibility.ModRelationship
import life.xchange.compatibility.Version
import life.xchange.compatibility.VersionSpec
import life.xchange.model.mod.ModInfo
import life.xchange.rootDir
import life.xchange.settings.Settings
import life.xchange.updates.ModUpdateChecker
import life.xchange.util.kebabCase
import life.xchange.util.walk
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass
import org.jetbrains.exposed.v1.json.json
import java.nio.file.Path
import kotlin.time.Instant

val baseGameRootPaths = listOf("aud", "img", "cartridges", "manifest.json")

class UnpackedMod(id: EntityID<Int>) : IntEntity(id), Comparable<UnpackedMod>, ModInfo {
  companion object : IntEntityClass<UnpackedMod>(UnpackedMods)

  override var name by UnpackedMods.name
  var author by UnpackedMods.author
  override var version by UnpackedMods.version.transform({ it.toString() }, { it?.takeUnless("null"::equals)?.let(::Version) })
  var baseGameVersion by UnpackedMods.baseGameVersion
  var enabled by UnpackedMods.enabled
  var loadOrder by UnpackedMods.loadOrder
  override var metadataReadFailure by UnpackedMods.metadataReadFailure
  var loversLabId by UnpackedMods.loversLabId
  var lastUpdate by UnpackedMods.lastUpdate.transform({ it?.epochSeconds }, { it?.let(Instant.Companion::fromEpochSeconds) })

  val files by UnpackedModFile referrersOn UnpackedModFiles.mod
  val references by ModReference referrersOn ModReferences.mod
  val passages by UnpackedModPassage referrersOn UnpackedModPassages.mod
  val profiles by ModProfile via ModProfileMods

  val loversLabIdOrManual: Int? get() = loversLabId ?: Settings.manualLLIds[name]
  val isBaseGame: Boolean get() = id.value == 0

  val dependents: Set<UnpackedMod>
    get() = ModReference.find { ModReferences.otherModName.eq(name) and ModReferences.relationship.eq(ModRelationship.REQUIRED) }.map { it.mod }.toSet()
  val descendants: Set<UnpackedMod>
    get() = dependents + dependents.flatMap { it.descendants }.toSet()

  val enabledDependents: Set<UnpackedMod>
    get() = dependents.filter(UnpackedMod::enabled).toSet()
  val enabledDescendants: Set<UnpackedMod>
    get() = enabledDependents + enabledDependents.flatMap { it.enabledDescendants }.toSet()

  override val baseDirectory get() = when {
    isBaseGame -> rootDir
    else -> super.baseDirectory
  }

  fun walkFiles(block: (Path) -> Unit) {
    fileWalker.forEach(block)
  }

  val fileWalker: Sequence<Path> get() {
    val dir = baseDirectory

    return when {
      isBaseGame -> baseGameRootPaths.asSequence().flatMap { dir.resolve(it).walk() }
      else -> dir.walk()
    }
  }

  val isUpdateAvailable: Boolean
    get() {
      if (!Settings.modVersionCheck) return false
      val llId = loversLabIdOrManual ?: return false
      val localLastUpdate = lastUpdate ?: return true // no information about when we installed the mod, shouldn't be null if we have llId
      val remoteInfo = try { ModUpdateChecker.infoMap[llId] } catch (_: Exception) { null } ?: return false
      return remoteInfo.lastUpdated > localLastUpdate
    }

  val loversLabUrl: String?
    // Name doesn't actually matter as long as the id is there, but we have to have something
    get() = loversLabIdOrManual?.let { loversLabUrl(it, name) }

  override fun toString(): String = name + if (version != null) " version $version" else ""

  override fun compareTo(other: UnpackedMod): Int = sequenceOf(
    (loadOrder ?: Int.MAX_VALUE).compareTo(other.loadOrder ?: Int.MAX_VALUE),
    name.lowercase().compareTo(other.name.lowercase())
  ).firstOrNull { it != 0 } ?: 0
}

fun loversLabUrl(reference: ModReference): String? = reference.otherModLoversLabId?.let { loversLabUrl(it, reference.otherModName) }

fun loversLabUrl(id: Int, name: String) = "https://www.loverslab.com/files/file/$id-${name.kebabCase()}/"

data class ModEquivalence(val mod: UnpackedMod, val reference: ModReference) {
  val version: Version? get() = reference.versionSpec?.exactly?.let(::Version) ?: mod.version
}
fun String.equivalentTo(mod: UnpackedMod) = mod.name == this || equivalenceTo(mod) != null
fun String.equivalenceTo(mod: UnpackedMod) = mod.references.firstOrNull {
  it.relationship == ModRelationship.EQUIVALENT && it.otherModName == this
}?.let { ModEquivalence(mod, it) }

object UnpackedMods : DBTable("UNPACKED_MOD") {
  val name = varchar("MOD_NAME", STUPID_BIG).uniqueIndex()
  val author = varchar("AUTHOR", STUPID_BIG).nullable()
  val version = varchar("VERSION", STUPID_BIG).nullable()
  val baseGameVersion = json<VersionSpec>("BASE_GAME_VERSION", Json.Default).nullable()
  val enabled = bool("ENABLED")
  val loadOrder = integer("LOAD_ORDER").nullable()
  val metadataReadFailure = varchar("METADATA_READ_FAILURE", STUPID_BIG).nullable()
  val loversLabId = integer("LOVERS_LAB_FILE_ID").nullable()
  val lastUpdate = long("LAST_UPDATE").nullable()
}
