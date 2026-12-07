package life.xchange.passage

import life.xchange.compare.NoWrapTextPane
import life.xchange.settings.Settings
import java.awt.Color
import java.awt.Font
import javax.swing.text.SimpleAttributeSet
import javax.swing.text.StyleConstants

class TweeDisplayPane(private val text: String) : NoWrapTextPane() {
  val colorTheme: ColorThemes get() {
    val theme = PassageViewColorTheme.findByDisplayName(Settings.passageColorTheme)
      ?: Settings.defaultPassageColorTheme
    return theme.load()
  }

  init {
    font = Font("Monospaced", font.style, font.size)
    background = colorTheme.colors["editor.background"]?.toColor()

    loadWith(text)

    isEditable = false
  }

  fun refresh() {
    background = colorTheme.colors["editor.background"]?.toColor()
    isEditable = true
    selectAll()
    replaceSelection("")
    loadWith(text)
    isEditable = false
  }

  fun loadWith(passageText: String) {
    val theme = colorTheme
    parse(passageText) { line, result ->
      result.tokens.forEach { token ->
        val colorSettings = theme.tokenColorMap
          .filterKeys { it in token.scopes }
          .values.firstOrNull()
        val text = line.substring(token.startIndex, token.endIndex)

        when (colorSettings) {
          null -> {
            val colorString = theme.colors
              .filterKeys { it in token.scopes  }
              .values.firstOrNull() ?: theme.colors["foreground"]
            val color = colorString?.drop(1)?.toInt(16)?.let(::Color)
            appendToPane(text, color = color)
          }
          else -> appendToPane(text, colorSettings)
        }
      }
      appendToPane("\n")
    }
    select(document.length - 1, document.length)
    replaceSelection("")
    caretPosition = 0
  }

  fun appendToPane(text: String, settings: TokenColorSettings?) = appendToPane(text, settings?.foreground?.drop(1)?.toInt(16)?.let(::Color), settings?.fontStyle)
  fun appendToPane(text: String, color: Color? = null, style: String? = null) {
    val aset = SimpleAttributeSet()

    color?.let { StyleConstants.setForeground(aset, it) }

    when (style) {
      "bold" -> StyleConstants.setBold(aset, true)
      "italic" -> StyleConstants.setItalic(aset, true)
      "underline" -> StyleConstants.setUnderline(aset, true)
    }

    val len = document.length
    caretPosition = len
    setCharacterAttributes(aset, true)
    replaceSelection(text)
  }

  fun String.toColor() = Color(drop(1).toInt(16))
}