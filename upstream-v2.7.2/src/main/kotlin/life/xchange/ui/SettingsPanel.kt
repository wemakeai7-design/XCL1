package life.xchange.ui

import life.xchange.buildPanel
import life.xchange.db.ModProfile
import life.xchange.gui
import life.xchange.passage.PassageViewColorTheme
import life.xchange.reloadLaf
import life.xchange.settings.Settings
import life.xchange.text
import life.xchange.ui.theme.Colors
import life.xchange.util.capitalize
import java.awt.*
import java.awt.event.FocusEvent
import java.awt.event.FocusListener
import java.awt.event.ItemEvent
import java.awt.font.TextAttribute
import java.net.URI
import java.net.URISyntaxException
import javax.swing.*
import javax.swing.border.EmptyBorder
import javax.swing.border.TitledBorder
import kotlin.reflect.KMutableProperty0
import kotlin.reflect.KProperty1

enum class FontSize(val scale: Float) {
    SMALLER(2 / 3f),
    SMALL(5 / 6f),
    NORMAL(1f),
    LARGE(7 / 6f),
    LARGER(4 / 3f),
    ;
    val displayName: String get() = name.lowercase().capitalize()
    companion object {
        val current: FontSize get() = valueOf(Settings.fontSize.uppercase())
    }
}


class SettingsPanel private constructor(vararg highlighted: KProperty1<SettingsPanel, out JComponent>) : JPanel(BorderLayout()) {

    val JComponent.containingFrame: JFrame get() = SwingUtilities.getAncestorOfClass(JFrame::class.java, this) as JFrame

    // --- Components (Lazy Loaded) ---

    // Load Behavior
    val cleanModdedOnLoadBox by lazy {
        createSetting(Settings::cleanModdedOnLoad, "Delete modded directory before loading (Clean Load)") { selected ->
            // Logic: If we clean the directory, we can't 'keep old files', so collapse that option
            keepFilesPanel.isVisible = !selected
            containingFrame.pack()
        }
    }

    val preferHardLinksBox by lazy { createSetting(Settings::preferHardLinks, "Prefer hard links to soft links when loading") }
    val copyInsteadOfLinkBox by lazy { createSetting(Settings::copyInsteadOfLink, "Load mods via copy instead of link (Slower, fixes FS issues)") }
    val confirmUpdateModsBox by lazy { createSetting(Settings::confirmUpdateMods, "Confirm updating existing mods") }
    val deleteArchiveOnAddBox by lazy { createSetting(Settings::deleteArchiveOnAdd, "Delete origin mod file after unpacking") }
    val enableModsOnAddBox by lazy { createSetting(Settings::enableModsOnAdd, "Automatically enable new mods after adding") }
    val alwaysUpdateAllFilesBox by lazy { createSetting(Settings::alwaysExtractAllFiles, "Re-extract files that look unchanged when updating mods" )
    }
    val rememberLastAddLocationBox by lazy { createSetting(Settings::rememberLastAddLocation, "Remember directory last mod file was added from")}
    val loadModsAfterAddingBox by lazy { createSetting(Settings::loadModsAfterAdding, "Automatically load mods after adding (if one isn't already happening)") }
    val openServerToLANBox by lazy { createSetting(Settings::openServerToLAN, "Open server to local area network") }

    // View Options
    val showNewPassagesBox by lazy { createSetting(Settings::showNewPassages, "Show new passages in log") }
    val showFilesBox by lazy { createSetting(Settings::showFiles, "Show new files in log") }
    val showOverwrittenBox by lazy { createSetting(Settings::showOverwritten, "Show overwritten passages and files in log") }
    val showMetadataReadFailuresBox by lazy { createSetting(Settings::showMetadataReadFailures, "Show metadata read failures") }
    val showFixBugsButtonBox by lazy { createSetting(Settings::showFixBugsButton, "Show 'Fix bugs' button") {
        gui.refreshActions()
    } }

    // Automation
    val closeAfterLoadBox by lazy { createSetting(Settings::closeAfterLoad, "Close loader automatically after load finishes") }
    val launchVersionCheckBox by lazy { createSetting(Settings::launchVersionCheck, "Check for app updates on launch") }
    val modVersionCheckBox by lazy { createSetting(Settings::modVersionCheck, "Check for updates to mods with LoversLab info on launch") }
    val closeToSystemTrayCheckBox by lazy { createSetting(Settings::closeToSystemTray, "Close application to system tray", enabledIf = SystemTray::isSupported) { selected ->
        if (!selected && Settings.openInSystemTray) {
            openInSystemTrayCheckBox.doClick()
        }
        openInSystemTrayCheckBox.isEnabled = selected
    } }
    val alwaysShowInSystemTrayCheckBox by lazy { createSetting(Settings::alwaysShowInSystemTray, "Always show icon in system tray", enabledIf = SystemTray::isSupported) }
    val openInSystemTrayCheckBox by lazy { createSetting(Settings::openInSystemTray, "Open application in system tray", enabledIf = { SystemTray.isSupported() && Settings.closeToSystemTray }, indent = 1) }

    // Debug
    val debugLoadProcessBox by lazy { createSetting(Settings::debugLoadProcess, "Debug load process (Verbose)") }
    val debugServerProcessBox by lazy { createSetting(Settings::debugServerProcess, "Debug server process (Verbose)") }
    val showFileOperationsBox by lazy { createSetting(Settings::showFileOperations, "Show file operations details") }
    val debugRefreshProcessBox by lazy { createSetting(Settings::debugRefreshProcess, "Debug mod refresh process") }

    // Complex / Dynamic Components

    val runAfterUrlPanel by lazy {
        JPanel(BorderLayout(5, 0)).apply {
            border = BorderFactory.createEmptyBorder(5, 20, 5, 5)
            add(JLabel("URL: "), BorderLayout.WEST)
            add(moddedFileLocationBox, BorderLayout.CENTER)
            add(defaultButton, BorderLayout.EAST)
            isVisible = Settings.runAfterLoad // Initial state
        }
    }

    val runAfterLoadBox by lazy {
        createSetting(Settings::runAfterLoad, "Open modded file in browser after load") { selected ->
            // Collapsing logic: Hide the URL bar if unchecked
            runAfterUrlPanel.isVisible = selected
            containingFrame.pack()
        }
    }

    val browseOnServerStartCheckBox by lazy {
        createSetting(Settings::browseAtServerStart, "Open default browser on server start") { selected ->
            profileToBrowseToPanel.isVisible = selected && Settings.serveProfiles
            containingFrame.pack()
        }
    }
    val serveProfilesCheckBox by lazy {
        createSetting(Settings::serveProfiles, "Serve profiles as subdirectories") { selected ->
            profileToBrowseToPanel.isVisible = selected && Settings.browseAtServerStart
            containingFrame.pack()
        }
    }
    val profileToBrowseToPanel by lazy {
        JPanel(BorderLayout(5, 0)).apply {
            border = BorderFactory.createEmptyBorder(5, 20, 5, 5)
            add(JLabel("Profile to open: "), BorderLayout.WEST)
            add(profileComboBox(false).apply {
                insertItemAt(null, 0)
                selectedItem = 0.until(itemCount).map(::getItemAt).firstOrNull { it?.name == Settings.profileToBrowseTo }
                    ?: getItemAt(0)
                addItemListener { event ->
                    when (event.stateChange) {
                        ItemEvent.SELECTED -> {
                            val item = event.item as ModProfile
                            Settings.profileToBrowseTo = item.name
                        }
                        ItemEvent.DESELECTED -> Settings.profileToBrowseTo = ""
                    }
                }
            }, BorderLayout.CENTER)
            isVisible = Settings.serveProfiles && Settings.browseAtServerStart
        }
    }

    val moddedFileLocationBox by lazy {
        JTextField().apply {
            text = Settings.runAfterLoadURI
            addFocusListener(object : FocusListener {
                var lastValid = ""
                override fun focusGained(event: FocusEvent) { lastValid = text }
                override fun focusLost(event: FocusEvent) {
                    try {
                        URI(text)
                        Settings.runAfterLoadURI = text
                    } catch (_: URISyntaxException) {
                        JOptionPane.showMessageDialog(this@SettingsPanel, "Invalid URL: $text", "Error", JOptionPane.ERROR_MESSAGE)
                        text = lastValid
                    }
                }
            })
        }
    }

    val defaultButton by lazy {
        JButton("Reset to Default").apply {
            addActionListener {
                Settings.runAfterLoadURI = Settings.defaultURI
                moddedFileLocationBox.text = Settings.runAfterLoadURI
            }
        }
    }

    val keepFilesPanel by lazy {
        buildPanel(axis = BoxLayout.LINE_AXIS) {
            border = BorderFactory.createEmptyBorder(0, 24, 0, 0) // Indent to align with checkbox text
            text("Keep ")
            add(JSpinner(SpinnerNumberModel(Settings.keepOldFiles, 0, 9, 1)).apply {
                addChangeListener { Settings.keepOldFiles = value as Int }
                // Remove commas
                editor = JSpinner.NumberEditor(this, "#")
                // Prevent spinner from getting too wide
                (editor as JSpinner.DefaultEditor).textField.columns = 2
                maximumSize = Dimension(100, Int.MAX_VALUE)
            })
            text(" old modded file version(s)")

            isVisible = !Settings.cleanModdedOnLoad
        }
    }

    val serverPortPanel by lazy {
        buildPanel(axis = BoxLayout.LINE_AXIS) {
            text("Web Server Port: ")
            add(JSpinner(SpinnerNumberModel(Settings.serverPort, 1024, 65335, 1)).apply {
                addChangeListener { Settings.serverPort = value as Int }
                editor = JSpinner.NumberEditor(this, "#") // No commas
                maximumSize = Dimension(100, Int.MAX_VALUE)
            })
        }
    }

    val fontSizePanel by lazy {
        createComboPanel(
            Settings::fontSize,
            "Font size:",
            FontSize.entries.map(FontSize::displayName)
        ) {
            reloadLaf()
            gui.refreshLaf()
        }
    }

    val passageViewColorPanel by lazy {
        createComboPanel(
            Settings::passageColorTheme,
            "Passage view color theme:",
            PassageViewColorTheme.entries.map { it.displayName }
        ) {
            refreshTweePanes()
        }
    }

    val appThemePanel by lazy {
        createComboPanel(
            Settings::laf,
            "App theme:",
            UIManager.getInstalledLookAndFeels().map { it.name }
        ) {
            gui.refreshLaf()
        }
    }

/*
    val androidSdkPanel by lazy {
        buildPanel(axis = BoxLayout.LINE_AXIS) {
            val box = JTextField().apply {
                columns = 20
                text = Settings.androidSdkPath
                addFocusListener(object : FocusListener {
                    var lastValid = Settings.androidSdkPath
                    override fun focusGained(e: FocusEvent) { lastValid = text }
                    override fun focusLost(e: FocusEvent) {
                        val v = text.trim()
                        if (v.isEmpty() || java.io.File(v).isDirectory) {
                            Settings.androidSdkPath = v
                        } else {
                            JOptionPane.showMessageDialog(this@SettingsPanel, "Invalid directory", "Error", JOptionPane.ERROR_MESSAGE)
                            text = lastValid
                        }
                    }
                })
            }
            add(box)
            button("Browse...") {
                val chooser = JFileChooser().apply {
                    fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
                    isAcceptAllFileFilterUsed = false
                }
                if (chooser.showOpenDialog(this@SettingsPanel) == JFileChooser.APPROVE_OPTION) {
                    chooser.selectedFile?.takeIf { it.isDirectory }?.absolutePath?.let {
                        Settings.androidSdkPath = it
                        box.text = it
                    }
                }
            }
        }
    }
*/

    // --- Initialization & Layout ---

    init {
        // Main container that scrolls
        val mainContent = JPanel(GridBagLayout())
        mainContent.border = EmptyBorder(10, 10, 10, 10)

        // ScrollPane wrapper
        val scrollPane = JScrollPane(mainContent)
        scrollPane.border = null
        scrollPane.verticalScrollBar.unitIncrement = 16 // Increase scroll speed
        scrollPane.horizontalScrollBarPolicy = JScrollPane.HORIZONTAL_SCROLLBAR_AS_NEEDED
        add(scrollPane, BorderLayout.CENTER)

        val c = GridBagConstraints().apply {
            fill = GridBagConstraints.HORIZONTAL
            weightx = 1.0
            gridx = 0
            insets = Insets(0, 0, 10, 0) // Spacing between groups
            anchor = GridBagConstraints.NORTH
        }

        val leftColumn = JPanel(GridBagLayout())
        mainContent.add(leftColumn, c)

        val rightColumn = JPanel(GridBagLayout())
        mainContent.add(rightColumn, (c.clone() as GridBagConstraints).apply {
            gridx = 1
            insets = Insets(0, 10, 10, 0)
        })

        // Helper to add groups
        fun JPanel.addGroup(title: String, vararg components: JComponent) {
            val groupPanel = JPanel(GridBagLayout())
            groupPanel.border = BorderFactory.createTitledBorder(
                BorderFactory.createEtchedBorder(), title, TitledBorder.LEFT, TitledBorder.TOP,
                font.deriveFont(mapOf(TextAttribute.FAMILY to Font.SANS_SERIF, TextAttribute.WEIGHT to TextAttribute.WEIGHT_BOLD))
            )

            val gc = GridBagConstraints().apply {
                fill = GridBagConstraints.HORIZONTAL
                weightx = 1.0
                gridx = 0
                anchor = GridBagConstraints.WEST
                insets = Insets(2, 10, 2, 10)
            }

            components.forEach { comp ->
                groupPanel.add(comp, gc)
            }
            add(groupPanel, c)
        }

        leftColumn.addGroup("Appearance",
            appThemePanel,
            passageViewColorPanel,
            fontSizePanel,
        )

        leftColumn.addGroup("Add Behavior",
            confirmUpdateModsBox,
            deleteArchiveOnAddBox,
            enableModsOnAddBox,
            rememberLastAddLocationBox,
            alwaysUpdateAllFilesBox,
            loadModsAfterAddingBox,
        )

        leftColumn.addGroup("Load Behavior",
            cleanModdedOnLoadBox,
            keepFilesPanel, // Collapsible inside based on cleanModded
            preferHardLinksBox,
            copyInsteadOfLinkBox,
        )


        val runAfterGroup = JPanel(BorderLayout()).apply {
            add(runAfterLoadBox, BorderLayout.NORTH)
            add(runAfterUrlPanel, BorderLayout.CENTER) // Collapsible
        }

        val browseAfterGroup = JPanel(BorderLayout()).apply {
            add(browseOnServerStartCheckBox, BorderLayout.NORTH)
            add(profileToBrowseToPanel, BorderLayout.CENTER) // Collapsible
        }

        rightColumn.addGroup("Automation & Server",
            launchVersionCheckBox,
            modVersionCheckBox,
            closeAfterLoadBox,
            serverPortPanel,
            openServerToLANBox,
            serveProfilesCheckBox,
            browseAfterGroup,
            runAfterGroup,
            alwaysShowInSystemTrayCheckBox,
            closeToSystemTrayCheckBox,
            openInSystemTrayCheckBox,
        )

        leftColumn.addGroup("Log & Output",
            showNewPassagesBox,
            showOverwrittenBox,
            showFilesBox,
            showMetadataReadFailuresBox
        )

        // 4. Android
/*
        addGroup("Android Export",
            JLabel("Android SDK Location (Required for APK building):"),
            androidSdkPanel
        )
*/

        rightColumn.addGroup("Debugging (Advanced)",
            showFileOperationsBox,
            showFixBugsButtonBox,
            debugLoadProcessBox,
            debugServerProcessBox,
            debugRefreshProcessBox,
        )

        // Fill remaining vertical space so groups stay at top
        val glueConstraints = GridBagConstraints().apply {
            weighty = 1.0
            gridx = 0
            gridwidth = 2
        }
        mainContent.add(Box.createVerticalGlue(), glueConstraints)

        // Highlight requested fields
        highlighted.forEach {
            it.get(this).background = Colors.textHighlight
        }
    }

    // --- Helper Functions ---

    private fun createSetting(
        setting: KMutableProperty0<Boolean>,
        text: String,
        enabledIf: () -> Boolean = { true },
        indent: Int = 0,
        onChange: (Boolean) -> Unit = {}
    ) = JCheckBox(text).also { box ->
        box.addActionListener {
            setting.set(box.isSelected)
            onChange(box.isSelected)
        }
        box.isEnabled = enabledIf()
        box.margin = box.margin.apply { left += indent * (box.horizontalTextPosition + box.iconTextGap) }
        box.isSelected = setting.get()
    }

    private inline fun <reified T> createComboPanel(
      setting: KMutableProperty0<T>,
      text: String,
      items: List<T>,
      crossinline enabledIf: () -> Boolean = { true },
      crossinline onChange: (T) -> Unit = {}
    ) = buildPanel(axis = BoxLayout.LINE_AXIS) {
        text("$text ")
        add(JComboBox(items.toTypedArray()).apply {
            selectedItem = setting.get()
            addItemListener {
                when (it.stateChange) {
                    ItemEvent.SELECTED -> {
                        val newValue = it.item as T
                        setting.set(newValue)
                        onChange(newValue)
                    }
                }
            }
            isEnabled = enabledIf()
        })
    }

    companion object {
        fun show(vararg highlighted: KProperty1<SettingsPanel, out JComponent>) {
            EscFrame.show("Preferences", SettingsPanel(*highlighted))
        }
    }
}