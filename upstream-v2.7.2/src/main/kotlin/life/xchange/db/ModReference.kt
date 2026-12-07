package life.xchange.db

import kotlinx.serialization.json.Json
import life.xchange.compatibility.ModLoadOrder
import life.xchange.compatibility.ModRelationship
import life.xchange.compatibility.VersionSpec
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass
import org.jetbrains.exposed.v1.json.json

class ModReference(id: EntityID<Int>) : IntEntity(id), HasMod, ManuallyCreated {
  companion object : IntEntityClass<ModReference>(ModReferences)

  override var mod by UnpackedMod referencedOn ModReferences.mod
  var otherModName by ModReferences.otherModName
  var otherModLoversLabId by ModReferences.otherModLoversLabId
  var versionSpec by ModReferences.versionSpec
  var relationship by ModReferences.relationship
  var order by ModReferences.order
  override var isManual by ModReferences.isManual

  val isCompatible get() = relationship != ModRelationship.INCOMPATIBLE
}

object ModReferences : DBTable("MOD_REFERENCE") {
  val mod = reference("MOD_ID", UnpackedMods, ReferenceOption.CASCADE, ReferenceOption.CASCADE)
  val otherModName = varchar("OTHER_MOD_NAME", STUPID_BIG)
  val otherModLoversLabId = integer("OTHER_MOD_LLID").nullable()
  val versionSpec = json<VersionSpec>("VERSION_SPEC", Json.Default).nullable()
  val relationship = enumerationByName<ModRelationship>("RELATIONSHIP", 50)
  val order = enumerationByName<ModLoadOrder>("MOD_LOAD_ORDER", 50).nullable()
  val isManual = bool("IS_MANUAL").default(false)
}
