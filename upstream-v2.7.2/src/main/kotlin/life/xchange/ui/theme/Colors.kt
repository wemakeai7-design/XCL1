package life.xchange.ui.theme

import java.awt.Color
import javax.swing.UIManager

/**
 * Helper object to be our single point of interface with UIManager to get colors so that I don't have to remember all the keys.
 */
@Suppress("unused")
object Colors {
  val buttonForeground: Color get() = UIManager.getColor("Button.foreground")

  val labelForeground: Color get() = UIManager.getColor("Label.foreground")

  val textPaneBackground: Color get() = UIManager.getColor("TextPane.background")

  val control: Color get() = UIManager.getColor("control")
  val controlDkShadow: Color get() = UIManager.getColor("controlDkShadow")
  val controlHighlight: Color get() = UIManager.getColor("controlHighlight")
  val controlLtHighlight: Color get() = UIManager.getColor("controlLtHighlight")
  val controlShadow: Color get() = UIManager.getColor("controlShadow")
  val controlText: Color get() = UIManager.getColor("controlText")

  val info: Color get() = UIManager.getColor("info")
  val infoText: Color get() = UIManager.getColor("infoText")

  val menu: Color get() = UIManager.getColor("menu")
  val menuText: Color get() = UIManager.getColor("menuText")

  val text: Color get() = UIManager.getColor("text")
  val textHighlight: Color get() = UIManager.getColor("textHighlight")
  val textHighlightText: Color get() = UIManager.getColor("textHighlightText")
  val textInactiveText: Color get() = UIManager.getColor("textInactiveText")
  val textText: Color get() = UIManager.getColor("textText")

  val window: Color get() = UIManager.getColor("window")
  val windowBorder: Color get() = UIManager.getColor("windowBorder")
  val windowText: Color get() = UIManager.getColor("windowText")
}