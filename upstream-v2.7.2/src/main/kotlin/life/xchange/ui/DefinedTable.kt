package life.xchange.ui

import life.xchange.export.Format
import life.xchange.item
import life.xchange.menu
import java.awt.event.MouseEvent
import java.io.File
import javax.swing.JPopupMenu
import javax.swing.JTable
import javax.swing.RowFilter
import javax.swing.table.TableColumn
import javax.swing.table.TableRowSorter

abstract class DefinedTable<T, M : DefinedTableModel<T>> : JTable() {
  abstract val tableModel: M
  private val sorter by lazy { TableRowSorter(tableModel) }
  private val filterers = mutableSetOf<TableFilterer<T>>()
  open val defaultExportName: String = "table"

  val selectedItems: Collection<T> get() = selectedRows.map(::convertRowIndexToModel).mapNotNull(tableModel::getRowAt)
  val selectedItem: T?
    get() = if (selectedRow in tableModel.items.indices) tableModel.getRowAt(convertRowIndexToModel(selectedRow)) else null

  fun initTableStuff() {
    model = tableModel
    tableModel.setColumnWidths(columnModel)
    autoResizeMode = AUTO_RESIZE_NEXT_COLUMN
    rowSorter = sorter
    tableModel.columns.forEachIndexed { index, colDef ->
      colDef.sorter?.let { sorter.setComparator(index, it) }
      colDef.cellRenderer?.let { columnModel.getColumn(index).cellRenderer = it }
    }
    val rightClickMenu = JPopupMenu().apply {
      menu("Export as...") {
        item("CSV") { chooseAndExport(defaultExportName, Format.CSV) }
        item("JSON") { chooseAndExport(defaultExportName, Format.JSON) }
      }
    }
    componentPopupMenu = rightClickMenu
  }

  fun addFilterer(filterer: TableFilterer<T>) {
    filterers.add(filterer)
  }

  fun filter() {
    sorter.rowFilter = object : RowFilter<M, Int>() {
      override fun include(entry: Entry<out M, out Int>): Boolean {
        val row = tableModel.getRowAt(entry.identifier) ?: return false

        return filterers.all { it.isEmpty() || it.filter(row) }
      }
    }
  }

  fun filter(predicate: (T) -> Boolean) {
    sorter.rowFilter = object : RowFilter<M, Int>() {
      override fun include(entry: Entry<out M, out Int>): Boolean =
        tableModel.getRowAt(entry.identifier)?.let(predicate) ?: false
    }
  }

  open fun removeColumn(definition: ColumnDefinition<T, *>) {
    removeColumn(getColumn(definition.name))
  }

  open fun addColumn(definition: ColumnDefinition<T, *>) {
    addColumn(TableColumn(tableModel.columns.indexOf(definition), definition.preferredWidth, definition.cellRenderer, null))
  }

  val columnIndices get() = 0 until columnModel.columnCount
  val viewIndices get() = 0 until rowCount

  fun exportTo(file: File, format: Format, columnNames: List<String> = tableModel.columns.map { it.name }) {
    val items = viewIndices.mapNotNull { tableModel.getRowAt(convertRowIndexToModel(it)) }
    val formatter = format.create(tableModel.columns.sortedBy { columnNames.indexOf(it.name) })

    formatter.writeToStream(file.outputStream(), items)
  }

  fun getEventModelRow(event: MouseEvent): T? = rowAtPoint(event.point).takeIf { it in viewIndices }?.let { getModelRowAt(it) }
  fun getModelRowAt(row: Int): T? = row.takeIf { it in viewIndices }?.let { tableModel.getRowAt(convertRowIndexToModel(it)) }
}

interface TableFilterer<T> {
  fun isEmpty(): Boolean
  fun filter(value: T): Boolean
}