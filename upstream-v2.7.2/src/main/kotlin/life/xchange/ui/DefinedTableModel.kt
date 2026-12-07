package life.xchange.ui

import org.jetbrains.exposed.v1.dao.Entity
import javax.swing.table.AbstractTableModel
import javax.swing.table.TableColumnModel

abstract class DefinedEntityTableModel<T : Entity<*>>(columns: List<ColumnDefinition<T, *>>, autoLoad: Boolean = true) : DefinedTableModel<T>(columns, autoLoad) {
  fun refresh() {
    val newItems = loadItems()

    val onlyUpdates = items.size == newItems.size
        && items.map { it.id }.zip(newItems.map { it.id }).all { it.first == it.second }

    items.clear()
    items.addAll(newItems)

    if (onlyUpdates) {
      // don't clear the current selection by refreshing the whole table, just update the row data
      fireTableRowsUpdated(0, items.size - 1)
    } else {
      fireTableDataChanged()
    }
  }
}

abstract class DefinedTableModel<T>(val columns: List<ColumnDefinition<T, *>>, autoLoad: Boolean = true) : AbstractTableModel() {
  val items: MutableList<T> = mutableListOf()

  abstract fun loadItems(): List<T>

  override fun getColumnName(column: Int) = columns[column].name

  override fun getColumnClass(column: Int) = columns[column].typeClass
  override fun getColumnCount() = columns.size
  override fun getRowCount() = items.size
  override fun getValueAt(row: Int, column: Int) = columns[column].property(items[row])
  fun setColumnWidths(columnModel: TableColumnModel) {
    columns.forEachIndexed { index, columnDefinition ->
      columnModel.getColumn(index).preferredWidth = columnDefinition.preferredWidth
    }
  }

  fun getRowAt(row: Int) = when (row) {
    in items.indices -> items[row]
    else -> null
  }

  init {
    if (autoLoad) this.items.addAll(this.loadItems())
  }
}