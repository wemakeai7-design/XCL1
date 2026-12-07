package life.xchange.ui

import life.xchange.gui
import life.xchange.wrenchIcon
import java.awt.Component
import java.awt.GraphicsConfiguration
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import java.awt.event.WindowEvent
import java.awt.event.WindowEvent.WINDOW_CLOSING
import javax.swing.AbstractAction
import javax.swing.JFrame
import javax.swing.JTable.WHEN_IN_FOCUSED_WINDOW
import javax.swing.KeyStroke

class EscFrame(title: String = "", graphicsConfiguration: GraphicsConfiguration? = null, onClose: () -> Unit = {}) : JFrame(title, graphicsConfiguration) {
  init {
    rootPane.getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "Close")
    rootPane.actionMap.put("Close", object : AbstractAction() {
      override fun actionPerformed(p0: ActionEvent?) {
        dispatchEvent(WindowEvent(this@EscFrame, WINDOW_CLOSING))
        onClose()
      }
    })
    defaultCloseOperation = DISPOSE_ON_CLOSE
  }

  companion object {
    fun show(title: String, vararg components: Component, parent: Component? = gui, onClose: () -> Unit = {}, init: EscFrame.() -> Unit = {}) {
      EscFrame(title, onClose = onClose).apply {
        iconImage = wrenchIcon
        components.forEach(::add)
        pack()
        setLocationRelativeTo(parent)
        init()
        isVisible = true
      }
    }
  }
}