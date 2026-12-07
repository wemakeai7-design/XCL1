package life.xchange.compare

import com.github.difflib.text.DiffRow
import com.github.difflib.text.DiffRowGenerator
import life.xchange.buildScroll
import life.xchange.split
import life.xchange.ui.DefinedTable
import life.xchange.ui.DefinedTableFilterPanel
import life.xchange.ui.DefinedTableModel
import life.xchange.ui.theme.Colors
import java.awt.Color
import java.awt.Dimension
import java.awt.Font
import javax.swing.BoxLayout
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JTextPane
import javax.swing.ListSelectionModel
import javax.swing.text.AttributeSet
import javax.swing.text.SimpleAttributeSet
import javax.swing.text.StyleConstants
import javax.swing.text.StyleContext
import javax.swing.text.StyledDocument
import javax.swing.text.TabSet
import javax.swing.text.TabStop
import kotlin.collections.component1
import kotlin.collections.component2

abstract class ComparePanel<T> : JPanel() {
  abstract val table: ComparedTable<out T, out DefinedTableModel<T>>

  fun create() {
    layout = BoxLayout(this, BoxLayout.LINE_AXIS)

    val tabs: TabSet
    val paragraphAttributeSet: AttributeSet
    val leftPane = NoWrapTextPane().apply {
      isEditable = false
      font = Font("Monospaced", font.style, font.size)
      tabs = TabSet((1..50).map { TabStop(it * getFontMetrics(font).charWidth(' ') * 2f) }.toTypedArray())
      paragraphAttributeSet =
        StyleContext.getDefaultStyleContext().addAttribute(SimpleAttributeSet.EMPTY, StyleConstants.TabSet, tabs)
      setParagraphAttributes(paragraphAttributeSet, false)
    }
    val rightPane = NoWrapTextPane().apply {
      isEditable = false
      font = leftPane.font
      setParagraphAttributes(paragraphAttributeSet, false)
    }

    fun Color.blendWith(other: Color, weight: Double = 1.0): Color {
      val w = weight + 1
      return Color(
        ((red + other.red * weight) / w).toInt(),
        ((green + other.green * weight) / w).toInt(),
        ((blue + other.blue * weight) / w).toInt(),
      )
    }

    val bg = Colors.textPaneBackground
    val red = Color.red
    val green = Color(0, 0xa0, 0)
    val removedLine = leftPane.addStyle(null, null)
    StyleConstants.setBackground(removedLine, bg.blendWith(red, 0.3))
    val removed = leftPane.addStyle(null, null)
    StyleConstants.setBackground(removed, bg.blendWith(red, 1.0))
    val addedLine = leftPane.addStyle(null, null)
    StyleConstants.setBackground(addedLine, bg.blendWith(green, 0.3))
    val added = leftPane.addStyle(null, null)
    StyleConstants.setBackground(added, bg.blendWith(green, 1.0))

    table.selectionModel.addListSelectionListener {
      if (it.valueIsAdjusting) return@addListSelectionListener

      val old = oldText(table.selectedItem)
      val new = newText(table.selectedItem)

      val rows = generator.generateDiffRows(old.lines(), new.lines())

      fun StyledDocument.append(text: String, wordStyle: AttributeSet?, lineStyle: AttributeSet?) {
        if (text.isEmpty()) return
        if (!text.contains("</?DIFF>".toRegex())) {
          insertString(length, text, lineStyle)
          return
        }

        val (a, b) = text.split("</?DIFF>".toRegex(), 2)
        insertString(length, a, lineStyle)
        append(b, lineStyle, wordStyle)
      }

      fun StyledDocument.appendLine(text: String, wordStyle: AttributeSet?, lineStyle: AttributeSet?) {
        append(text + "\n", wordStyle, lineStyle)
      }

      leftPane.text = ""
      rightPane.text = ""
      rows.forEach { row ->
        leftPane.styledDocument.appendLine(row.oldLine,removed,removedLine.takeUnless { row.tag == DiffRow.Tag.EQUAL })
        rightPane.styledDocument.appendLine(row.newLine, added, addedLine.takeUnless { row.tag == DiffRow.Tag.EQUAL })
      }
      leftPane.caretPosition = 0
      rightPane.caretPosition = 0
    }

    val leftScroll =
      buildScroll(leftPane, Dimension(600, 900), horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS)
    val rightScroll =
      buildScroll(rightPane, Dimension(600, 900), horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_ALWAYS)

    leftScroll.verticalScrollBar.addAdjustmentListener {
      if (!it.valueIsAdjusting) {
        rightScroll.verticalScrollBar.value = it.value
      }
    }
    rightScroll.verticalScrollBar.addAdjustmentListener {
      if (!it.valueIsAdjusting) {
        leftScroll.verticalScrollBar.value = it.value
      }
    }

    split(
      DefinedTableFilterPanel(table, searchPlaceholderText, ::title, { buildScroll(it, Dimension(350, 900)) }),
      split(leftScroll, rightScroll)
    )

    table.changeSelection(0, 0, false, false)
  }

  abstract fun oldText(selectedItem: T?): String
  abstract fun newText(selectedItem: T?): String
  abstract fun title(item: T): String
  abstract val searchPlaceholderText: String
}

abstract class ComparedTable<T, M : DefinedTableModel<T>> : DefinedTable<T, M>() {
  override val defaultExportName = "diff"

  init {
    setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
  }
}

open class NoWrapTextPane : JTextPane() {
  override fun getScrollableTracksViewportWidth() = ui.getPreferredSize(this).width <= parent.size.width
  override fun getPreferredSize(): Dimension = ui.getPreferredSize(this)
}

private val generator = DiffRowGenerator.create()
  .showInlineDiffs(true)
  .inlineDiffByWord(true)
  .lineNormalizer { it }
  .equalizer { s, s2 -> s == s2 }
  .decompressDeltas(true)
  .oldTag { f -> if (f) "<DIFF>" else "</DIFF>" }
  .newTag { f -> if (f) "<DIFF>" else "</DIFF>" }
  .build()