package life.xchange.compare

import life.xchange.*
import life.xchange.model.mod.PassageName
import life.xchange.ui.ColumnDefinition
import life.xchange.ui.DefinedTableModel
import org.apache.commons.text.StringEscapeUtils
import java.nio.file.Path


class CompareHTMLFilesPanel(previousPath: Path, currentPath: Path) : ComparePanel<PassageName>() {
  val compare by lazy {
    val previous = previousPath.htmlPassages
    val current = currentPath.htmlPassages

    current.mapNotNull { (name, passage) ->
      when (val contents = previous[name]?.contents ?: "") {
        passage.contents -> null
        else -> name to Compare(contents, passage.contents)
      }
    }.toMap() + previous.mapNotNull { (name, passage) ->
      when (current[name]) {
        null -> name to Compare(passage.contents, "")
        else -> null
      }
    }
  }

  override val table = CompareFilesTable(compare)
  override val searchPlaceholderText = "Search passages by name..."

  init {
    create()
  }

  override fun oldText(selectedItem: PassageName?) = StringEscapeUtils.unescapeHtml3(compare[selectedItem]?.old) ?: ""

  override fun newText(selectedItem: PassageName?) = StringEscapeUtils.unescapeHtml3(compare[selectedItem]?.new) ?: ""

  override fun title(item: PassageName) = item.value
}

data class Compare(val old: String, val new: String)

class CompareFilesTable(val compare: Map<PassageName, *>) : ComparedTable<PassageName, CompareFilesTable.TableModel>() {
  override val tableModel = TableModel()

  init {
    initTableStuff()
  }

  inner class TableModel :
    DefinedTableModel<PassageName>(listOf(ColumnDefinition(PassageName::value, String::class.java, "Passage", 200))) {
    override fun loadItems(): List<PassageName> = compare.keys.sortedBy { it.value }
  }
}

