package life.xchange.ui

import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedModFile
import life.xchange.db.UnpackedModFiles
import life.xchange.db.UnpackedMods
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

class FileTable(private val mod: UnpackedMod) : OverwrittenTable<UnpackedModFile>({
  transaction {
    val otherMods = UnpackedMods.alias("otherMods")
    val otherFiles = UnpackedModFiles.alias("otherFiles")

    val others = UnpackedModFiles
      .innerJoin(otherFiles, { path }, { get(UnpackedModFiles.path) })
      .innerJoin(otherMods, { otherFiles[UnpackedModFiles.mod] }, { otherMods[UnpackedMods.id] })
      .selectAll()
      .where {
        (UnpackedModFiles.mod eq mod.id) and
            (otherMods[UnpackedMods.loadOrder] neq null) and
            (otherFiles[UnpackedModFiles.mod] neq mod.id)
      }
      .groupBy { it[UnpackedModFiles.path] }
      .mapValues { (_, list) -> list.map { UnpackedMod.wrapRow(it, otherMods) } }

    mod.files.filterNot(UnpackedModFile::isSpecial).map { file ->
      OverwrittenMod(file, file.path) { name -> others[name] ?: listOf() }
    }.sorted()
  }
}) {
  override val defaultExportName = "files"
  val fileTypeFilterer by lazy { buildFileFilterer(OverwrittenMod<*, *>::name) }

  override fun load() {
    super.load()

    fileTypeFilterer.removeAllItems()
    fileFilterOptions(OverwrittenMod<*, *>::name).forEach { fileTypeFilterer.addItem(it) }
  }
}