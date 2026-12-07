package life.xchange.ui

import life.xchange.carefully
import life.xchange.db.HasMod
import org.jetbrains.exposed.v1.dao.Entity
import javax.swing.JScrollPane

class OverwrittenTableScroller(private var table: OverwrittenTable<*>) : JScrollPane(table) {
  fun loadTable() {
    table.load()
  }
}

open class OverwrittenTable<T>(private val itemLoader: () -> List<OverwrittenMod<T, *>>) : DefinedTable<OverwrittenMod<T, *>, OverwrittenTable<T>.OverwrittenTableModel>() where T : Entity<*>, T : HasMod {
  inner class OverwrittenTableModel : DefinedEntityTableModel<OverwrittenMod<T, *>>(listOf(
    ColumnDefinition(OverwrittenMod<*, *>::overwrites, String::class.java, "Overwrites", 225),
    ColumnDefinition(OverwrittenMod<*, *>::name, String::class.java, "Name", 450),
    ColumnDefinition(OverwrittenMod<*, *>::overwrittenBy, String::class.java, "Overwritten By", 225),
  ), autoLoad = false) {
    override fun loadItems() = itemLoader()
  }

  override val tableModel = OverwrittenTableModel()
  private var isLoaded = false

  init {
    initTableStuff()
  }

  open fun load() {
    carefully {
      if (!isLoaded) tableModel.refresh()
      isLoaded = true
    }
  }
}