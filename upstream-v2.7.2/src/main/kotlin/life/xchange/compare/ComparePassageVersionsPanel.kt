package life.xchange.compare

import life.xchange.db.UnpackedModPassage
import life.xchange.ui.ColumnDefinition
import life.xchange.ui.DefinedTableModel
import life.xchange.ui.FinalModPassage.Companion.contents
import life.xchange.ui.FinalModPassage.Companion.passageContents
import life.xchange.ui.OverwrittenMod
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

class ComparePassageVersionsPanel(
  val overwrittenMod: OverwrittenMod<UnpackedModPassage, *>,
) : ComparePanel<UnpackedModPassage>() {
  override val table = CompareModsTable(overwrittenMod)
  override val searchPlaceholderText = "Search mods by name..."

  init {
    create()
  }

  override fun oldText(selectedItem: UnpackedModPassage?) = transaction {
    val mod = selectedItem?.mod ?: return@transaction ""
    when {
      overwrittenMod.overwrites(mod) -> mod.passageContents(overwrittenMod.entity.name)
      else -> overwrittenMod.entity.contents
    }
  }

  override fun newText(selectedItem: UnpackedModPassage?) = transaction {
    val mod = selectedItem?.mod ?: return@transaction ""
    when {
      overwrittenMod.overwrittenBy(mod) -> mod.passageContents(overwrittenMod.entity.name)
      else -> overwrittenMod.entity.contents
    }
  }

  override fun title(item: UnpackedModPassage) = table.tableText(item)
}

class CompareModsTable(val overwrittenMod: OverwrittenMod<UnpackedModPassage, *>) : ComparedTable<UnpackedModPassage, CompareModsTable.TableModel>() {
  override val tableModel = TableModel()

  init {
    initTableStuff()
  }

  fun tableText(passage: UnpackedModPassage) = transaction {
    when {
      overwrittenMod.overwrites(passage.mod) -> "OVERWRITES ${passage.mod.name}"
      overwrittenMod.overwrittenBy(passage.mod) -> "OVERWRITTEN BY ${passage.mod.name}"
      else -> passage.mod.name
    }
  }

  inner class TableModel :
    DefinedTableModel<UnpackedModPassage>(listOf(ColumnDefinition(::tableText, String::class.java, "Mod", 200))) {
    override fun loadItems(): List<UnpackedModPassage> = transaction {
      overwrittenMod.overwritesMods.map { mod ->
        mod.passages.first { it.name == overwrittenMod.entity.name }
      } + overwrittenMod.overwrittenByMods.map { mod ->
        mod.passages.first { it.name == overwrittenMod.entity.name }
      }
    }
  }
}