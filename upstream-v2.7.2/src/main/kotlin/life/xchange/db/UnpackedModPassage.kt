package life.xchange.db

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass


class UnpackedModPassage(id: EntityID<Int>) : IntEntity(id), HasMod {
  companion object : IntEntityClass<UnpackedModPassage>(UnpackedModPassages)

  override var mod by UnpackedMod referencedOn UnpackedModPassages.mod
  var name by UnpackedModPassages.name
  var tags by UnpackedModPassages.tags
  var filePath by UnpackedModPassages.filePath

  override fun toString(): String = name + if (tags.isNotEmpty()) " $tags" else ""
}

object UnpackedModPassages : DBTable("UNPACKED_MOD_PASSAGE") {
  val mod = reference(name = "UNPACKED_MOD_ID", foreign = UnpackedMods, onDelete = ReferenceOption.CASCADE, onUpdate = ReferenceOption.CASCADE)
  val name = varchar("PASSAGE_NAME", STUPID_BIG).index()
  val tags = array<String>("TAGS")
  val filePath = varchar("FILE_PATH", STUPID_BIG).nullable().default(null)
}
