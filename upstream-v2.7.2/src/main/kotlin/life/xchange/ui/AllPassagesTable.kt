package life.xchange.ui

import life.xchange.*
import life.xchange.db.*
import life.xchange.passage.TweeDisplayPane
import org.apache.commons.text.StringEscapeUtils.unescapeHtml3
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.awt.Dimension
import java.awt.event.MouseEvent

class AllPassagesTable : FinalTable<FinalModPassage>({
  transaction {
    val aroundPassages = UnpackedModPassages.alias("around")
    val aroundMods = UnpackedMods.alias("aroundMods")

    UnpackedModPassages
      .innerJoin(UnpackedMods)
      .leftJoin(aroundPassages, additionalConstraint = {
        UnpackedModPassages.name.eq(aroundPassages[UnpackedModPassages.name]) and
            stringLiteral("around").eq(anyFrom(aroundPassages[UnpackedModPassages.tags]))
      })
      .leftJoin(aroundMods, additionalConstraint = {
        aroundPassages[UnpackedModPassages.mod].eq(aroundMods[UnpackedMods.id]) and
            aroundMods[UnpackedMods.enabled].eq(true)
      })
      .selectAll()
      .where {
        UnpackedMods.loadOrder.neq(null) and
            not(stringLiteral("around") eq anyFrom(UnpackedModPassages.tags))
      }
      .orderBy(UnpackedModPassages.name.lowerCase() to SortOrder.ASC, aroundMods[UnpackedMods.loadOrder] to SortOrder.ASC)
      .groupBy { it[UnpackedModPassages.name] }
      .map { (name, list) ->
        @Suppress("UselessCallOnCollection")
        FinalModPassage(name, list.maxBy { it[UnpackedMods.loadOrder]!! }[UnpackedMods.name],
          list.mapNotNull { it[aroundMods[UnpackedMods.name]] }.distinct())
      }
  }
}, nameColumn, providedByColumn, aroundedByColumn) {
  override val defaultExportName = "allPassages"

  init {
    onMouse(pressed = { event ->
      carefully {
        if (event.button == MouseEvent.BUTTON1) {
          when (event.clickCount) {
            2 -> selectedItem?.let {
              it as FinalModPassage
              viewPassage("${it.providedBy}: ${it.name}", it.contents)
            }
          }
        }
      }
    })
  }
}

private val tweeDisplayPanes = mutableSetOf<TweeDisplayPane>()
fun refreshTweePanes() {
  tweeDisplayPanes.filter { it.isVisible }.forEach { it.refresh() }
}

fun viewPassage(title: String, contents: String) {
  val displayPane = TweeDisplayPane(contents)
  val scroll = buildScroll(displayPane) {
    val insets = border.getBorderInsets(this)
    val width = displayPane.preferredSize.width + verticalScrollBar.preferredSize.width + insets.left + insets.right
    val height = displayPane.preferredSize.height + horizontalScrollBar.preferredSize.height + insets.top + insets.bottom

    preferredSize = Dimension(
      width.coerceAtMost(gui.preferredSize.width),
      height.coerceAtMost(gui.preferredSize.height)
    )
  }
  tweeDisplayPanes += displayPane
  EscFrame.show(title, scroll, onClose = {
    tweeDisplayPanes -= displayPane
  })
}

class AllFilesTable : FinalTable<FinalModFile>({
  transaction {
    UnpackedModFiles
      .innerJoin(UnpackedMods)
      .selectAll()
      .where {
        (UnpackedMods.loadOrder neq null) and
            (UnpackedModFiles.path notInList UnpackedModFile.specialNames)
      }
      .orderBy(UnpackedModFiles.path.lowerCase())
      .groupBy { it[UnpackedModFiles.path] }
      .map { (path, list) -> FinalModFile(path, list.maxBy { it[UnpackedMods.loadOrder]!! }[UnpackedMods.name])}
  }
}, nameColumn, providedByColumn) {
  override val defaultExportName = "allFiles"
  val fileTypeFilterer by lazy { buildFileFilterer(FinalMod::name) }
}

fun <T, M : DefinedTableModel<T>> DefinedTable<T, M>.fileFilterOptions(getName: (T) -> String): Array<String> = arrayOf(
  "All files",
  *tableModel.items.map(getName).map { name ->
    when {
      '.' in name -> "*." + name.takeLastWhile { it != '.' }
      else -> name
    }.lowercase()
  }.distinct().sorted().toTypedArray()
)
fun <T, M : DefinedTableModel<T>> DefinedTable<T, M>.buildFileFilterer(getName: (T) -> String) =
  FileFilterer(this, fileFilterOptions(getName), getName)

private const val nameColumn = "Name"
private const val providedByColumn = "Provided By"
private const val aroundedByColumn = "Arounded By"

sealed interface FinalMod {
  val name: String
  val providedBy: String
  val aroundedBy: List<String> get() = emptyList()
  val aroundedByDisplay: String get() = aroundedBy.joinToString()
}

data class FinalModFile(override val name: String, override val providedBy: String) : FinalMod

data class FinalModPassage(
  override val name: String,
  override val providedBy: String,
  override val aroundedBy: List<String>
) : FinalMod {
  val mod: UnpackedMod by lazy {
    transaction { UnpackedMod.find { UnpackedMods.name eq providedBy }.single() }
  }

  companion object {
    val UnpackedModPassage.contents get() = transaction { mod.passageContents(name) }
    fun modPassageContents(passageName: String, modName: String) = transaction {
      UnpackedMod.find { UnpackedMods.name eq modName }.singleOrNull()?.passageContents(passageName) ?: ""
    }

    fun UnpackedMod.passageContents(passageName: String): String = transaction {
      val filePath = passages.find { it.name == passageName }?.filePath ?: return@transaction ""
      val path = baseDirectory.resolve(filePath)

      val allPassages = when {
        filePath.lowercase().endsWith("html") -> path.htmlPassages.values
        else -> path.charSetSafeRead().tweePassages
      }
      unescapeHtml3(allPassages.first { it.name.value == passageName }.passageText.replace("\\t".toRegex(), " ".repeat(4)))
    }
  }

  val contents: String by lazy {
    val reversed = aroundedBy.asReversed()
    val dashes = "-".repeat(10)
    val aroundRegex = "(?<=_around)".toRegex()

    buildString {
      reversed.forEachIndexed { index, aroundMod ->
        val next = reversed.getOrNull(index + 1) ?: providedBy
        appendLine("$dashes $aroundMod $dashes")
        appendLine(modPassageContents(name, aroundMod).replace(aroundRegex, " -> $next"))
      }
      appendLine("$dashes $providedBy $dashes")
      appendLine(modPassageContents(name, providedBy))
    }
  }
}

sealed class FinalTable<T : FinalMod>(private val itemLoader: () -> List<T>, private vararg val columnNames: String) : DefinedTable<FinalMod, FinalTable<T>.FinalTableModel>() {
  inner class FinalTableModel : DefinedTableModel<FinalMod>(listOf(
    ColumnDefinition(FinalMod::name, String::class.java, nameColumn, 600),
    ColumnDefinition(FinalMod::providedBy, String::class.java, providedByColumn, 350),
    ColumnDefinition(FinalMod::aroundedByDisplay, String::class.java, aroundedByColumn, 600),
  ).filter { it.name in columnNames }) {
    override fun loadItems() = itemLoader()
  }

  override val tableModel = FinalTableModel()

  init {
    initTableStuff()
  }
}
