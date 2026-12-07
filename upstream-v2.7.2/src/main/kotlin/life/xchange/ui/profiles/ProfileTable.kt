package life.xchange.ui.profiles

import life.xchange.db.ModProfile
import life.xchange.ui.ColumnDefinition
import life.xchange.ui.DefinedEntityTableModel
import life.xchange.ui.DefinedTable
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.core.annotation.Factory
import javax.swing.ListSelectionModel

@Factory
class ProfileTable : DefinedTable<ModProfile, ProfileTable.TableModel>() {

  class TableModel : DefinedEntityTableModel<ModProfile>(listOf(
    ColumnDefinition(ModProfile::name, String::class.java, "Name", 200)
  )) {
    override fun loadItems() = transaction { ModProfile.all().sortedBy { it.name } }
  }

  override val tableModel = TableModel()

  init {
    initTableStuff()

    tableHeader = null

    selectionModel.selectionMode = ListSelectionModel.SINGLE_SELECTION
  }

  fun selectItem(profile: ModProfile, scrollToVisible: Boolean = true) {
    selectRow(convertRowIndexToModel(tableModel.items.indexOf(profile)), scrollToVisible)
  }

  fun selectRow(rowIndex: Int, scrollToVisible: Boolean = true) {
    if (tableModel.items.isNotEmpty()) {
      val i = rowIndex.coerceIn(tableModel.items.indices)
      changeSelection(i, 0, false, false)
      if (scrollToVisible) {
        scrollRectToVisible(getCellRect(i, 0, true))
      }
    }
  }

  fun refresh() {
    tableModel.refresh()
  }
}

