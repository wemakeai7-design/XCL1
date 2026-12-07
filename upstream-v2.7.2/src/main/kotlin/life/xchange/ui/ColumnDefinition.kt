package life.xchange.ui

import javax.swing.table.TableCellRenderer

data class ColumnDefinition<T, V : Comparable<V>>(
  val property: (T) -> Any?,
  val typeClass: Class<V>,
  val name: String,
  val preferredWidth: Int,
  val sorter: Comparator<V>? = null,
  val cellRenderer: TableCellRenderer? = null,
)