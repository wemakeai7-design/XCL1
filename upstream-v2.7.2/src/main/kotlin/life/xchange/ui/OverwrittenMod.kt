package life.xchange.ui

import life.xchange.db.HasMod
import life.xchange.db.UnpackedMod
import org.jetbrains.exposed.v1.dao.Entity

class OverwrittenMod<T, ID>(
  val entity: T,
  val name: String,
  getAllLoadedNamed: (String) -> Iterable<UnpackedMod>
) : Entity<ID>(entity.id), Comparable<OverwrittenMod<T, *>> where T : Entity<ID>, T : HasMod, ID : Comparable<ID> {
  val overwritesMods: List<UnpackedMod>
  val overwrites: String get() = overwritesMods.joinToString { it.name }
  val overwrittenByMods: List<UnpackedMod>
  val overwrittenBy: String get() = overwrittenByMods.joinToString { it.name }

  fun overwrites(mod: UnpackedMod) = mod.id in overwritesMods.map(UnpackedMod::id)
  fun overwrittenBy(mod: UnpackedMod) = mod.id in overwrittenByMods.map(UnpackedMod::id)

  init {
    val otherEntities = when {
      entity.mod.loadOrder != null -> getAllLoadedNamed(name).sortedBy { it.loadOrder }
      else -> listOf()
    }.partition { it.loadOrder!! < entity.mod.loadOrder!! }

    overwritesMods = otherEntities.first
    overwrittenByMods = otherEntities.second
  }

  override fun compareTo(other: OverwrittenMod<T, *>): Int = sequenceOf(
    overwrites.isEmpty().compareTo(other.overwrites.isEmpty()),
    overwrittenBy.isEmpty().compareTo(other.overwrittenBy.isEmpty()) * if (overwrites.isEmpty()) 1 else -1,
    name.lowercase().compareTo(other.name.lowercase())
  ).firstOrNull { it != 0 } ?: 0
}