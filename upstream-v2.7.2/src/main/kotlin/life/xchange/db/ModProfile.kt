package life.xchange.db

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass

class ModProfile(id: EntityID<Int>) : IntEntity(id) {
  companion object : IntEntityClass<ModProfile>(ModProfiles)

  var name by ModProfiles.name
  var mods by UnpackedMod via ModProfileMods

  override fun toString() = name
}

object ModProfiles : DBTable("MOD_PROFILE") {
  val name = varchar("PROFILE_NAME", STUPID_BIG).uniqueIndex()
}

object ModProfileMods : DBTable("MOD_PROFILE_MOD") {
  @Suppress("unused")
  val profile = reference("MOD_PROFILE_ID", foreign = ModProfiles, onDelete = ReferenceOption.CASCADE, onUpdate = ReferenceOption.CASCADE)
  val mod = reference("UNPACKED_MOD_ID", foreign = UnpackedMods, onDelete = ReferenceOption.CASCADE, onUpdate = ReferenceOption.CASCADE)
}
