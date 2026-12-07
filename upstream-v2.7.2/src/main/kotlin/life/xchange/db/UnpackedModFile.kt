package life.xchange.db

import life.xchange.ModFileType
import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.dao.id.EntityID
import org.jetbrains.exposed.v1.dao.IntEntity
import org.jetbrains.exposed.v1.dao.IntEntityClass
import java.nio.file.Path

class UnpackedModFile(id: EntityID<Int>) : IntEntity(id), HasMod {
  companion object : IntEntityClass<UnpackedModFile>(UnpackedModFiles) {
    val specialNames = setOf("meta.meta", "twee.twee")
  }

  override var mod by UnpackedMod referencedOn UnpackedModFiles.mod
  var path by UnpackedModFiles.path

  val isSpecial: Boolean get() = path in specialNames
  val file: Path get() = mod.baseDirectory.resolve(path)
  val type: ModFileType? get() = ModFileType.from(file)
}

object UnpackedModFiles : DBTable("UNPACKED_MOD_FILE") {
  val mod = reference(name = "UNPACKED_MOD_ID", foreign = UnpackedMods, onDelete = ReferenceOption.CASCADE, onUpdate = ReferenceOption.CASCADE)
  val path = varchar("FILE_PATH", STUPID_BIG).index()

  init {
    uniqueIndex(mod, path)
  }
}
