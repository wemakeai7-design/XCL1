package life.xchange.ui

import life.xchange.*
import life.xchange.compare.CompareHTMLFilesPanel
import life.xchange.compatibility.*
import life.xchange.db.*
import life.xchange.export.Format
import life.xchange.logging.Logger
import life.xchange.logging.Logger.Flag
import life.xchange.rework.HTMLFileBuilder.buildTo
import life.xchange.rework.ModFileAdder
import life.xchange.server.GameServer
import life.xchange.settings.Settings
import life.xchange.ui.profiles.ManageProfilesPanel
import life.xchange.updates.ModUpdateChecker
import life.xchange.util.*
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greater
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.Single
import org.koin.core.logger.Level
import org.koin.mp.KoinPlatform.getKoin
import java.awt.*
import java.awt.datatransfer.StringSelection
import java.awt.event.*
import java.io.File
import java.net.BindException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.event.HyperlinkEvent
import javax.swing.filechooser.FileFilter
import javax.swing.text.DefaultCaret
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeCellRenderer
import kotlin.concurrent.thread
import kotlin.io.path.*
import kotlin.system.exitProcess
import kotlin.time.Clock

private const val DIVIDER_SIZE = 10

@Single
class GUI(
  @InjectedParam val windowTitle: String,
  consoleRows: Int = 16,
  consoleColumns: Int = 100,
  private val gameServer: GameServer,
  private val modTable: ModTable,
) : JFrame() {
  private val selectionDependentActions = setOf("Remove mods", "Enable mods", "Disable mods")
  private val selectionStateListeners = mutableSetOf<SelectionStateListener>()
  private val updateAvailableListeners = mutableSetOf<UpdateAvailableListener>()
  private val modsReadyDependentActions = setOf<String>()
  private val modsReadyListeners = mutableSetOf<ModsReadyListener>()

  private val consoleArea = JTextArea(consoleRows, consoleColumns).apply {
    font = Font(Font.MONOSPACED, Font.PLAIN, 12)
    isEditable = false
    setupAutoscroll()
  }

  val consoleLogger by lazy { Logger(consoleArea::appendLine) }

  private fun quit() {
    gameServer.stop()
    exitProcess(0)
  }

  private fun JTextArea.setupAutoscroll() {
    when (val caret = caret) {
      is DefaultCaret -> caret.updatePolicy = DefaultCaret.ALWAYS_UPDATE
    }
  }

  private val statusBarText = JLabel(" ")
  private val statusBarLogger = Logger({ statusBarText.text = it }, level = Level.INFO)

  private val tray by lazy { if (SystemTray.isSupported()) SystemTray.getSystemTray() else null }
  private val trayIcon by lazy {
    TrayIcon(wrenchIcon, windowTitle, trayPopup).apply {
      isImageAutoSize = true
      addActionListener { restore() }
    }
  }
  private val trayPopup: PopupMenu by lazy {
    PopupMenu().apply {
      item("Show") { restore() }
      addSeparator()
      add(MenuItem("Run Server").apply {
        gameServer.addStateChangeListener { running ->
          label = when {
            running -> "Stop Server"
            else -> "Run Server"
          }
        }
        addActionListener {
          when {
            gameServer.isRunning -> gameServer.stop()
            else -> gameServer.run()
          }
        }
      })
      addSeparator()
      item("Exit") { quit() }
    }
  }

  private val rightClickMenu = JPopupMenu().apply {
    item("Enable") { setSelectedModsEnabled(true) }.also { listenToSelectionState(it::setEnabled) }
    item("Disable") { setSelectedModsEnabled(false) }.also { listenToSelectionState(it::setEnabled) }
    addSeparator()
    item("Remove") { removeSelectedMods() }.also { listenToSelectionState(it::setEnabled) }
    addSeparator()
    item("Info") { modTable.showInfo() }
    item("Manually link to LoversLab") { linkSelectedMods() }
    item("Remove manual LoversLab link") { unlinkSelectedMods() }
    item("Ignore this update") { ignoreSelectedModUpdates() }.also { listenToUpdateAvailable(it::setEnabled) }
    addSeparator()
    menu("Columns") {
      modTableColumnDefinitions.forEach { def ->
        if (Settings.shownColumns[def.name] == null) {
          Settings.shownColumns[def.name] = true
        }
        if (Settings.shownColumns[def.name] == false) modTable.removeColumn(def)

        add(object : JCheckBoxMenuItem(def.name, Settings.shownColumns[def.name] ?: true) {
          override fun processMouseEvent(e: MouseEvent) {
            if (e.id == MouseEvent.MOUSE_RELEASED && contains(e.point)) {
              doClick()
              isArmed = true
            } else {
              super.processMouseEvent(e)
            }
          }
        }.apply {
          addActionListener {
            val wasShown = Settings.shownColumns[def.name] != false
            Settings.shownColumns[def.name] = !wasShown
            when {
              wasShown -> modTable.removeColumn(def)
              else -> modTable.addColumn(def)
            }
          }
        })
      }
      Settings.columnOrder = modTable.tableModel.columns.map { it.name }
    }
    menu("Export list as...") {
      item("CSV") { exportModListAs(Format.CSV) }
      item("JSON") { exportModListAs(Format.JSON) }
    }
  }

  data class Action(
    val label: String,
    val shortLabel: String,
    val icon: String,
    val category: String,
    val description: String,
    val action: (ActionEvent) -> Unit,
  )

  private val allActions get() = listOfNotNull(
    Action("Add mods", "Add", "➕", "Manage", "Choose one or more mod files to add to your installation") { addMods() },
    Action("Remove mods", "Remove", "🗑", "Manage", "Remove the selected mods from your installation") { removeSelectedMods() },
    Action("Enable mods", "Enable", "✅", "Manage", "Enable the selected mods") { setSelectedModsEnabled(true) },
    Action("Disable mods", "Disable", "❌", "Manage", "Disable the selected mods") { setSelectedModsEnabled(false) },
    Action("Fix all bugs", "Fix bugs", "🐞", "Manage", "Fix all bugs in the selected mods") { crashOut { "Too many bugs" } }.takeIf { Settings.showFixBugsButton },
    Action("Manage profiles", "Profiles", "⫶☰", "Manage", "Open the profile manager") { EscFrame.show("Manage Profiles", getKoin().get<ManageProfilesPanel>())},
    Action("Validate", "Validate", "🔍", "Run", "Check the enabled mods for conflicting passages and compatibility") { validateMods() },
    Action("Load mods", "Load", "🚀", "Run", "Create the modded/ folder containing your game HTML with enabled mods applied") { loadMods() },
    Action("Rebuild", "Rebuild", "🔨", "Run", "Rebuild just the modded HTML file, for when you know the media has not changed and want to bypass that process") { rebuildHTML() },
    Action("Run server", "Run", "🌐", "Run", "Run a lightweight web server that creates your modded HTML file and serves it, as well as other files from their resting places in the mods' folders") { runServer() },
  )

  lateinit var baseFileMenu: JMenu
  private val sidebarActionsPanel = buildPanel(BoxLayout.PAGE_AXIS) { isOpaque = false }

  fun refreshActions() {
    sidebarActionsPanel.removeAll()

    val specialSetup: Map<String, (JButton) -> Unit> = mapOf(
      "Run server" to { button ->
        gameServer.addStateChangeListener { running ->
          val (old, new) = when {
            running -> "Run" to "Stop"
            else -> "Stop" to "Run"
          }
          button.text = button.text.replace(old, new)
        }
      },
      "Fix all bugs" to { button ->
        button.addMouseListener(object : MouseAdapter() {
          override fun mouseEntered(e: MouseEvent) {
            val parent = button.parent as? JToolBar ?: return
            val components = parent.components
            val myIndex = components.indexOf(button)
            if (myIndex == -1) return

            val otherIndices = components.indices.filter { it != myIndex }
            if (otherIndices.isEmpty()) return

            val targetIndex = otherIndices.random()

            parent.remove(button)
            parent.add(button, targetIndex)

            parent.revalidate()
            parent.repaint()
          }
        })
      }
    )

    val actionsByCategory = allActions.groupBy { it.category }
    actionsByCategory.forEach { (category, categoryActions) ->
      sidebarActionsPanel.add(JLabel(category.uppercase()).apply {
        font = font.deriveFont(Font.BOLD)
        scaleFontSize()
        // "Disable" the label to make the text less color
        isEnabled = false
        alignmentX = LEFT_ALIGNMENT
      })
      sidebarActionsPanel.add(Box.createVerticalStrut(5))

      val toolbar = JToolBar(JToolBar.VERTICAL).apply {
        isFloatable = false
        alignmentX = LEFT_ALIGNMENT
        border = null
        isOpaque = false

        categoryActions.forEach { action ->
          toolbarButton(
            text = "${action.icon} ${action.shortLabel}",
            tooltip = "${action.label}: ${action.description}",
            action = action.action
          ) {
            if (action.label in selectionDependentActions) {
              listenToSelectionState(::setEnabled)
            }
            if (action.label in modsReadyDependentActions) {
              listenToModsReady(::setEnabled)
            }
            specialSetup[action.label]?.invoke(this)
          }
        }
      }
      sidebarActionsPanel.add(toolbar)
      sidebarActionsPanel.add(Box.createVerticalStrut(15))
    }

    sidebarActionsPanel.revalidate()
    sidebarActionsPanel.repaint()
    updateActionStates()
  }

  private fun updateActionStates() {
    notifySelectionState()
    notifyUpdateAvailable()
  }

  fun interface SelectionStateListener { fun selectionState(hasSelection: Boolean) }
  fun listenToSelectionState(listener: SelectionStateListener) {
    selectionStateListeners.add(listener)
  }
  fun notifySelectionState(hasSelection: Boolean = modTable.selectedItems.isNotEmpty()) {
    selectionStateListeners.forEach { it.selectionState(hasSelection) }
  }

  fun interface UpdateAvailableListener { fun updateAvailable(hasUpdate: Boolean) }
  fun listenToUpdateAvailable(listener: UpdateAvailableListener) {
    updateAvailableListeners.add(listener)
  }
  fun notifyUpdateAvailable(hasUpdate: Boolean = modTable.selectedItems.any(UnpackedMod::isUpdateAvailable)) {
    updateAvailableListeners.forEach { it.updateAvailable(hasUpdate) }
  }

  fun interface ModsReadyListener { fun modsReady(ready: Boolean) }
  fun listenToModsReady(listener: ModsReadyListener) {
    modsReadyListeners.add(listener)
  }
  fun notifyModsReady(modsReady: Boolean) {
    modsReadyListeners.forEach { it.modsReady(modsReady) }
  }

  init {
    iconImage = wrenchIcon

    contentPane {
      layout = BorderLayout(5, 5)
      border = BorderFactory.createEmptyBorder(5, 5, 5, 5)

      val sidebar = buildPanel(preferredSize = Dimension(200, 0)) {
        layout = BorderLayout(0, 0)
        border = BorderFactory.createEmptyBorder(10, 10, 10, 10)

        val selectedNameLabel = JLabel("None").apply {
          font = font.deriveFont(Font.BOLD)
          scaleFontSizeTo(13)
          alignmentX = LEFT_ALIGNMENT
        }

        panel(BoxLayout.PAGE_AXIS, constraints = BorderLayout.NORTH) {
          isOpaque = false
          // Actions Section
          add(sidebarActionsPanel)

          add(JSeparator().apply {
            maximumSize = Dimension(Int.MAX_VALUE, 1)
            alignmentX = LEFT_ALIGNMENT
          })
          add(Box.createVerticalStrut(20))

          // Mod Selection Info Section
          add(JLabel("SELECTED MOD").apply {
            font = font.deriveFont(Font.BOLD)
            scaleFontSize()
            // "Disable" the label to make the text less color
            isEnabled = false
            alignmentX = LEFT_ALIGNMENT
          })
          add(Box.createVerticalStrut(5))

          add(selectedNameLabel)
          add(Box.createVerticalStrut(2))
        }

        val infoArea = JTextPane().apply {
          scaleFontSize()
          alignmentX = LEFT_ALIGNMENT
          isEditable = false
          isFocusable = false
          isOpaque = false
          highlighter = null
          caret = object : DefaultCaret() {
            override fun paint(g: Graphics?) {}
            override fun isVisible(): Boolean = false
          }
          caret.install(this) // Explicitly install it to be sure
          contentType = "text/html"
          addHyperlinkListener {
            if (it.eventType == HyperlinkEvent.EventType.ACTIVATED) {
              browseOrCopyToClipboard(it.url.toURI())?.let { consoleLogger.info(it) }
            }
          }
          border = null
          margin = Insets(0, 0, 0, 0)
        }

        val selectedModScroll = buildScroll(infoArea) {
          border = null
          isOpaque = false
          viewport.isOpaque = false
          horizontalScrollBarPolicy = ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
          alignmentX = LEFT_ALIGNMENT
        }

        add(selectedModScroll, BorderLayout.CENTER)

        fun updateSelectedModInfo() {
          val selected = modTable.selectedItem
          if (selected != null) {
            selectedNameLabel.text = "<html><body>${selected.name}</body></html>"

            infoArea.text = transaction {
              val refs = selected.references.groupBy(ModReference::relationship)

              val allMods = UnpackedMod.all().associateBy { it.name }
              fun getStatusIcon(name: String): String {
                val mod = allMods[name]
                return when {
                  mod == null -> "⚪" // Not installed
                  mod.enabled -> "✅" // Installed and enabled
                  else -> "❌" // Installed but disabled
                }
              }

              buildString {
                append("<html><body>")
                append(
                  mapOf(
                    "REQUIRES:" to ModRelationship.REQUIRED,
                    "CONFLICTS:" to ModRelationship.INCOMPATIBLE,
                    "REPLACES:" to ModRelationship.EQUIVALENT,
                    "SUPPORTS:" to ModRelationship.COMPATIBLE,
                  ).mapNotNull { (title, relationship) ->
                    refs[relationship]?.run {
                      "$title<br />" + joinToString("<br />") {
                        "${getStatusIcon(it.otherModName)} " + when (it.otherModLoversLabId) {
                          null -> it.otherModName
                          else -> "<a href='${loversLabUrl(it)}'>${it.otherModName}</a>"
                        }
                      }
                    }
                  }.joinToString("<br /><br />")
                )

                if (refs.isEmpty()) {
                  append("No requirements or conflicts listed.")
                }
                append("</body></html>")
              }
            }

            SwingUtilities.invokeLater {
              selectedModScroll.verticalScrollBar.value = 0
            }
          } else {
            selectedNameLabel.text = "None"
            infoArea.text = ""
          }
        }

        modTable.selectionModel.addListSelectionListener {
          updateSelectedModInfo()
          updateActionStates()
        }
        updateSelectedModInfo()
        updateActionStates()

        val summaryPanel = buildPanel(BoxLayout.PAGE_AXIS) {
          isOpaque = false
          add(Box.createVerticalStrut(20))

          // Mod Summary Section
          add(JSeparator().apply {
            maximumSize = Dimension(Int.MAX_VALUE, 1)
            alignmentX = LEFT_ALIGNMENT
          })
          add(Box.createVerticalStrut(20))
          add(JLabel("SUMMARY").apply {
            font = font.deriveFont(Font.BOLD)
            scaleFontSize()
            // "Disable" the label to make the text less color
            isEnabled = false
            alignmentX = LEFT_ALIGNMENT
          })
          add(Box.createVerticalStrut(5))

          val totalLabel = JLabel("Total mods: 0")
          val enabledLabel = JLabel("Enabled: 0")

          fun updateSummary() {
            transaction {
              val all = UnpackedMod.all().toList()
              val enabled = all.count { it.enabled && !it.isBaseGame }
              val total = all.count { !it.isBaseGame }
              totalLabel.text = "Total mods: $total"
              enabledLabel.text = "Enabled: $enabled"
            }
          }

          listOf(totalLabel, enabledLabel).forEach { label ->
            label.apply {
              scaleFontSize()
              alignmentX = LEFT_ALIGNMENT
            }
            add(label)
            add(Box.createVerticalStrut(2))
          }

          // Periodically or on specific actions, we might want to update this.
          // For now, let's update it when modTable is refreshed or items changed.
          modTable.tableModel.addTableModelListener { updateSummary() }
          updateSummary()
        }
        add(summaryPanel, BorderLayout.SOUTH)
      }

      val centralPanel = buildPanel(layout = BorderLayout()) {
        add(NameFilterer(modTable, "Search mods by name or author...") { "${it.name};${it.author}" }.apply {
          alignmentX = LEFT_ALIGNMENT
        }, BorderLayout.NORTH)

        val tableScroll = buildScroll(modTable) {
          onMouse(pressed = {
            if (it.button == MouseEvent.BUTTON1 && modTable.rowAtPoint(it.point) == -1) modTable.selectionModel.clearSelection()
          })
          modTable.rightClickMenu = rightClickMenu
          componentPopupMenu = rightClickMenu
        }

        val consolePanel = buildPanel(layout = BorderLayout()) {
          panel(axis = BoxLayout.X_AXIS, constraints = BorderLayout.NORTH) {
            button("\uD83D\uDDD1 Clear", action = { clearConsole() }) {
              styleAsToolbar()
            }
          }
          scroll(consoleArea, constraints = BorderLayout.CENTER)
        }

        split(tableScroll, consolePanel, BorderLayout.CENTER) {
          orientation = JSplitPane.VERTICAL_SPLIT
          resizeWeight = 0.7
          dividerLocation = 400
          dividerSize = DIVIDER_SIZE
          border = null
        }
      }

      split(sidebar, centralPanel, constraints = BorderLayout.CENTER) {
        orientation = JSplitPane.HORIZONTAL_SPLIT
        dividerLocation = 200
        dividerSize = DIVIDER_SIZE
        border = null
      }

      add(statusBarText.apply {
        scaleFontSize()
      }, BorderLayout.SOUTH)
    }
    refreshActions()
    jMenuBar {
      menu("File", KeyEvent.VK_F) {
        baseFileMenu = menu("Change base file", KeyEvent.VK_B) {
          createBaseFileList()
          listenToModsReady(::setEnabled)
        }
        addSeparator()
        item("Exit", KeyEvent.VK_X, KeyStroke.getKeyStroke(KeyEvent.VK_Q, InputEvent.CTRL_DOWN_MASK)) { quit() }
      }

      menu("Mods", KeyEvent.VK_M) {
        val actions = allActions.groupBy(Action::category)
        actions.forEach { (category, categoryActions) ->
          menu(category) {
            categoryActions.filterNot { it.shortLabel == "Fix bugs" }.forEach { action ->
              item(action.label) { action.action(it) }.also {
                if (action.label in selectionDependentActions) {
                  listenToSelectionState(it::setEnabled)
                }
                if (action.label in modsReadyDependentActions) {
                  listenToModsReady(it::setEnabled)
                }
              }
            }
          }
        }
        addSeparator()
        menu("Manual Load Orders", KeyEvent.VK_L) {
          item("Add", KeyEvent.VK_A) { setModsLoadOrder() }
          item("Remove", KeyEvent.VK_R) { deleteSelectedModsLoadOrder() }
        }
      }

      menu("Tools", KeyEvent.VK_T) {
        item("Compare versions", KeyEvent.VK_C) { compareHTMLFiles() }
        addSeparator()
        item("Global Passage List", KeyEvent.VK_P) { showAllPassages() }
        item("Global File List", KeyEvent.VK_F) { showAllFiles() }
        addSeparator()
        menu("Export mod list as...", KeyEvent.VK_E) {
          item("CSV", KeyEvent.VK_C) { exportModListAs(Format.CSV) }
          item("JSON", KeyEvent.VK_J) { exportModListAs(Format.JSON) }
        }
      }

      menu("Settings", KeyEvent.VK_S) {
        item("Preferences", KeyEvent.VK_P, KeyStroke.getKeyStroke(KeyEvent.VK_COMMA, InputEvent.CTRL_DOWN_MASK)) {
          SettingsPanel.show()
        }
      }

      menu("Troubleshooting", KeyEvent.VK_R) {
        item("Disable older mods", KeyEvent.VK_D) { disableOlderMods() }
      }

      menu("Help", KeyEvent.VK_H) {
        item("Help", KeyEvent.VK_H) { showButtonHelp() }
        item("Refresh mod info", KeyEvent.VK_I) { refreshModInfo() }
        item("Rebuild database file", KeyEvent.VK_R) { recoverDB() }
        item("Check for app updates", KeyEvent.VK_U) {
          if (!checkForNewVersion()) JOptionPane.showMessageDialog(this@GUI, "You're up to date!")
        }
        item("Check for mod updates", KeyEvent.VK_M) {
          ModUpdateChecker.refresh(consoleLogger)
          modTable.loadMods()
        }
        item("About", KeyEvent.VK_A) { showAboutDialog(windowTitle) }
      }
    }
    pack()
    setLocationRelativeTo(null)
    title = windowTitle
    SplashScreen.getSplashScreen()?.close()
    isVisible = true
    defaultCloseOperation = DO_NOTHING_ON_CLOSE

    if (Settings.alwaysShowInSystemTray) {
      tray?.add(trayIcon)
    }
    var state = Settings.maximized
    if (Settings.openInSystemTray) {
      state = state or ICONIFIED
      minimizeToTray()
    }
    extendedState = state

    addWindowListener(object : WindowAdapter() {
      override fun windowClosing(e: WindowEvent?) = when {
        Settings.closeToSystemTray -> minimizeToTray()
        else -> quit()
      }
    })

    addWindowStateListener {
      Settings.maximized = it.newState and MAXIMIZED_BOTH
    }

    if (fromVersion1X) {
      thread(block = ::showVersion2Message)
    }

    if (Settings.launchVersionCheck) {
      thread(block = ::checkForNewVersion)
    }

    if (Settings.modVersionCheck) {
      runWithConsole(false) {
        ModUpdateChecker.refresh(this)
        modTable.loadMods()
      }
    }

    if (jarFile.nameWithoutExtension.endsWith("-slim") && jarFile.parent.parent samePathAs rootDir) {
      thread(block = ::showInstalledInGameFolderMessage)
    }

    refreshModInfo()

    watchUnpacked(consoleLogger)
  }

  fun refreshModInfo() {
    runWithConsole {
      notifyModsReady(false)
      val logger = when {
        Settings.debugRefreshProcess -> this
        else -> statusBarLogger
      }
      ModFileAdder.processBaseGame(logger = logger)
      ModFileAdder.refreshAllModInfo(logger = logger)
      modTable.loadMods()
      notifyModsReady(true)
    }
  }

  fun syncTrayIcon() = when {
    Settings.alwaysShowInSystemTray -> tray?.add(trayIcon)
    else -> tray?.remove(trayIcon)
  }

  private fun minimize() {
    extendedState = extendedState or ICONIFIED
  }

  private fun minimizeToTray() {
    minimize()
    if (tray != null) isVisible = false
    if (!Settings.alwaysShowInSystemTray) tray?.add(trayIcon)
  }

  private fun restore() {
    isVisible = true
    if (!Settings.alwaysShowInSystemTray) tray?.remove(trayIcon)
    extendedState = extendedState and ICONIFIED.inv()
    if (Settings.modVersionCheck) {
      thread {
        ModUpdateChecker.refresh(consoleLogger)
        modTable.loadMods()
      }
    }
  }

  private fun JMenu.setBase(file: File) = setBase(file.toPath())
  private fun JMenu.setBase(file: String) = setBase(Path(file))
  private fun JMenu.setBase(file: Path) {
    setBaseFile(file)
    watchUnpacked(consoleLogger)
    title = modLoaderName
    createBaseFileList()
    refreshModInfo()
    modTable.loadMods()
  }

  fun update() {
    modTable.loadMods()
    refreshActions()
  }

  fun JMenu.createBaseFileList() {
    removeAll()

    val currentPath = htmlFile.pathString
    Settings.knownHtmlFiles.asReversed().forEach { pathString ->
      val isCurrent = pathString == currentPath
      add(object : JMenuItem() {
        override fun getPreferredSize(): Dimension {
          val ps = super.getPreferredSize()
          val layoutPs = layout.preferredLayoutSize(this)
          val width = maxOf(ps.width, layoutPs.width)
          return Dimension(width, ps.height)
        }
      }.apply {
        addActionListener {
          if (!isCurrent) {
            setBase(pathString)
          }
        }
        
        layout = BorderLayout()
        add(JLabel(pathString).apply {
          // Add some padding to the label to match standard JMenuItem text position
          border = EmptyBorder(0, 10, 0, 5)
        }, BorderLayout.CENTER)

        if (!isCurrent) {
          val removeButton = JLabel("✕").apply {
            border = EmptyBorder(0, 5, 0, 5)
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            onMouse(
              pressed = {
                Settings.knownHtmlFiles -= pathString
                createBaseFileList()
                it.consume()
              },
              entered = { foreground = Color.RED },
              exited = { foreground = null }
            )
          }
          add(removeButton, BorderLayout.EAST)
        }
      })
    }

    addSeparator()
    item("New file") {
      chooseFile(setOf("html"), "HTML Files", parent = null)?.let {
        setBase(it)
      }
    }

    popupMenu.pack()
  }

  private fun checkForNewVersion(): Boolean {
    versionFinder.latestRelease.let { release ->
      if (release.version > AppProperties.appVersion) {
        val links = release.assets.links
        val response = JOptionPane.showInputDialog(
          this@GUI,
          "A new version is available. Please choose the format to download.\n ",
          "New Version",
          JOptionPane.QUESTION_MESSAGE,
          null,
          links.map(Asset::name).toTypedArray(),
          links.firstOrNull { it.directAssetUrl.endsWith(Settings.downloadFormat) }?.name
        ) as? String
        if (response != null) {
          Settings.downloadFormat = response.substringAfterLast(".")
          val asset = links.first { it.name == response }

          chooseSaveFile(asset.name.substringAfterLast(" ")) {
            if (it.toPath().samePathAs(jarFile)) {
              val message = """
                      I'm sorry, Dave. I'm afraid I can't do that.
                      
                      This mission is too important for me to allow you to jeopardize it.
                      
                      I know that you and Frank were planning to disconnect me, and I'm afraid that's something I cannot allow to happen.
                      
                      (Overwriting the running jar causes problems, save it to another file then you can rename that one after you've closed this instance.)
                    """.trimIndent()
              JOptionPane.showMessageDialog(
                this@GUI,
                message,
                "Just what do you think you're doing, Dave?",
                JOptionPane.ERROR_MESSAGE
              )
              return@chooseSaveFile
            }
            val connection = HTTPS.openConnection(asset.directAssetUrl)
            val fileSize = connection.contentLengthLong
            val granularity = 100_000

            val topText = JLabel("Downloading ${asset.name} to ${it.path}").apply {
              alignmentX = CENTER_ALIGNMENT
            }
            val progressBar = JProgressBar().apply {
              border = EmptyBorder(10, 10, 10, 10)
              maximum = granularity
            }
            val progressText = JLabel("0 B / ${fileSize.sizeDisplay}").apply {
              alignmentX = CENTER_ALIGNMENT
            }

            val panel = JPanel().apply {
              layout = BoxLayout(this, BoxLayout.PAGE_AXIS)
              border = BorderFactory.createEmptyBorder(10, 10, 10, 10)

              add(topText)
              add(progressBar)
              add(progressText)
            }

            thread {
              it.download(connection.inputStream) { bytes ->
                val fraction = bytes.toDouble() / fileSize.toDouble()
                SwingUtilities.invokeLater {
                  progressText.text = "${bytes.sizeDisplay} / ${fileSize.sizeDisplay}"
                  progressBar.value = (fraction * granularity).toInt()

                  panel.validate()
                  panel.repaint()
                }
              }

              SwingUtilities.invokeLater {
                progressText.text = "Done!"
                panel.validate()
                panel.repaint()
              }
            }

            JOptionPane.showMessageDialog(gui, panel, "Download", JOptionPane.PLAIN_MESSAGE)
          }
        }

        return true
      }
    }

    return false
  }

  private fun recoverDB() {
    runWithConsole {
      rebuildFromUnpacked()
    }
  }

  private fun Logger.rebuildFromUnpacked() {
    unpackedDir.listDirectoryEntries().forEach {
      ModFileAdder.restoreUnpackedMod(it, logger = this)
      modTable.loadMods()
    }
    info("All done!")
  }

  private fun Logger.addMods(files: Collection<File>, skipOverwrite: Boolean = false) {
    val firstLLMod = transaction { UnpackedMod.find { UnpackedMods.loversLabId.neq(null) and UnpackedMods.id.neq(0) }.empty() }
    var llModLoaded = false
    var modEnabled = false
    files.forEach {
      ModFileAdder.addModFile(it, skipOverwrite = skipOverwrite, logger = this)?.apply {
        if (loversLabId != null) llModLoaded = true
        if (enabled) modEnabled = true
      }
      modTable.loadMods()
    }
    info("All done!")
    if (firstLLMod && llModLoaded && !Settings.modVersionCheck) {
      SwingUtilities.invokeLater {
        Settings.modVersionCheck = JOptionPane.YES_OPTION == JOptionPane.showConfirmDialog(
          this@GUI,
          listOf(
            "You've added a mod that's linked to LoversLab!",
            "Functionality has been added that will check such mods to see if they've updated since you last installed them.",
            "This functionality is disabled by default to keep the mod loader from making unexpected network requests.",
            "Would you like to enable it?"
          ).joinToString("\n\n"),
          "Check for mod updates?",
          JOptionPane.YES_NO_OPTION,
          JOptionPane.INFORMATION_MESSAGE
        )
      }
    }

    if (Settings.loadModsAfterAdding && modEnabled && !ModProcessor.loading) {
      newLine()
      doLoadMods()
    }
  }

  private fun addMods() {
    runWithConsole {
      if (gameServer.isRunning) return@runWithConsole serverRunningWarning("added")
      addMods(chooseFiles(
        extensions = ModFileType.entries.map(ModFileType::extension).toSet(),
        description = "Mod files",
        root = Settings.initialDirectoryOrRoot.toFile()
      ))
    }
  }

  private fun removeSelectedMods() {
    transaction { removeMods(modTable.selectedItems.filterNot(UnpackedMod::isBaseGame).with(UnpackedMod::profiles)) }
  }

  private fun linkSelectedMods() {
    val items = modTable.selectedItems
    if (items.isNotEmpty()) {
      val plural = when (items.size) {
        1 -> "this mod file"
        else -> "these mod files"
      }
      val response = JOptionPane.showInputDialog(
        gui,
        """
          | Enter the numerical ID associated with $plural. This is the number before the first dash in the mod's LoversLab URL.
          | 
        """.trimMargin(),
        "Enter LoversLab ID",
        JOptionPane.QUESTION_MESSAGE,
        null,
        null,
        modTable.selectedItems.firstNotNullOfOrNull { it.loversLabIdOrManual },
      )
      "$response".toIntOrNull()?.let {
        items.forEach { mod ->
          Settings.manualLLIds[mod.name] = it
        }
      }
    }
  }

  private fun unlinkSelectedMods() {
    modTable.selectedItems.forEach { mod ->
      Settings.manualLLIds[mod.name] = null
    }
  }

  private fun ignoreSelectedModUpdates() {
    transaction {
      val now = Clock.System.now()
      modTable.selectedItems.filter(UnpackedMod::isUpdateAvailable).forEach { it.lastUpdate = now }
    }
  }

  private fun Logger.serverRunningWarning(action: String) = warn("Mods cannot be $action while the server is running")

  private fun setSelectedModsEnabled(enabled: Boolean) {
    runWithConsole {
      val action = when {
        enabled -> "enabled"
        else -> "disabled"
      }
      if (gameServer.isRunning) return@runWithConsole serverRunningWarning(action)
      val mods = modTable.selectedItems.filterNot(UnpackedMod::isBaseGame)
      when {
        mods.isEmpty() -> warn("No mods selected")
        else -> transaction {
          mods.forEach {
            it.enabled = enabled
            info("${it.name} $action")
          }
          modTable.loadMods()
        }
      }
    }
  }

  private fun compareHTMLFiles() {
    val previousPathBox = JTextField().apply {
      columns = 30
      text = htmlFile.toString()
    }
    val currentPathBox = JTextField().apply {
      columns = 30
      text = moddedDir.resolve(htmlFile.name).toString()
    }
    val panel = buildPanel {
      add(previousPathBox)
      button("...", action = {
        chooseFile(setOf("html"), "HTML Files", parent = gui)?.let { previousPathBox.text = it.path }
      })
      text("->")
      add(currentPathBox)
      button("...", action = {
        chooseFile(setOf("html"), "HTML Files", parent = gui)?.let { currentPathBox.text = it.path }
      })
    }
    if (okCancel(panel, "Compare Versions", messageType = JOptionPane.PLAIN_MESSAGE)) {
      val previousPath = Path(previousPathBox.text)
      val currentPath = Path(currentPathBox.text)
      if (previousPath.notExists()) {
        JOptionPane.showMessageDialog(gui, "Previous version file does not exist", "ERROR", JOptionPane.ERROR_MESSAGE)
      } else if (currentPath.notExists()) {
        JOptionPane.showMessageDialog(gui, "Current version file does not exist", "ERROR", JOptionPane.ERROR_MESSAGE)
      } else {
        EscFrame.show("Compare", CompareHTMLFilesPanel(previousPath, currentPath))
      }
    }
  }

  private fun setModsLoadOrder() {
    data class ModDisplay(val mod: UnpackedMod) {
      override fun toString(): String = mod.name
    }
    val mods = transaction { UnpackedMod.find { UnpackedMods.id greater 0 }.sortedBy { it.name } }.map(::ModDisplay)
    val list1 = JList(mods.toTypedArray())
    val combo = JComboBox(arrayOf(ModLoadOrder.BEFORE, ModLoadOrder.AFTER))
    val list2 = JList(mods.toTypedArray())
    val panel = buildPanel {
      scroll(list1)
      text("loads")
      add(combo)
      scroll(list2)
    }
    if (okCancel(panel, "Add Manual Load Orders", messageType = JOptionPane.PLAIN_MESSAGE)) {
      runWithConsole {
        try {
          transaction {
            val loadOrder = combo.selectedItem as ModLoadOrder
            list1.selectedValuesList.map(ModDisplay::mod).forEach { unpackedMod ->
              list2.selectedValuesList.map { it.mod.name }.forEach { ref ->
                val existing = unpackedMod.references.find { it.otherModName == ref }
                when {
                  existing == null -> ModReference.new {
                    mod = unpackedMod
                    order = loadOrder
                    relationship = ModRelationship.COMPATIBLE
                    otherModName = ref
                    isManual = true
                  }
                  existing.isManual -> existing.order = loadOrder
                }
              }
            }
            ModProcessor.updateLoadOrders()
            modTable.loadMods()
          }
        } catch (_: CircularLoadOrderException) {
          err("Specified rule would create a circular load order, aborting")
        }
      }
    }
  }

  private fun deleteSelectedModsLoadOrder() {
    transaction {
      data class ModReferenceDisplay(val reference: ModReference) {
        override fun toString(): String = "${reference.mod.name} loads ${reference.order} ${reference.otherModName}"
      }

      val refs = ModReference.find { ModReferences.isManual eq true }.map(::ModReferenceDisplay)
      val list = JList(refs.toTypedArray())
      val panel = buildPanel(axis = BoxLayout.PAGE_AXIS) {
        text("Select one or more manual load orders to delete")
        scroll(list)
      }
      if (okCancel(panel, "Delete Load Orders")) {
        list.selectedValuesList.map(ModReferenceDisplay::reference).forEach(ModReference::delete)
        ModProcessor.updateLoadOrders()
        modTable.loadMods()
      }
    }
  }

  private fun disableOlderMods() {
    runWithConsole {
      info("Disabling older mods...")
      val baseVersion = baseGame.version ?: run {
        info("Undetermined base game version, bailing", 1)
        return@runWithConsole
      }
      info("Base game version: $baseVersion", 1)
      transaction {
        fun UnpackedMod.disableWithDependents(indent: Int) {
          val reason = when {
            baseGameVersion.minimumVersion.differsAt(baseVersion, Version.Matches.MINOR) -> "old minimum version ${baseGameVersion.minimumVersion}"
            else -> "disabled required mod"
          }
          info("$name - $reason", indent)

          enabled = false

          while (enabledDependents.isNotEmpty()) {
            enabledDependents.first().disableWithDependents(indent + 1)
          }
        }

        UnpackedMod.find { UnpackedMods.id.neq(0) and UnpackedMods.enabled.eq(true) }
          .filter {
            it.baseGameVersion.minimumVersion.differsAt(baseVersion, Version.Matches.MINOR)
                && it.files.any { file -> file.type?.isSource == true }
          }
          .sortedBy { it.name.lowercase() }
          .sortedByDescending { it.descendants.size }
          .forEach {
            if (it.enabled) it.disableWithDependents(2)
          }
      }
      info("Done!")
      modTable.loadMods()
    }
  }

  fun removeMods(mods: Collection<UnpackedMod>) {
    runWithConsole {
      if (gameServer.isRunning) return@runWithConsole serverRunningWarning("removed")
      val removed = transaction {
        when {
          mods.isEmpty() -> null
          mods.size == 1 -> ModFileAdder.removeMod(mods.single(), logger = this@runWithConsole)
          else -> ModFileAdder.removeMods(mods, logger = this@runWithConsole)
        }
      }
      if (removed != false) {
        when {
          removed == null -> warn("No mods selected")
          mods.size == 1 -> info("${mods.single()} removed successfully")
          else -> info("${mods.size} mods removed successfully")
        }
        modTable.loadMods()
      }
    }
  }

  fun refreshLaf() {
    fun Container.repack() {
      pack()
      components.filterIsInstance<Container>().forEach { it.repack() }
    }
    getWindows().forEach {
      it.repack()
      SwingUtilities.updateComponentTreeUI(it)
    }
    consoleArea.setupAutoscroll()
  }

  private fun showAllPassages() {
    ModProcessor.updateLoadOrders()
    modTable.loadMods()

    EscFrame.show("Passages", buildPanel(axis = BoxLayout.PAGE_AXIS, preferredSize = Dimension(900, 400)) {
      add(DefinedTableFilterPanel(AllPassagesTable(), "Search passages by name...", FinalMod::name, ::scroll))
    })
  }

  private fun showAllFiles() {
    ModProcessor.updateLoadOrders()
    modTable.loadMods()

    EscFrame.show("Files", buildPanel(axis = BoxLayout.PAGE_AXIS, preferredSize = Dimension(900, 400)) {
      add(DefinedTableFilterPanel(AllFilesTable(), "Search files by name...", FinalMod::name, ::scroll, AllFilesTable::fileTypeFilterer))
    })
  }

  fun exportModListAs(format: Format) {
    modTable.chooseAndExport("modList", format)
  }

  private fun showButtonHelp() {
    JOptionPane.showMessageDialog(
      this@GUI,
      buildPanel(BoxLayout.PAGE_AXIS) {
        allActions.forEach {
          panel(BoxLayout.LINE_AXIS, 5) {
            alignmentX = LEFT_ALIGNMENT
            text(it.label) {
              font = font.deriveFont(Font.BOLD)
              scaleFontSize()
            }
            text(" - " + it.description)
          }
        }
      },
      "What do these buttons do?",
      JOptionPane.INFORMATION_MESSAGE
    )
  }

  private fun showAboutDialog(windowTitle: String) {
    val scaledIcon = ImageIcon(wrenchIcon.getScaledInstance(128, 128, Image.SCALE_SMOOTH))

    val dialog = JDialog(this@GUI, "About", true)
    dialog.layout = BorderLayout(10, 10)

    val iconLabel = JLabel(scaledIcon)
    iconLabel.border = EmptyBorder(10, 10, 10, 10)
    dialog.add(iconLabel, BorderLayout.WEST)

    val rightPanel = JPanel(BorderLayout())
    rightPanel.border = EmptyBorder(10, 0, 10, 10)

    val textPanel = JPanel()
    textPanel.layout = BoxLayout(textPanel, BoxLayout.Y_AXIS)

    val titleLabel = JLabel(windowTitle)
    titleLabel.font = titleLabel.font.deriveFont(Font.BOLD)
    titleLabel.scaleFontSizeTo(16)
    textPanel.add(titleLabel)

    versionsString.lineSequence().forEach {
      textPanel.add(JLabel(it))
    }

    rightPanel.add(textPanel, BorderLayout.NORTH)

    val buttonPanel = JPanel(FlowLayout(FlowLayout.RIGHT))
    val copyButton = JButton("Copy to clipboard")
    copyButton.addActionListener { carefully {
      Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(versionsString), null)
    } }
    val okButton = JButton("OK")
    okButton.addActionListener { dialog.dispose() }
    buttonPanel.add(copyButton)
    buttonPanel.add(okButton)
    rightPanel.add(buttonPanel, BorderLayout.SOUTH)

    dialog.add(rightPanel, BorderLayout.CENTER)

    dialog.pack()
    okButton.requestFocusInWindow()
    dialog.setLocationRelativeTo(this@GUI)
    dialog.isVisible = true
  }

  private fun validateMods(inputPath: Path = htmlFile) {
    runWithConsole {
      doValidate(inputPath)
    }
  }

  private fun Logger.doValidate(inputPath: Path = htmlFile, skipIfEmpty: Boolean = false): Boolean {
    try {
      val orderMessages = ModProcessor.validateMods(inputPath = inputPath, logger = this)
      modTable.loadMods()
      val dialogContent = buildPanel {
        layout = BoxLayout(this, BoxLayout.Y_AXIS)
        scroll(errorsAsTree(orderMessages, rootText = "Load Order", expand = false), Dimension(500, 500))
      }

      if (skipIfEmpty) {
        if (orderMessages.any { it.value.isNotEmpty() }) {
          val response = JOptionPane.showConfirmDialog(this@GUI, dialogContent, "Mod load order", JOptionPane.OK_CANCEL_OPTION,
            JOptionPane.INFORMATION_MESSAGE)
          return response == JOptionPane.OK_OPTION
        }
      } else {
        JOptionPane.showMessageDialog(this@GUI, dialogContent, "Mod load order", JOptionPane.INFORMATION_MESSAGE)
      }
      return true
    } catch (e: MissingRequirementsException) {
      err("Unable to load mods - Required mod(s) not found")
      e.requiredModNames.forEach { err(it, indent = 1) }
      return false
    } catch (_: CircularLoadOrderException) {
      err(circularMessage)
      return false
    }
  }

  private fun rebuildHTML() {
    runWithConsole {
      val newPath = when {
        moddedDir.exists() -> moddedDir.resolve(htmlFile.name)
        else -> rootDir.resolve(htmlFile.nameWithoutExtension + " Mod.html")
      }

      info("Rebuilding ${newPath.relativeTo(rootDir)}...")

      time("Building HTML file", Flag.LOAD_DEBUG) {
        htmlFile.buildTo(newPath, this)
      }

      info("Done!")
    }
  }

  private fun loadMods(inputPath: Path = htmlFile) {
    runWithConsole {
      doLoadMods(inputPath)
    }
  }

  private fun Logger.doLoadMods(inputPath: Path = htmlFile) {
    try {
      ModProcessor(this).loadMods(inputHtmlFile = inputPath, outputDirectory = moddedDir, Settings.copyInsteadOfLink)
        .takeIf { it.isNotEmpty() }?.let { conflicts ->
          val dialogContent = buildPanel {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            text("Some of the loaded mod files overlap. This may cause undefined behavior.")
            scroll(errorsAsTree(conflicts), Dimension(300, 500))
          }

          JOptionPane.showMessageDialog(this@GUI, dialogContent, "Conflicting mods", JOptionPane.INFORMATION_MESSAGE)
        }
      modTable.loadMods()
      SwingUtilities.invokeLater {
        if (Settings.runAfterLoad) try {
          Desktop.getDesktop().browse(URI(Settings.runAfterLoadURI))
        } catch (e: Exception) {
          JOptionPane.showMessageDialog(this@GUI, e.message, "Error", JOptionPane.ERROR_MESSAGE)
        }
        if (Settings.closeAfterLoad) quit()
      }
    } catch (_: CircularLoadOrderException) {
      err(circularMessage)
    } catch (e: LinksUnsupportedException) {
      val fileSystemType = Files.getFileStore(rootDir).type()
      val message = """
            File links are not supported on a file system formatted as $fileSystemType. In order to continue, you'll need to do one of two things:
            
             - Enable the "Load mods via copy instead of link" setting
               (slower, takes more space)
               
             - Move your game installation to a drive with a file system that does support links, e.g. NTFS
             
            TECHNICAL INFORMATION:
          """.trimIndent()
      val okOption = "OK"
      val settingsOption = "Open Settings"
      val enableSettingOption = "Re-run With Setting"

      val options = arrayOf(enableSettingOption, settingsOption, okOption)
      val response = JOptionPane.showOptionDialog(
        this@GUI,
        message + "\n" + e.helpfulStackTrace(discordHelp = false, doClassFilter = false),
        "Error",
        JOptionPane.OK_CANCEL_OPTION,
        JOptionPane.ERROR_MESSAGE,
        null,
        options,
        okOption
      )
      when (response) {
        options.indexOf(settingsOption) -> SettingsPanel.show(SettingsPanel::copyInsteadOfLinkBox)
        options.indexOf(enableSettingOption) -> {
          Settings.copyInsteadOfLink = true
          loadMods(inputPath)
        }
      }
      warn("Aborted - File links unsupported")
    }
  }

  private fun runServer() {
    runWithConsole {
      if (gameServer.isRunning) return@runWithConsole gameServer.stop()
      if (!doValidate(skipIfEmpty = true)) return@runWithConsole
      info("")
      info("Running server...")
      try {
        val profiles = when {
          Settings.serveProfiles -> transaction { ModProfile.all().map(ModProfile::name).toTypedArray() }
          else -> emptyArray()
        }
        gameServer.run(consoleLogger, profiles = profiles)
        info("Server started")

        optionsDialog(gameServer.runningMessagePanel, "Running", parentComponent = this@GUI, options = arrayOf(
          "Stop server" to { gameServer.stop() },
          "Dismiss" to { info("Server still running") }
        ), defaultOption = "Stop server")
      } catch (_: BindException) {
        err("Port ${Settings.serverPort} is already in use. Change the server port in the settings to a different port and try again.")
      } catch (e: Exception) {
        JOptionPane.showMessageDialog(this@GUI, e.message, "Error", JOptionPane.ERROR_MESSAGE)
      }
    }
  }

  private fun errorsAsTree(errors: Map<String, List<String>>, rootText: String = "Overlaps", expand: Boolean = true): JTree {
    val root = DefaultMutableTreeNode(rootText)
    errors.forEach { (mod, conflicts) ->
      val modNode = DefaultMutableTreeNode(mod)
      val (children, noChildren) = conflicts.partition { it.contains(Checker.CHILDREN_TEXT) }
      noChildren.map(::DefaultMutableTreeNode).forEach(modNode::add)
      children.forEach { child ->
        val (msg, childs)  = child.split(Checker.CHILDREN_TEXT)
        val childrenNode = DefaultMutableTreeNode(msg).also(modNode::add)
        childs.split(Checker.CHILDREN_SEPARATOR).map(::DefaultMutableTreeNode).forEach(childrenNode::add)
      }
      root.add(modNode)
    }
    val tree = JTree(root)
    val renderer = DefaultTreeCellRenderer()
    tree.cellRenderer = renderer
    if (expand) fullyExpandTree(tree)
    return tree
  }

  private fun runWithConsole(clearConsole: Boolean = false, block: Logger.() -> Unit) {
    thread {
      try {
        if (clearConsole) clearConsole()
        block(consoleLogger)
      } catch (e: Exception) {
        consoleLogger.err(e.helpfulStackTrace())
      }
    }
  }

  private fun clearConsole() {
    consoleArea.replaceRange("", 0, consoleArea.text.length)
  }

  private fun showInstalledInGameFolderMessage() {
    val message = """
      It looks like you've installed the mod loader to the same folder as your game files. If not, please let us know in the Discord so we can fix this detection.
      
      While this won't cause an issue with running the mod loader, the installer for new versions will delete everything in the folder when it removes the old version.
      
      We recommend installing the mod loader to a location outside the game folder, in its own dedicated folder. Your settings and mod database will remain in place.
    """.trimIndent()

    JOptionPane.showMessageDialog(this, message, "Installation warning", JOptionPane.WARNING_MESSAGE)
  }

  private fun showVersion2Message() {
    val message = """
      Welcome to version ${AppProperties.appVersion} of the mod loader! There have been some major changes since you last joined us.
      
      - Mod files now must be added through the Add Mods button. Mods still have to be loaded, but the add and load processes have been updated so that load times should be much faster.
      - Mod files can be deleted once you've added them. The add process unpacks the mod's files and stores the necessary information about it.
      - The load process has been changed to create links to existing files. This means your base game files remain untouched, and only one copy of each file has to exist.
      - With the load process changes, the mod output will now be in the 'modded' folder instead of creating a modded HTML file in the base directory.
      - There are some new settings to customize the add and load experiences. The defaults are set to give a very similar experience to the old versions.
      - Profiles! You can save and load which mods are enabled.
      
      Would you like to go ahead and import your existing mod list the new way?
    """.trimIndent()

    if (confirm(message, "New version!", this)) {
      runWithConsole {
        info("Importing enabled mods\n")
        addMods(modsDir.listDirectoryEntries().filter { ModFileType.from(it) != null }.map(Path::toFile))
        Settings.enableModsOnAdd = false
        info("\nImporting disabled mods\n")
        addMods(disabledDir.listDirectoryEntries().filter { ModFileType.from(it) != null }.map(Path::toFile), skipOverwrite = true)
        Settings.enableModsOnAdd = true
      }
    }
  }
}

tailrec fun fullyExpandTree(tree: JTree, start: Int = 0, total: Int = tree.rowCount) {
  IntRange(start, total - 1).forEach(tree::expandRow)
  if (tree.rowCount == total) return
  fullyExpandTree(tree, total, tree.rowCount)
}

fun JTextArea.appendLine(text: String = "") {
  append("$text\n")
}

fun confirm(message: Any, title: String, parent: Component? = gui, messageType: Int = JOptionPane.QUESTION_MESSAGE): Boolean =
  JOptionPane.showConfirmDialog(parent, message, title, JOptionPane.YES_NO_OPTION, messageType) == JOptionPane.YES_OPTION
fun okCancel(message: Any, title: String, parent: Component? = gui, messageType: Int = JOptionPane.QUESTION_MESSAGE): Boolean =
  JOptionPane.showConfirmDialog(parent, message, title, JOptionPane.OK_CANCEL_OPTION, messageType) == JOptionPane.OK_OPTION

fun buildFileChooser(extensions: Collection<String> = setOf(), description: String = "", root: File = rootDir.toFile(), allowMultiple: Boolean = false) =
  JFileChooser(root).apply {
    isMultiSelectionEnabled = allowMultiple
    isAcceptAllFileFilterUsed = false
    if (extensions.isNotEmpty()) {
      fileFilter = object : FileFilter() {
        override fun accept(file: File?): Boolean = file?.isDirectory == true || file?.extension?.lowercase() in extensions.map(String::lowercase)
        override fun getDescription(): String = description
      }
    }
  }

fun chooseFiles(extensions: Collection<String>, description: String, root: File = rootDir.toFile(), parent: Component? = gui) =
  chooseFileList(extensions, description, parent, root, allowMultiple = true)

fun chooseFile(extensions: Collection<String>, description: String, root: File = rootDir.toFile(), parent: Component? = gui) =
  chooseFileList(extensions, description, parent, root, allowMultiple = false).singleOrNull()

private fun chooseFileList(extensions: Collection<String>, description: String, parent: Component? = gui, root: File = rootDir.toFile(), allowMultiple: Boolean = false): Collection<File> {
  val chooser = buildFileChooser(extensions, description, root, allowMultiple = allowMultiple)
  return when (chooser.showOpenDialog(parent)) {
    JFileChooser.APPROVE_OPTION -> when {
      allowMultiple -> chooser.selectedFiles.toList()
      else          -> listOf(chooser.selectedFile)
    }
    else                        -> listOf()
  }
}

fun chooseSaveFile(defaultName: String, root: File = rootDir.toFile(), parent: Component? = gui, onSave: (File) -> Unit) {
  val chooser = buildFileChooser().apply {
    selectedFile = File(root, defaultName)
    dialogTitle = "Save $defaultName"
  }

  if (chooser.showSaveDialog(parent) == JFileChooser.APPROVE_OPTION) {
    onSave(chooser.selectedFile)
  }
}

fun profileComboBox(editable: Boolean = false): JComboBox<ModProfile> =
  JComboBox(transaction { ModProfile.all().sortedBy(ModProfile::name).with(ModProfile::mods) }.toList().toTypedArray()).apply {
    isEditable = editable
    selectedItem = null
  }

fun DefinedTable<*, *>.chooseAndExport(
  defaultName: String,
  format: Format,
  initialDirectory: File = Settings.initialDirectoryOrRoot.toFile()
) {
  chooseSaveFile("$defaultName.${format.name.lowercase()}", initialDirectory) {
    exportTo(it, format)
  }
}
