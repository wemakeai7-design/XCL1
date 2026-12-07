package life.xchange.ui

import life.xchange.*
import life.xchange.compatibility.Version
import life.xchange.db.UnpackedMod
import life.xchange.export.Format
import life.xchange.server.GameServer
import life.xchange.settings.Settings
import life.xchange.ui.theme.Colors
import life.xchange.util.friendlyShort
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.core.annotation.Single
import java.awt.*
import java.awt.datatransfer.StringSelection
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.io.File
import java.net.URI
import javax.swing.*
import javax.swing.event.ChangeEvent
import javax.swing.event.ListSelectionEvent
import javax.swing.event.TableColumnModelEvent
import javax.swing.event.TableColumnModelListener
import javax.swing.table.DefaultTableCellRenderer

@Single(binds = [ModTable::class])
class ModTable(private val gameServer: GameServer) : DefinedTable<UnpackedMod, ModTable.ModTableModel>() {
  val logger by lazy { gui.consoleLogger }

  inner class ModTableModel : DefinedEntityTableModel<UnpackedMod>(
    modTableColumnDefinitions.sortedBy { def ->
      Settings.columnOrder.indexOf(def.name).takeUnless { it == -1 } ?: modTableColumnDefinitions.indexOf(def)
    }
  ) {
    override fun loadItems() = transaction { UnpackedMod.all().sorted() }

    override fun setValueAt(aValue: Any?, rowIndex: Int, columnIndex: Int) {
      if (columns[columnIndex].property == UnpackedMod::enabled) {
        transaction {
          items[rowIndex].enabled = aValue as Boolean
          refresh()
        }
      }
    }

    override fun isCellEditable(rowIndex: Int, columnIndex: Int): Boolean =
      !items[rowIndex].isBaseGame && columns[columnIndex].property == UnpackedMod::enabled && !gameServer.isRunning
  }

  override val tableModel = ModTableModel()

  fun UnpackedMod.openLoversLabUrl() {
    val url = loversLabUrl ?: return

    try {
      Desktop.getDesktop().browse(URI.create(url))
    } catch (_: Exception) {
      copyLoversLabUrl()
    }
  }

  fun UnpackedMod.copyLoversLabUrl() {
    val url = loversLabUrl ?: return

    carefully {
      Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(url), null)
      logger.info("Copied URL to clipboard: $url")
    }
  }

  init {
    initTableStuff()

    onMouse(pressed = { event ->
      carefully {
        if (event.button == MouseEvent.BUTTON1) {
          when (event.clickCount) {
            1 -> if (columnAtPoint(event.point) == columnModel.getColumnIndex("Version")) {
              getEventModelRow(event)?.openLoversLabUrl()
            }
            2 -> showInfo()
          }
        }
      }
    })

    addMouseMotionListener(object : MouseAdapter() {
      override fun mouseMoved(e: MouseEvent) {
        carefully {
          val col = columnAtPoint(e.point).takeIf { it in columnIndices }?.let { columnModel.getColumn(it) }
          when (col?.identifier) {
            "Version" -> getEventModelRow(e)?.let { mod ->
              if (mod.loversLabUrl != null) {
                cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
                componentPopupMenu = popupMenu(
                  "Open in default browser" to { mod.openLoversLabUrl() },
                  "Copy link to clipboard" to { mod.copyLoversLabUrl() }
                )
                return@carefully
              }
            }
          }
          cursor = Cursor.getDefaultCursor()
          componentPopupMenu = rightClickMenu
        }
      }
    })

    var originalIndex: Int? = null
    var newIndex: Int? = null

    tableHeader.onMouse(released = {
      val from = originalIndex
      val to = newIndex
      if (from != null && to != null) {
        val newList = Settings.columnOrder.toMutableList()

        newList.add(to, newList.removeAt(from))

        Settings.columnOrder = newList
      }
      originalIndex = null
      newIndex = null
    })

    columnModel.addColumnModelListener(object : TableColumnModelListener {
      override fun columnAdded(p0: TableColumnModelEvent?) {}
      override fun columnRemoved(p0: TableColumnModelEvent?) {}
      override fun columnMarginChanged(p0: ChangeEvent?) {}
      override fun columnSelectionChanged(p0: ListSelectionEvent?) {}

      override fun columnMoved(event: TableColumnModelEvent) {
        if (originalIndex == null) originalIndex = event.fromIndex
        newIndex = event.toIndex.takeUnless { it == originalIndex }
      }
    })

    onKey(pressed = {
      when (it.keyCode) {
        KeyEvent.VK_SPACE -> toggleEnabled()
        KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE -> delete()
        KeyEvent.VK_ENTER -> {
          it.consume()
          showInfo()
        }
      }
    })
  }

  fun showInfo() {
    if (selectedItems.isEmpty()) return

    val items = selectedItems

    transaction {
      ModProcessor.updateLoadOrders()
      loadMods()
    }

    items.forEach(::showModInfo)
  }

  var rightClickMenu: JPopupMenu? = null
    set(value) {
      field = value
      componentPopupMenu = value
    }

  private fun showModInfo(mod: UnpackedMod) {
    val pane = JTabbedPane().apply {
      addTab("Info", ModInfoDisplay(mod))
      addTab("Passages", DefinedTableFilterPanel(PassageTable(mod), "Search passages by name...", OverwrittenMod<*, *>::name, ::OverwrittenTableScroller))
      addTab("Files", DefinedTableFilterPanel(FileTable(mod), "Search files by name...", OverwrittenMod<*, *>::name, ::OverwrittenTableScroller, FileTable::fileTypeFilterer))

      addChangeListener {
        when (val selected = selectedComponent) {
          is OverwrittenTableScroller -> selected.loadTable()
          is JPanel -> selected.components.filterIsInstance<OverwrittenTableScroller>()
            .forEach(OverwrittenTableScroller::loadTable)
        }
      }

      preferredSize = Dimension(900, 400)
    }

    EscFrame.show("Mod Information - ${mod.name}", pane)
  }

  private fun toggleEnabled() {
    if (!gameServer.isRunning) {
      onSelectedMods { mods ->
        transaction {
          mods.forEach { it.enabled = !it.enabled }
          loadMods()
        }
      }
    }
  }

  private fun delete() {
    onSelectedMods(gui::removeMods)
  }

  private fun onSelectedMods(block: (List<UnpackedMod>) -> Unit) {
    selectedItems.filterNot(UnpackedMod::isBaseGame).takeUnless(List<UnpackedMod>::isEmpty)?.let(block)
  }

  fun loadMods() {
    tableModel.refresh()
  }

  override fun removeColumn(definition: ColumnDefinition<UnpackedMod, *>) {
    super.removeColumn(definition)
    Settings.columnOrder -= definition.name
  }

  override fun addColumn(definition: ColumnDefinition<UnpackedMod, *>) {
    super.addColumn(definition)
    Settings.columnOrder += definition.name
  }

  fun exportTo(file: File, format: Format) {
    logger.info("Writing $format file to ${file.absolutePath}")

    exportTo(file, format, Settings.columnOrder)

    logger.info("Done!")
  }
}

private val UnpackedMod.displayName get() = name + if (metadataReadFailure != null && Settings.showMetadataReadFailures) " {!}" else ""
data class NullableWrapper<T : Comparable<T>>(val value: T?, val stringify: (T) -> String? = { it.toString() }) : Comparable<NullableWrapper<T>> {
  override fun compareTo(other: NullableWrapper<T>): Int = when {
    value == null && other.value == null -> 0
    value == null -> 1
    other.value == null -> -1
    else -> value.compareTo(other.value)
  }

  override fun toString(): String = value?.let(stringify) ?: ""
}
private val UnpackedMod.nAuthor get() = NullableWrapper(author)
private val UnpackedMod.nVersion get() = NullableWrapper(version)
private val UnpackedMod.nLoadOrder get() = NullableWrapper(loadOrder)
private val UnpackedMod.displayLastUpdate get() = NullableWrapper(lastUpdate) { it.friendlyShort }
@Suppress("RemoveExplicitTypeArguments")
val modTableColumnDefinitions = listOf(
  ColumnDefinition(UnpackedMod::enabled, Boolean::class.javaObjectType, "Enabled", 75, { a, b -> b.compareTo(a) }),
  ColumnDefinition(UnpackedMod::displayName, String::class.java, "Mod Name", 400),
  ColumnDefinition<UnpackedMod, NullableWrapper<Version>>(UnpackedMod::nVersion, NullableWrapper(Version("")).javaClass, "Version", 100, cellRenderer = object : DefaultTableCellRenderer() {
    override fun getTableCellRendererComponent(table: JTable, value: Any?, isSelected: Boolean, hasFocus: Boolean, row: Int, column: Int): Component {
      val component = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column) as JLabel
      val mod = (table.model as ModTable.ModTableModel).items[table.convertRowIndexToModel(row)]
      val normalColor = if (isSelected) table.selectionForeground else table.foreground
      val normalBackground = if (isSelected) table.selectionBackground else table.background

      // reset colors and tooltip text
      component.foreground = normalColor
      component.background = normalBackground
      component.toolTipText = null

      if (mod.loversLabIdOrManual != null) {
        component.text = "<html><u>$value</u></html>"
        component.foreground = if (isSelected) table.selectionForeground else Colors.textHighlight

        if (mod.isUpdateAvailable) {
          component.foreground = if (isSelected) table.selectionForeground else Colors.textHighlightText
          component.background = if (isSelected) table.selectionBackground else Colors.textHighlight
          component.toolTipText = "Update available"
        }
      }

      return component
    }
  }),
  ColumnDefinition<UnpackedMod, NullableWrapper<String>>(UnpackedMod::nAuthor, NullableWrapper("").javaClass, "Author", 150),
  ColumnDefinition<UnpackedMod, NullableWrapper<String>>(UnpackedMod::displayLastUpdate, NullableWrapper("").javaClass, "Last Updated", 100),
  ColumnDefinition<UnpackedMod, NullableWrapper<Int>>(UnpackedMod::nLoadOrder, NullableWrapper(0).javaClass, "Load Order", 100),
)
