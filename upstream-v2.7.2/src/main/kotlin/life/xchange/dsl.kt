package life.xchange

import life.xchange.logging.printLnLogger
import life.xchange.ui.theme.Colors
import java.awt.*
import java.awt.event.*
import java.lang.ref.WeakReference
import javax.swing.*
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import kotlin.reflect.KMutableProperty0

fun Container.button(text: String, constraints: Any? = null, action: (ActionEvent) -> Unit = {}, init: JButton.() -> Unit = {}): JButton = JButton(text).also {
  init(it)
  it.addActionListener(action)
  add(it, constraints)
}

fun JButton.styleAsToolbar() {
  putClientProperty("JButton.buttonType", "toolBarButton")
}

fun JToolBar.toolbarButton(
  text: String,
  tooltip: String? = null,
  foregroundColor: Color? = Colors.buttonForeground,
  constraints: Any? = null,
  action: (ActionEvent) -> Unit = {},
  init: JButton.() -> Unit = {}
) = button(text, constraints, action) {

  scaleFontSizeTo(14)
  foreground = foregroundColor
  margin = Insets(5, 5, 5, 5)
  horizontalAlignment = SwingConstants.LEFT
  maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
  tooltip?.let { toolTipText = it }
  init()
}

val componentScaleMap = mutableMapOf<WeakReference<Component>, Double>()

fun Component.scaleFontSizeTo(point: Int) = scaleFontSize(point/12.0)
fun Component.scaleFontSize(scale: Double = 1.0) {
  componentScaleMap[WeakReference(this)] = scale
  componentScaleMap.keys.filter { it.get() == null }.takeIf { it.isNotEmpty() }?.let {
    it.forEach(componentScaleMap::remove)
    printLnLogger.debug("Removed ${it.size} stale component references")
  }
}

fun Container.toolbar(
  name: String? = null,
  orientation: Int = JToolBar.VERTICAL,
  constraints: Any? = null,
  init: JToolBar.() -> Unit = {}
) = JToolBar(name, orientation).also {
  init(it)
  add(it, constraints)
}

fun JFrame.jMenuBar(init: JMenuBar.() -> Unit) = JMenuBar().also {
  init(it)
  jMenuBar = it
}

fun popupMenu(vararg actions: Pair<String, (ActionEvent) -> Unit>, init: JPopupMenu.() -> Unit = {}) = JPopupMenu().also {
  actions.forEach { (name, action) ->
    when (name) {
      "" -> it.addSeparator()
      else -> it.item(name, action = action)
    }
  }
  init(it)
}

fun Container.menu(text: String, mnemonic: Int? = null, init: JMenu.() -> Unit = {}) = JMenu(text).also {
  mnemonic?.let { m -> it.mnemonic = m }
  init(it)
  add(it)
}

fun Container.item(text: String, mnemonic: Int? = null, accelerator: KeyStroke? = null, action: (ActionEvent) -> Unit = {}) = JMenuItem(text).also {
  mnemonic?.let { m -> it.mnemonic = m }
  accelerator?.let { a -> it.accelerator = a }
  it.addActionListener(action)
  add(it)
}

fun PopupMenu.item(text: String, action: (ActionEvent) -> Unit = {}) = MenuItem(text).also {
  it.addActionListener(action)
  add(it)
}

fun <T> JMenu.radioButtonGroup(items: Iterable<T>, nameOf: (T) -> String, selected: () -> String, action: ButtonGroup.(T) -> Unit) {
  val buttonGroup = ButtonGroup()
  items.forEach { item ->
    add(JRadioButtonMenuItem(nameOf(item)).apply {
      addActionListener {
        buttonGroup.action(item)
      }
      buttonGroup.add(this)
      if (selected() == nameOf(item)) {
        buttonGroup.setSelected(model, true)
      }
    })
  }
}

fun JFrame.contentPane(axis: Int? = null, borderSize: Int? = null, preferredSize: Dimension? = null, layout: LayoutManager? = null, init: JPanel.() -> Unit = {}) = buildPanel(axis, borderSize, preferredSize, layout, init).also {
  contentPane = it
}

fun buildPanel(axis: Int? = null, borderSize: Int? = null, preferredSize: Dimension? = null, layout: LayoutManager? = null, init: JPanel.() -> Unit = {}) = JPanel().also {
  it.layout = when {
    layout != null -> layout
    axis != null -> BoxLayout(it, axis)
    else -> FlowLayout()
  }
  if (preferredSize != null) it.preferredSize = preferredSize
  if (borderSize != null) it.border = BorderFactory.createEmptyBorder(borderSize, borderSize, borderSize, borderSize)

  init(it)
}

fun Container.panel(
  axis: Int? = null,
  borderSize: Int? = null,
  constraints: Any? = null,
  layout: LayoutManager? = null,
  init: JPanel.() -> Unit = {}
) = buildPanel(axis, borderSize, layout = layout) {
  init()
  this@panel.add(this, constraints)
}

fun buildScroll(view: Component, preferredSize: Dimension? = null, verticalScrollBarPolicy: Int? = null, horizontalScrollBarPolicy: Int? = null,  init: JScrollPane.() -> Unit = {}) = JScrollPane(view).also {
  if (preferredSize != null) it.preferredSize = preferredSize
  if (verticalScrollBarPolicy != null) it.verticalScrollBarPolicy = verticalScrollBarPolicy
  if (horizontalScrollBarPolicy != null) it.horizontalScrollBarPolicy = horizontalScrollBarPolicy

  init(it)
}

fun Container.scroll(
  view: Component,
  preferredSize: Dimension? = null,
  verticalScrollBarPolicy: Int? = null,
  horizontalScrollBarPolicy: Int? = null,
  constraints: Any? = null,
  init: JScrollPane.() -> Unit = {}
) = buildScroll(view, preferredSize, verticalScrollBarPolicy, horizontalScrollBarPolicy) {
  init()
  this@scroll.add(this, constraints)
}

fun buildSplit(left: Component, right: Component, init: JSplitPane.() -> Unit = {}) = JSplitPane().also {
  it.leftComponent = left
  it.rightComponent = right

  init(it)
}

fun Container.split(left: Component, right: Component, constraints: Any? = null,init: JSplitPane.() -> Unit = {}) = buildSplit(left, right) {
  init()
  this@split.add(this, constraints)
}

fun Container.text(text: String, init: JLabel.() -> Unit = {}) = JLabel(text).also {
  init(it)
  add(it)
}

fun JMenu.setting(setting: KMutableProperty0<Boolean>, text: String, onSave: (Boolean) -> Unit = {}) = JCheckBoxMenuItem(text).also { box ->
  box.addActionListener {
    setting.set(box.state)
    onSave(box.state)
  }
  box.state = setting.get()
  add(box)
}

fun Component.onMouse(released: (MouseEvent) -> Unit = {}, pressed: (MouseEvent) -> Unit = {}, entered: (MouseEvent) -> Unit = {}, exited: (MouseEvent) -> Unit = {}) {
  addMouseListener(object : MouseAdapter() {
    override fun mousePressed(e: MouseEvent) { pressed(e) }
    override fun mouseReleased(e: MouseEvent) { released(e) }
    override fun mouseEntered(e: MouseEvent) { entered(e) }
    override fun mouseExited(e: MouseEvent) { exited(e) }
  })
}

fun Component.onKey(pressed: (KeyEvent) -> Unit) {
  addKeyListener(object : KeyAdapter() {
    override fun keyPressed(e: KeyEvent) { pressed(e) }
  })
}

fun JTextField.onValueChange(timeoutMs: Int = 500, action: (String) -> Unit) {
  document.addDocumentListener(object : DocumentListener {
    val timer: Timer = Timer(timeoutMs) { action(document.getText(0, document.length)) }.apply { isRepeats = false }
    fun doAction() = when {
      timer.isRunning -> timer.restart()
      else -> timer.start()
    }

    override fun insertUpdate(e: DocumentEvent) { doAction() }
    override fun removeUpdate(e: DocumentEvent) { doAction() }
    override fun changedUpdate(e: DocumentEvent) { doAction() }
  })
}