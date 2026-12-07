package life.xchange.ui

import life.xchange.onValueChange
import java.awt.Dimension
import java.awt.event.ItemEvent
import javax.swing.*

class DefinedTableFilterPanel<T, M : DefinedTableModel<T>, D : DefinedTable<T, M>, S : JScrollPane>(
  table: D,
  placeholderText: String,
  getName: (T) -> String,
  scrollMaker: (D) -> S,
  getFileFilter: (D.() -> FileFilterer<T>)? = null,
) : JPanel() {
  init {
    layout = BoxLayout(this, BoxLayout.PAGE_AXIS)
    add(NameFilterer(table, placeholderText, getName))
    add(scrollMaker(table))
    getFileFilter?.let {
      add(it.invoke(table))
    }
  }
}

class NameFilterer<T>(table: DefinedTable<T, *>, placeholderText: String, private val getName: (T) -> String) : JTextField(), TableFilterer<T> {
  override fun isEmpty() = text.isEmpty()
  override fun filter(value: T) = getName(value).lowercase().contains(text.lowercase())

  init {
    table.addFilterer(this)
    onValueChange { table.filter() }

    maximumSize = Dimension(Int.MAX_VALUE, 40)
    putClientProperty("JTextField.placeholderText", placeholderText)
    putClientProperty("JTextField.showClearButton", true)
    putClientProperty("JTextField.variant", "search")
  }
}

class FileFilterer<T>(private val table: DefinedTable<T, *>, items: Array<String>, val getName: (T) -> String) : JComboBox<String>(items),
  TableFilterer<T> {
  override fun isEmpty() = selectedItem == "All files"
  override fun filter(value: T): Boolean =
    getName(value).lowercase().endsWith(selectedItem?.toString()?.replace("*", "") ?: "")

  init {
    table.addFilterer(this)
    addItemListener { if (it.stateChange == ItemEvent.SELECTED) table.filter() }
  }
}