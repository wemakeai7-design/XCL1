package life.xchange.ui

import life.xchange.compare.ComparePassageVersionsPanel
import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedModPassage
import life.xchange.db.UnpackedModPassages
import life.xchange.db.UnpackedMods
import life.xchange.onMouse
import life.xchange.ui.FinalModPassage.Companion.contents
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.awt.event.MouseEvent

class PassageTable(private val mod: UnpackedMod) : OverwrittenTable<UnpackedModPassage>({
  transaction {
    val otherMods = UnpackedMods.alias("otherMods")
    val otherPassages = UnpackedModPassages.alias("otherPassages")

    val others = UnpackedModPassages
      .innerJoin(otherPassages, { name }, { get(UnpackedModPassages.name) })
      .innerJoin(otherMods, { otherPassages[UnpackedModPassages.mod] }, { otherMods[UnpackedMods.id] })
      .selectAll()
      .where {
        (UnpackedModPassages.mod eq mod.id) and
            (otherMods[UnpackedMods.loadOrder] neq null) and
            (otherPassages[UnpackedModPassages.mod] neq mod.id) and
            not(stringLiteral("around") eq anyFrom(otherPassages[UnpackedModPassages.tags]))
      }
      .groupBy { it[UnpackedModPassages.name] }
      .mapValues { (_, list) -> list.map { UnpackedMod.wrapRow(it, otherMods) } }

    mod.passages.map { passage ->
      OverwrittenMod(passage, passage.toString()) { name ->
        when {
          "around" in passage.tags -> null
          else -> others[name]
        } ?: listOf()
      }
    }.sorted()
  }
}) {
  override val defaultExportName = "passages"

  init {
    onMouse(pressed = { event ->
      try {
        if (event.button == MouseEvent.BUTTON1) {
          when (event.clickCount) {
            2 -> selectedItem?.let {
              onRowDoubleClick(it)
            }
          }
        }
      } catch (e: Exception) {
        e.printStackTrace()
      }
    })
  }

  fun onRowDoubleClick(item: OverwrittenMod<UnpackedModPassage, *>) {
    transaction {
      val entity = item.entity
      val title = "${entity.mod.name}: ${entity.name}"
      when {
        item.overwritesMods.isEmpty() && item.overwrittenByMods.isEmpty() -> viewPassage(title, entity.contents)
        else -> EscFrame.show(
          title,
          ComparePassageVersionsPanel(item)
        )
      }
    }
  }
}