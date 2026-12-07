package life.xchange.tui

import com.googlecode.lanterna.TerminalSize
import com.googlecode.lanterna.TextColor
import com.googlecode.lanterna.graphics.TextGraphics
import com.googlecode.lanterna.input.KeyType
import com.googlecode.lanterna.screen.Screen
import com.googlecode.lanterna.screen.TerminalScreen
import com.googlecode.lanterna.terminal.DefaultTerminalFactory
import com.googlecode.lanterna.terminal.Terminal
import life.xchange.*
import life.xchange.compatibility.CircularLoadOrderException
import life.xchange.db.ModProfile
import life.xchange.db.ModProfiles
import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedMods
import life.xchange.logging.Logger
import life.xchange.rework.ModFileAdder
import life.xchange.settings.Settings
import life.xchange.util.versionFinder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread


/**
 * Enum representing the active pane in the TUI.
 */
enum class Pane {
    TOP, BOTTOM
}

/**
 * Creates a log function that captures log messages for display in the TUI.
 * @param screen The terminal screen.
 * @param statusMessage The status message to display.
 * @param duration The duration to display the output for (in milliseconds).
 * @param onComplete A function to call when the display is complete.
 * @return A function that can be used for logging.
 */
private fun createTuiLogger(
    screen: Screen,
    statusMessage: String,
    duration: Long = 5000,
    onComplete: () -> Unit
): (String) -> Unit {
    val logBuffer = StringBuilder()
    var timerStarted = false
    var displayActive = false

    return { message ->
        if (message.isNotBlank()) {
            logBuffer.appendLine(message)
        }

        if (displayActive) {
            updateLogDisplay(screen, logBuffer.toString(), statusMessage)
        }

        if (!displayActive) {
            displayActive = true
            timerStarted = true

            displayOutput(screen, logBuffer.toString(), statusMessage, duration) {
                displayActive = false
                timerStarted = false
                onComplete()
            }
        } else {
            TimerManager.startNewTimer(duration) {
                displayActive = false
                timerStarted = false
                onComplete()
            }
        }
    }
}

/**
 * Singleton object that manages timing operations for UI components.
 * Ensures only one timer is active at any given time by canceling previous
 * timers when a new one is started.
 */
private object TimerManager {
    @Volatile
    private var currentTimer: Thread? = null

    /**
     * Starts a new timer that executes the provided callback after the specified duration.
     * Automatically cancels any previously running timer.
     *
     * @param duration The time in milliseconds to wait before executing the callback
     * @param onComplete The callback function to execute when the timer completes
     */
    fun startNewTimer(duration: Long, onComplete: () -> Unit) {
        currentTimer?.interrupt()

        currentTimer = thread {
            try {
                Thread.sleep(duration)
                onComplete()
            } catch (e: InterruptedException) {
                // Do Nothing
            }
        }
    }
}


/**
 * Displays output in the TUI.
 * @param screen The terminal screen.
 * @param output The output to display.
 * @param statusMessage The status message to display.
 * @param duration The duration to display the output for (in milliseconds).
 * @param onComplete A function to call when the display is complete.
 */
private fun displayOutput(
    screen: Screen,
    output: String,
    statusMessage: String,
    duration: Long = 3000,
    onComplete: () -> Unit
) {
    updateLogDisplay(screen, output, statusMessage)

    TimerManager.startNewTimer(duration, onComplete)
}

/**
 * Updates the log display in the TUI without starting a new timer.
 * @param screen The terminal screen.
 * @param output The output to display.
 * @param statusMessage The status message to display.
 */
private fun updateLogDisplay(
    screen: Screen,
    output: String,
    statusMessage: String
) {
    val outputLines = output.lines()

    val tg = screen.newTextGraphics()
    val terminalSize = screen.terminalSize

    screen.clear()

    tg.foregroundColor = TextColor.ANSI.CYAN
    tg.putString(1, 0, "Output")
    tg.putString(1, 1, "=".repeat(terminalSize.columns - 2))

    val maxLines = terminalSize.rows - 4
    val displayLines = if (outputLines.size > maxLines) {
        outputLines.takeLast(maxLines)
    } else {
        outputLines
    }

    tg.foregroundColor = TextColor.ANSI.WHITE
    displayLines.forEachIndexed { index, line ->
        tg.putString(1, index + 2, line.take(terminalSize.columns - 2))
    }

    tg.foregroundColor = TextColor.ANSI.YELLOW
    tg.putString(0, terminalSize.rows - 1, statusMessage.take(terminalSize.columns))

    screen.refresh()
}

/**
 * Truncate text to fit within a maximum length, adding ellipsis if needed.
 * @param text The text to truncate.
 * @param maxLength The maximum length of the text.
 * @return The truncated text.
 */
private fun truncateText(text: String, maxLength: Int): String {
    return if (text.length > maxLength) {
        text.substring(0, maxLength - 3) + "..."
    } else {
        text
    }
}

/**
 * Display a mod in the TUI.
 * @param tg The text graphics to draw with.
 * @param mod The mod to display.
 * @param y The y-coordinate to draw at.
 * @param prefix The prefix to use for the order column.
 * @param terminalSize The size of the terminal.
 */
private fun displayMod(
    tg: TextGraphics,
    mod: UnpackedMod,
    y: Int,
    prefix: String,
    terminalSize: TerminalSize
) {
    val orderText = "$prefix ${mod.loadOrder ?: "N/A"}"
    tg.putString(1, y, orderText)

    val nameText = mod.name
    val maxNameLength = terminalSize.columns - 20
    val truncatedName = truncateText(nameText, maxNameLength)
    tg.putString(10, y, truncatedName)

    val statusText = if (mod.enabled) "Enabled" else "Disabled"
    val originalColor = tg.foregroundColor
    tg.foregroundColor = if (mod.enabled) TextColor.ANSI.GREEN else TextColor.ANSI.RED
    tg.putString(terminalSize.columns - 10, y, statusText)
    tg.foregroundColor = originalColor
}

/**
 * Draw the top pane of the TUI.
 */
private fun drawTopPane(
    tg: TextGraphics,
    terminalSize: TerminalSize,
    paneHeight: Int,
    mods: List<UnpackedMod>,
    selectedIndex: Int,
    offset: Int,
    isActive: Boolean,
    normalColor: TextColor,
    selectedColor: TextColor,
    pickedColor: TextColor,
    pickedModIndex: Int?,
    profileListActive: Boolean,
    profiles: List<ModProfile>,
    selectedProfileIndex: Int,
    profileListOffset: Int
) {
    tg.foregroundColor = TextColor.ANSI.CYAN
    if (profileListActive) {
        tg.putString(1, 0, "Profiles")
        tg.putString(1, 1, "=".repeat(terminalSize.columns - 2))

        val visibleProfiles = paneHeight - 4
        val endDisplayIndex = (profileListOffset + visibleProfiles).coerceAtMost(profiles.size)

        if (profiles.isEmpty()) {
            tg.foregroundColor = normalColor
            tg.putString(1, 3, "No profiles found")
        } else {
            for (i in profileListOffset until endDisplayIndex) {
                val y = i - profileListOffset + 3
                val profile = profiles[i]

                val prefix = if (i == selectedProfileIndex && isActive) ">" else " "

                val displayText = "$prefix ${profile.name}"

                tg.foregroundColor = if (i == selectedProfileIndex && isActive) selectedColor else normalColor

                val maxLength = terminalSize.columns - 2
                val truncatedText = if (displayText.length > maxLength) {
                    displayText.substring(0, maxLength - 3) + "..."
                } else {
                    displayText
                }

                tg.putString(1, y, truncatedText)
            }
        }
    } else {
        tg.putString(1, 0, "Mods")
        tg.putString(1, 1, "=".repeat(terminalSize.columns - 2))

        tg.foregroundColor = TextColor.ANSI.YELLOW
        tg.putString(1, 2, "Order")
        tg.putString(10, 2, "Name")
        tg.putString(terminalSize.columns - 10, 2, "Status")

        val visibleMods = paneHeight - 4
        val endDisplayIndex = (offset + visibleMods).coerceAtMost(mods.size)

        val pickedMod = if (pickedModIndex != null && pickedModIndex < mods.size) mods[pickedModIndex] else null

        for (i in offset until endDisplayIndex) {
            val y = i - offset + 3

            if (i == pickedModIndex) {
                continue
            }

            val mod = mods[i]

            val prefix = if (i == selectedIndex && isActive) ">" else " "

            tg.foregroundColor = if (i == selectedIndex && isActive) selectedColor else normalColor

            displayMod(tg, mod, y, prefix, terminalSize)
        }

        if (pickedMod != null && selectedIndex >= offset && selectedIndex < endDisplayIndex) {
            val y = selectedIndex - offset + 3

            tg.foregroundColor = pickedColor

            displayMod(tg, pickedMod, y, ">", terminalSize)
        }
    }
}

/**
 * Draw the bottom pane of the TUI.
 */
private fun drawBottomPane(
    tg: TextGraphics,
    terminalSize: TerminalSize,
    topPaneHeight: Int,
    menuOptions: List<String>,
    selectedIndex: Int,
    isActive: Boolean,
    normalColor: TextColor,
    selectedColor: TextColor
) {
    val menuItemWidth = terminalSize.columns / menuOptions.size

    for (i in menuOptions.indices) {
        val x = i * menuItemWidth
        val y = topPaneHeight + 1

        tg.foregroundColor = if (i == selectedIndex && isActive) selectedColor else normalColor

        val text = menuOptions[i]
        val padding = (menuItemWidth - text.length) / 2
        val displayText = " ".repeat(padding) + text + " ".repeat(padding)

        val truncatedText = truncateText(displayText, menuItemWidth)

        tg.putString(x, y, truncatedText)
    }
}

/**
 * Generic function to perform an operation with TUI logging.
 * @param screen The terminal screen.
 * @param statusMessage The status message to display.
 * @param onComplete A function to call when the operation is complete.
 */
private fun withTuiLogging(
    screen: Screen,
    statusMessage: String,
    onComplete: () -> Unit,
    block: Logger.() -> Unit
) {
    val logBuffer = StringBuilder()
    val allLogs = java.util.Collections.synchronizedList(mutableListOf<String>())
    var displayActive = false
    val lock = Any()

    val logger: (String) -> Unit = { message ->
        synchronized(lock) {
            if (message.isNotBlank()) {
                allLogs.add(message)
                logBuffer.appendLine(message)

                if (displayActive) {
                    updateLogDisplay(screen, logBuffer.toString(), statusMessage)
                } else {
                    displayActive = true
                    displayOutput(screen, logBuffer.toString(), statusMessage, 0) {}
                }
            }
        }
    }

    thread {
        try {
            Logger(logger).block()

            Thread.sleep(500)

            synchronized(lock) {
                displayOutput(screen, logBuffer.toString(), statusMessage, 5000) {
                    onComplete()
                }
            }
        } catch (e: Exception) {
            synchronized(lock) {
                logBuffer.appendLine("Error: ${e.message}")
                displayOutput(screen, logBuffer.toString(), statusMessage, 5000) {
                    onComplete()
                }
            }
        }
    }
}

/**
 * Load mods with TUI logging.
 * @param screen The terminal screen.
 * @param copyFiles Whether to copy files instead of using symbolic links.
 * @param cleanModded Whether to clean the modded directory before loading.
 * @param onComplete A function to call when the operation is complete.
 */
private fun loadModsWithTuiLogging(
    screen: Screen,
    copyFiles: Boolean,
    cleanModded: Boolean,
    onComplete: () -> Unit
) {
    Settings.copyInsteadOfLink = copyFiles
    Settings.cleanModdedOnLoad = cleanModded

    withTuiLogging(screen, "Mods loaded successfully", onComplete) {
        val conflicts = ModProcessor(this).loadMods(
            inputHtmlFile = htmlFile,
            outputDirectory = moddedDir,
            copyFiles = copyFiles
        )

        if (conflicts.isNotEmpty()) {
            newLine()
            warn("Warning: Some of the loaded mod files overlap. This may cause undefined behavior.")
            conflicts.forEach { (mod, conflictList) ->
                if (conflictList.isNotEmpty()) {
                    warn("$mod:")
                    conflictList.forEach { warn(it, 1) }
                }
            }
        }

        newLine()
        info("Mods loaded successfully to $moddedDir")
    }
}

/**
 * Check for updates to the mod loader with TUI logging.
 * @param screen The terminal screen.
 * @param onComplete A function to call when the operation is complete.
 */
private fun checkForUpdatesWithTuiLogging(
    screen: Screen,
    onComplete: () -> Unit
) {
    withTuiLogging(screen, "Update check completed", onComplete) {
        info("Checking for updates...")

        val release = versionFinder.getLatestReleaseWithLogging(this)

        if (release.version > AppProperties.appVersion) {
            info("A new version is available: ${release.version}")
            info("Current version: ${AppProperties.appVersion}")
            info("You can download the new version from: https://gitgud.io/xchange-life/mod-loader/-/releases")
            info("---------------------------------------")
            info("Press Down to return to the main menu.")
        } else {
            info("You're running the latest version: ${AppProperties.appVersion}")
            info("---------------------------------------")
            info("Press Down to return to the main menu.")
        }
    }
}

/**
 * Sort mod load order automatically with TUI logging.
 * @param screen The terminal screen.
 * @param onComplete A function to call when the operation is complete.
 */
private fun sortModLoadOrderWithTuiLogging(
    screen: Screen,
    onComplete: () -> Unit
) {
    withTuiLogging(screen, "Mods sorted successfully", onComplete) {
        info("Sorting mod load order...")

        transaction {
            ModProcessor.updateLoadOrders()
            info("Mod load order sorted successfully")
        }
    }
}

/**
 * Validate mod load order with TUI logging.
 * @param screen The terminal screen.
 * @param onComplete A function to call when the operation is complete.
 */
private fun validateModLoadOrderWithTuiLogging(
    screen: Screen,
    onComplete: () -> Unit
) {
    withTuiLogging(screen, "Validation completed", onComplete) {
        info("Validating mod load order...")

        val orderMessages = ModProcessor.validateMods(htmlFile, logger = this)
        if (orderMessages.values.all { it.isEmpty() }) {
            info("No conflicts found in mod load order")
        } else {
            newLine()
            warn("Conflicts found:")
            orderMessages.forEach { (modName, conflicts) ->
                if (conflicts.isNotEmpty()) {
                    warn("$modName:")
                    conflicts.forEach { warn("  $it") }
                }
            }
        }
    }
}

/**
 * Save a profile with TUI logging.
 * @param screen The terminal screen.
 * @param profileName The name of the profile to save.
 * @param overwrite Whether to overwrite an existing profile with the same name.
 * @param onComplete A function to call when the operation is complete.
 */
private fun saveProfileWithTuiLogging(
    screen: Screen,
    profileName: String,
    overwrite: Boolean,
    onComplete: () -> Unit
) {
    withTuiLogging(screen, "Profile saved successfully", onComplete) {
        transaction {
            val existingProfile = ModProfile.find { ModProfiles.name eq profileName }.singleOrNull()

            if (existingProfile != null && !overwrite) {
                err("Error: Profile '$profileName' already exists and overwrite is not allowed")
                return@transaction
            }

            val profile = if (existingProfile == null) {
                info("Saving new profile '$profileName'")
                ModProfile.new { name = profileName }
            } else {
                info("Updating existing profile '$profileName'")
                existingProfile
            }

            profile.mods = UnpackedMod.find { UnpackedMods.enabled eq true }
            info("Profile '$profileName' saved successfully")
        }
    }
}

/**
 * Delete a profile with TUI logging.
 * @param screen The terminal screen.
 * @param profileName The name of the profile to delete.
 * @param onComplete A function to call when the operation is complete.
 */
private fun deleteProfileWithTuiLogging(
    screen: Screen,
    profileName: String,
    onComplete: () -> Unit
) {
    withTuiLogging(screen, "Profile deleted successfully", onComplete) {
        transaction {
            val profile = ModProfile.find { ModProfiles.name eq profileName }.singleOrNull()
            if (profile == null) {
                err("Error: Profile not found: $profileName")
                return@transaction
            }

            profile.delete()
            info("Profile '$profileName' deleted successfully")
        }
    }
}

/**
 * Shows a file browser dialog and returns the selected file path.
 * @param screen The terminal screen.
 * @param startDirectory The directory to start browsing from.
 * @param fileFilter Optional filter for which files to display.
 * @return The selected file path, or null if the user cancelled.
 */
private fun showFileBrowser(
    screen: Screen,
    startDirectory: String = System.getProperty("user.home"),
    fileFilter: (File) -> Boolean
): String? {
    var currentDirectory = File(startDirectory)
    var selectedIndex = 0
    var files = listFiles(currentDirectory, fileFilter)


    while (true) {
        screen.clear()
        val tg = screen.newTextGraphics()
        val terminalSize = screen.terminalSize

        tg.foregroundColor = TextColor.ANSI.CYAN
        tg.putString(1, 0, "Select a mod file to add")
        tg.putString(1, 1, "Current directory: ${currentDirectory.absolutePath}")
        tg.putString(1, 2, "=".repeat(terminalSize.columns - 2))

        val maxVisibleFiles = terminalSize.rows - 7

        val startIndex = if (selectedIndex >= maxVisibleFiles) selectedIndex - maxVisibleFiles + 1 else 0
        val endIndex = minOf(startIndex + maxVisibleFiles, files.size)
        val displayFiles = files.subList(startIndex, endIndex)

        displayFiles.forEachIndexed { index, file ->
            val actualIndex = startIndex + index
            val isSelected = actualIndex == selectedIndex
            val fileType = when {
                file.isDirectory -> "[DIR]"
                else -> "[FILE]"
            }

            tg.foregroundColor = if (isSelected) TextColor.ANSI.BLACK else TextColor.ANSI.WHITE
            tg.backgroundColor = if (isSelected) TextColor.ANSI.YELLOW else TextColor.ANSI.DEFAULT

            val displayName = "  $fileType ${file.name}".take(terminalSize.columns - 2)
            tg.putString(1, index + 3, displayName)

            tg.backgroundColor = TextColor.ANSI.DEFAULT
        }

        tg.foregroundColor = TextColor.ANSI.YELLOW
        tg.putString(1, terminalSize.rows - 3, "Up/Down: Navigate | Enter: Select | P: Parent Directory | ESC: Cancel")

        screen.refresh()

        val keyStroke = screen.readInput()
        when (keyStroke.keyType) {
            KeyType.ArrowUp -> {
                if (selectedIndex > 0) selectedIndex--
            }

            KeyType.ArrowDown -> {
                if (selectedIndex < files.size - 1) selectedIndex++
            }

            KeyType.Enter -> {
                if (files.isNotEmpty()) {
                    val selectedFile = files[selectedIndex]
                    if (selectedFile.isDirectory) {
                        currentDirectory = selectedFile
                        files = listFiles(currentDirectory, fileFilter)
                        selectedIndex = 0
                    } else {
                        return selectedFile.absolutePath
                    }
                }
            }

            KeyType.Character -> {
                if (keyStroke.character == 'p' || keyStroke.character == 'P') {
                    currentDirectory.parent?.let {
                        currentDirectory = File(it)
                        files = listFiles(currentDirectory, fileFilter)
                        selectedIndex = 0
                    }
                }
            }

            KeyType.Escape -> {
                return null
            }

            else -> { /* Ignore other keys */
            }
        }
    }
}

/**
 * Lists files in a directory, applying a filter.
 */
private fun listFiles(directory: File, fileFilter: (File) -> Boolean): List<File> {
    val files = directory.listFiles()?.filter(fileFilter)?.sortedWith(
        compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
    ) ?: emptyList()

    return files
}

/**
 * Add a mod file with TUI logging.
 * @param screen The terminal screen.
 * @param startDirectory The directory to start browsing from.
 * @param onComplete A function to call when the operation is complete.
 * @param updateStatus A function to update the status message.
 */
private fun addModWithTuiLogging(
  screen: Screen,
  startDirectory: String = Settings.initialDirectoryOrRoot.toString(),
  onComplete: () -> Unit,
  updateStatus: (String) -> Unit
) {
    val modPath = showFileBrowser(
        screen = screen,
        startDirectory = startDirectory,
        fileFilter = { file -> ModFileType.entries.map(ModFileType::extension).any { file.name.endsWith(it, true) } || file.isDirectory }
    )

    if (modPath == null) {
        updateStatus("Add mod cancelled")
        onComplete()
        return
    }

    val file = File(modPath)
    if (!file.exists()) {
        val logger = createTuiLogger(
            screen = screen,
            statusMessage = "Error",
            onComplete = onComplete
        )
        logger("Error: File does not exist: $modPath")
        updateStatus("Error: File does not exist: $modPath")
        return
    }

    withTuiLogging(screen, "Mod added successfully", onComplete) {
        val mod = ModFileAdder.addModFile(file, logger = this)
        if (mod != null) {
            info("Mod ${mod.name} added successfully")
            updateStatus("Mod ${mod.name} added successfully")
            info("---------------------------------------")
            info("Press Down to return to the main menu.")
        }
    }
}

/**
 * Remove a mod with TUI logging.
 * @param screen The terminal screen.
 * @param modName The name of the mod to remove.
 * @param onComplete A function to call when the operation is complete.
 */
private fun removeModWithTuiLogging(
    screen: Screen,
    modName: String,
    onComplete: () -> Unit
) {
    withTuiLogging(screen, "Mod removed successfully", onComplete) {
        transaction {
            val mod = UnpackedMod.find { UnpackedMods.name eq modName }.singleOrNull()
            if (mod == null) {
                err("Error: Mod not found: $modName")
                return@transaction
            }

            if (mod.isBaseGame) {
                err("Error: Cannot remove the base game")
                return@transaction
            }

            val removed = ModFileAdder.removeMod(mod, logger = this@withTuiLogging, doConfirm = false)
            if (removed) {
                info("Mod $modName removed successfully")
                info("---------------------------------------")
                info("Press Down to return to the main menu.")
            }
        }
    }
}

/**
 * Run the TUI interface.
 */
fun runTui() {
    val terminal: Terminal
    val screen: Screen

    try {
        terminal = DefaultTerminalFactory().createTerminal()
        screen = TerminalScreen(terminal)
        screen.startScreen()
        screen.cursorPosition = null
    } catch (e: IOException) {
        println("Error initializing terminal: ${e.message}")
        return
    }

    val selectedColor = TextColor.ANSI.GREEN
    val normalColor = TextColor.ANSI.WHITE
    val statusColor = TextColor.ANSI.YELLOW
    val helpColor = TextColor.ANSI.BLUE
    val highlightColor = TextColor.ANSI.RED

    val menuOptions = listOf("Manage Mods", "Profiles", "Load Mods", "Check for Updates")

    var activePane = Pane.BOTTOM
    var topSelectedIndex = 0
    var bottomSelectedIndex = 0
    var topOffset = 0
    var statusMessage = "Welcome to $modLoaderName TUI. Press 'q' to quit."
    var quit = false
    var profileListActive = false
    var selectedProfileIndex = 0
    var profileListOffset = 0
    var pickedModIndex: Int? = null

    var mods = emptyList<UnpackedMod>()
    var profiles = emptyList<ModProfile>()

    try {
        transaction {
            mods = UnpackedMod.all().sorted().toList()
            profiles = ModProfile.all().sortedBy { it.name }.toList()
        }
    } catch (e: Exception) {
        statusMessage = "Error loading mods: ${e.message}"
    }

    while (!quit) {
        screen.clear()
        val tg = screen.newTextGraphics()
        val terminalSize = screen.terminalSize

        val topPaneHeight = terminalSize.rows - 4

        drawTopPane(
            tg = tg,
            terminalSize = terminalSize,
            paneHeight = topPaneHeight,
            mods = mods,
            selectedIndex = topSelectedIndex,
            offset = topOffset,
            isActive = activePane == Pane.TOP,
            normalColor = normalColor,
            selectedColor = selectedColor,
            pickedColor = highlightColor,
            pickedModIndex = pickedModIndex,
            profileListActive = profileListActive,
            profiles = profiles,
            selectedProfileIndex = selectedProfileIndex,
            profileListOffset = profileListOffset
        )

        tg.foregroundColor = normalColor
        tg.putString(0, topPaneHeight, "─".repeat(terminalSize.columns))

        drawBottomPane(
            tg = tg,
            terminalSize = terminalSize,
            topPaneHeight = topPaneHeight,
            menuOptions = menuOptions,
            selectedIndex = bottomSelectedIndex,
            isActive = activePane == Pane.BOTTOM,
            normalColor = normalColor,
            selectedColor = selectedColor
        )

        tg.foregroundColor = statusColor
        tg.putString(0, terminalSize.rows - 1, statusMessage.take(terminalSize.columns))

        tg.foregroundColor = helpColor
        val helpText = when {
            activePane == Pane.BOTTOM -> "←/→: Navigate menu  Enter: Select  q: Quit"
            profileListActive -> "(S)ave  (L)oad  (R)emove  Esc: Back to menu"
            pickedModIndex != null -> "↑/↓: Position mod  Space: Drop  Esc: Cancel"
            else -> "(A)dd  (R)emove  (E)nable  (D)isable  (S)ort  (V)alidate  Space: Move  Esc: Back to menu"
        }

        val helpY = terminalSize.rows - 2
        tg.putString(0, helpY, helpText.take(terminalSize.columns))

        screen.refresh()

        val input = screen.readInput()

        when (input.keyType) {
            KeyType.Escape -> {
                when {
                    pickedModIndex != null -> {
                        pickedModIndex = null
                        statusMessage = "Cancelled move operation"
                    }

                    profileListActive -> {
                        profileListActive = false
                        activePane = Pane.BOTTOM
                        statusMessage = "Returned to main menu"
                    }

                    activePane == Pane.TOP -> {
                        activePane = Pane.BOTTOM
                        statusMessage = "Moved to bottom pane"
                    }

                    else -> {
                        quit = true
                        statusMessage = "Exiting..."
                    }
                }
            }

            KeyType.ArrowUp -> {
                when {
                    activePane == Pane.TOP && !profileListActive -> {
                        if (topSelectedIndex > 0) {
                            topSelectedIndex--
                            if (topSelectedIndex < topOffset) {
                                topOffset = topSelectedIndex
                            }
                            statusMessage = "Selected ${mods[topSelectedIndex].name}"
                        }
                    }

                    activePane == Pane.TOP && profileListActive -> {
                        if (selectedProfileIndex > 0) {
                            selectedProfileIndex--
                            if (selectedProfileIndex < profileListOffset) {
                                profileListOffset = selectedProfileIndex
                            }
                            if (profiles.isNotEmpty()) {
                                statusMessage = "Selected ${profiles[selectedProfileIndex].name}"
                            }
                        }
                    }
                }
            }

            KeyType.ArrowDown -> {
                when {
                    activePane == Pane.TOP && !profileListActive -> {
                        if (topSelectedIndex < mods.size - 1) {
                            topSelectedIndex++
                            val visibleMods = topPaneHeight - 4
                            if (topSelectedIndex >= topOffset + visibleMods) {
                                topOffset = topSelectedIndex - visibleMods + 1
                            }
                            statusMessage = "Selected ${mods[topSelectedIndex].name}"
                        }
                    }

                    activePane == Pane.TOP && profileListActive -> {
                        if (selectedProfileIndex < profiles.size - 1) {
                            selectedProfileIndex++
                            val visibleProfiles = topPaneHeight - 4
                            if (selectedProfileIndex >= profileListOffset + visibleProfiles) {
                                profileListOffset = selectedProfileIndex - visibleProfiles + 1
                            }
                            if (profiles.isNotEmpty()) {
                                statusMessage = "Selected ${profiles[selectedProfileIndex].name}"
                            }
                        }
                    }
                }
            }

            KeyType.ArrowLeft -> {
                if (activePane == Pane.BOTTOM && bottomSelectedIndex > 0) {
                    bottomSelectedIndex--
                    statusMessage = "Selected ${menuOptions[bottomSelectedIndex]}"
                }
            }

            KeyType.ArrowRight -> {
                if (activePane == Pane.BOTTOM && bottomSelectedIndex < menuOptions.size - 1) {
                    bottomSelectedIndex++
                    statusMessage = "Selected ${menuOptions[bottomSelectedIndex]}"
                }
            }

            KeyType.Enter -> {
                when {
                    activePane == Pane.BOTTOM -> {
                        when (bottomSelectedIndex) {
                            0 -> {
                                activePane = Pane.TOP
                                profileListActive = false
                                statusMessage = "Manage Mods: Use arrow keys to navigate, see help for commands"
                            }

                            1 -> {
                                activePane = Pane.TOP
                                profileListActive = true
                                statusMessage = "Profiles: Use arrow keys to navigate, see help for commands"

                                try {
                                    transaction {
                                        profiles = ModProfile.all().sortedBy { it.name }.toList()
                                    }
                                } catch (e: Exception) {
                                    statusMessage = "Error loading profiles: ${e.message}"
                                }
                            }

                            2 -> {
                                val textGraphics = screen.newTextGraphics()
                                val terminalSize1 = screen.terminalSize

                                screen.clear()

                                textGraphics.foregroundColor = TextColor.ANSI.CYAN
                                textGraphics.putString(1, 0, "Load Mods")
                                textGraphics.putString(1, 1, "=".repeat(terminalSize1.columns - 2))

                                textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                textGraphics.putString(1, 3, "Copy files instead of using symbolic links? (y/n)")

                                textGraphics.foregroundColor = TextColor.ANSI.BLUE
                                textGraphics.putString(1, terminalSize1.rows - 2, "Y: Yes   N: No   Esc: Cancel")

                                screen.refresh()

                                var copyFiles = false
                                var cleanModded = false
                                var inputDone = false
                                var cancelled = false

                                while (!inputDone) {
                                    val keyStroke = screen.readInput()

                                    when (keyStroke.keyType) {
                                        KeyType.Character -> {
                                            when (keyStroke.character.lowercaseChar()) {
                                                'y' -> {
                                                    copyFiles = true
                                                    inputDone = true
                                                }

                                                'n' -> {
                                                    copyFiles = false
                                                    inputDone = true
                                                }
                                            }
                                        }

                                        KeyType.Escape -> {
                                            cancelled = true
                                            inputDone = true
                                        }

                                        else -> {
                                        }
                                    }
                                }

                                if (!cancelled) {
                                    screen.clear()

                                    textGraphics.foregroundColor = TextColor.ANSI.CYAN
                                    textGraphics.putString(1, 0, "Load Mods")
                                    textGraphics.putString(1, 1, "=".repeat(terminalSize1.columns - 2))

                                    textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                    textGraphics.putString(1, 3, "Clean modded directory before loading? (y/n)")

                                    textGraphics.foregroundColor = TextColor.ANSI.BLUE
                                    textGraphics.putString(1, terminalSize1.rows - 2, "Y: Yes   N: No   Esc: Cancel")

                                    screen.refresh()

                                    inputDone = false

                                    while (!inputDone) {
                                        val keyStroke = screen.readInput()

                                        when (keyStroke.keyType) {
                                            KeyType.Character -> {
                                                when (keyStroke.character.lowercaseChar()) {
                                                    'y' -> {
                                                        cleanModded = true
                                                        inputDone = true
                                                    }

                                                    'n' -> {
                                                        cleanModded = false
                                                        inputDone = true
                                                    }
                                                }
                                            }

                                            KeyType.Escape -> {
                                                cancelled = true
                                                inputDone = true
                                            }

                                            else -> {
                                            }
                                        }
                                    }

                                    if (!cancelled) {
                                        Settings.copyInsteadOfLink = copyFiles
                                        Settings.cleanModdedOnLoad = cleanModded

                                        loadModsWithTuiLogging(
                                            screen = screen,
                                            copyFiles = copyFiles,
                                            cleanModded = cleanModded,
                                            onComplete = {
                                                statusMessage = "Mods loaded successfully"
                                            }
                                        )
                                    } else {
                                        statusMessage = "Load mods cancelled"
                                    }
                                } else {
                                    statusMessage = "Load mods cancelled"
                                }
                            }

                            3 -> {
                                checkForUpdatesWithTuiLogging(
                                    screen = screen,
                                    onComplete = {
                                        statusMessage = "Update check completed"
                                    }
                                )
                            }
                        }
                    }

                    activePane == Pane.TOP && profileListActive -> {
                        if (profiles.isNotEmpty() && selectedProfileIndex < profiles.size) {
                            statusMessage =
                                "Selected profile: ${profiles[selectedProfileIndex].name}. Press S to save, L to load, R to remove."
                        }
                    }
                }
            }

            KeyType.Character -> {
                when (input.character) {
                    'q' -> {
                        quit = true
                        statusMessage = "Exiting..."
                    }

                    'a' -> {
                        if (activePane == Pane.TOP && !profileListActive) {
                            addModWithTuiLogging(
                                screen = screen,
                                onComplete = {
                                    try {
                                        transaction {
                                            mods = UnpackedMod.all().sorted().toList()
                                        }
                                    } catch (e: Exception) {
                                        statusMessage = "Error refreshing mods: ${e.message}"
                                    }
                                    statusMessage = "Add mod operation completed"
                                },
                                updateStatus = { message ->
                                    statusMessage = message
                                }
                            )
                        }
                    }

                    'r' -> {
                        if (activePane == Pane.TOP) {
                            if (!profileListActive) {
                                if (mods.isNotEmpty() && topSelectedIndex < mods.size) {
                                    val mod = mods[topSelectedIndex]

                                    if (!mod.isBaseGame) {
                                        val textGraphics = screen.newTextGraphics()
                                        val terminalSize1 = screen.terminalSize
                                        screen.clear()
                                        textGraphics.foregroundColor = TextColor.ANSI.CYAN
                                        textGraphics.putString(1, 0, "Remove Mod")
                                        textGraphics.putString(1, 1, "=".repeat(terminalSize1.columns - 2))
                                        textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                        textGraphics.putString(1, 3, "Are you sure you want to remove ${mod.name}?")
                                        textGraphics.foregroundColor = TextColor.ANSI.BLUE
                                        textGraphics.putString(1, terminalSize1.rows - 2, "Y: Yes   N: No")

                                        screen.refresh()

                                        var confirm = false
                                        var inputDone = false

                                        while (!inputDone) {
                                            val keyStroke = screen.readInput()

                                            when (keyStroke.keyType) {
                                                KeyType.Character -> {
                                                    when (keyStroke.character.lowercaseChar()) {
                                                        'y' -> {
                                                            confirm = true
                                                            inputDone = true
                                                        }

                                                        'n' -> {
                                                            confirm = false
                                                            inputDone = true
                                                        }
                                                    }
                                                }

                                                KeyType.Escape -> {
                                                    confirm = false
                                                    inputDone = true
                                                }

                                                else -> {
                                                }
                                            }
                                        }

                                        if (confirm) {
                                            removeModWithTuiLogging(
                                                screen = screen,
                                                modName = mod.name,
                                                onComplete = {
                                                    try {
                                                        transaction {
                                                            mods = UnpackedMod.all().sorted().toList()
                                                        }

                                                    } catch (e: Exception) {
                                                        statusMessage = "Error refreshing mods: ${e.message}"
                                                    }
                                                    statusMessage = "Mod removed successfully"
                                                }
                                            )
                                        } else {
                                            statusMessage = "Removal cancelled"
                                        }
                                    } else {
                                        statusMessage = "Cannot remove the base game"
                                    }
                                }
                            } else if (profileListActive && profiles.isNotEmpty() && selectedProfileIndex < profiles.size) {
                                val profile = profiles[selectedProfileIndex]

                                val textGraphics = screen.newTextGraphics()
                                val terminalSize1 = screen.terminalSize

                                screen.clear()

                                textGraphics.foregroundColor = TextColor.ANSI.CYAN
                                textGraphics.putString(1, 0, "Remove Profile")
                                textGraphics.putString(1, 1, "=".repeat(terminalSize1.columns - 2))

                                textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                textGraphics.putString(1, 3, "Are you sure you want to remove profile ${profile.name}?")

                                textGraphics.foregroundColor = TextColor.ANSI.BLUE
                                textGraphics.putString(1, terminalSize1.rows - 2, "Y: Yes   N: No")

                                screen.refresh()

                                var confirm = false
                                var inputDone = false

                                while (!inputDone) {
                                    val keyStroke = screen.readInput()

                                    when (keyStroke.keyType) {
                                        KeyType.Character -> {
                                            when (keyStroke.character.lowercaseChar()) {
                                                'y' -> {
                                                    confirm = true
                                                    inputDone = true
                                                }

                                                'n' -> {
                                                    confirm = false
                                                    inputDone = true
                                                }
                                            }
                                        }

                                        KeyType.Escape -> {
                                            confirm = false
                                            inputDone = true
                                        }

                                        else -> {
                                        }
                                    }
                                }

                                if (confirm) {
                                    deleteProfileWithTuiLogging(
                                        screen = screen,
                                        profileName = profile.name,
                                        onComplete = {
                                            try {
                                                transaction {
                                                    profiles = ModProfile.all().sortedBy { it.name }.toList()
                                                }
                                            } catch (e: Exception) {
                                                statusMessage = "Error refreshing profiles: ${e.message}"
                                            }
                                            statusMessage = "Profile removed successfully"
                                        }
                                    )
                                } else {
                                    statusMessage = "Removal cancelled"
                                }
                            }
                        }
                    }

                    'e' -> {
                        if (activePane == Pane.TOP && !profileListActive) {
                            if (mods.isNotEmpty() && topSelectedIndex < mods.size) {
                                val mod = mods[topSelectedIndex]

                                if (!mod.isBaseGame) {
                                    try {
                                        transaction {
                                            mod.enabled = true
                                            mods = UnpackedMod.all().sorted().toList()
                                        }
                                        statusMessage = "Mod ${mod.name} enabled"
                                    } catch (e: Exception) {
                                        statusMessage = "Error enabling mod: ${e.message}"
                                    }
                                } else {
                                    statusMessage = "Cannot enable/disable the base game"
                                }
                            }
                        }
                    }

                    'd' -> {
                        if (activePane == Pane.TOP && !profileListActive) {
                            if (mods.isNotEmpty() && topSelectedIndex < mods.size) {
                                val mod = mods[topSelectedIndex]

                                if (!mod.isBaseGame) {
                                    try {
                                        transaction {
                                            mod.enabled = false
                                            mods = UnpackedMod.all().sorted().toList()
                                        }
                                        statusMessage = "Mod ${mod.name} disabled"
                                    } catch (e: Exception) {
                                        statusMessage = "Error disabling mod: ${e.message}"
                                    }
                                } else {
                                    statusMessage = "Cannot enable/disable the base game"
                                }
                            }
                        }
                    }

                    's' -> {
                        if (activePane == Pane.TOP) {
                            if (!profileListActive) {
                                try {
                                    sortModLoadOrderWithTuiLogging(
                                        screen = screen,
                                        onComplete = {
                                            transaction {
                                                mods = UnpackedMod.all().sorted().toList()
                                            }
                                            statusMessage = "Mods sorted successfully"
                                        }
                                    )
                                } catch (e: CircularLoadOrderException) {
                                    statusMessage = "Error sorting mods: Circular dependency detected"
                                } catch (e: Exception) {
                                    statusMessage = "Error sorting mods: ${e.message}"
                                }
                            } else if (profileListActive) {
                                val textGraphics = screen.newTextGraphics()
                                val terminalSize1 = screen.terminalSize

                                screen.clear()

                                textGraphics.foregroundColor = TextColor.ANSI.CYAN
                                textGraphics.putString(1, 0, "Save Profile")
                                textGraphics.putString(1, 1, "=".repeat(terminalSize1.columns - 2))

                                textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                textGraphics.putString(1, 3, "Enter profile name:")

                                textGraphics.putString(1, 5, "> ")

                                textGraphics.foregroundColor = TextColor.ANSI.BLUE
                                textGraphics.putString(1, terminalSize1.rows - 2, "Enter: Confirm   Esc: Cancel")

                                screen.refresh()

                                val profileName = StringBuilder()
                                var inputDone = false

                                while (!inputDone) {
                                    val keyStroke = screen.readInput()

                                    when (keyStroke.keyType) {
                                        KeyType.Escape -> {
                                            inputDone = true
                                            statusMessage = "Save profile cancelled"
                                        }

                                        KeyType.Enter -> {
                                            inputDone = true

                                            if (profileName.isNotBlank()) {
                                                var existingProfile: ModProfile? = null
                                                var confirm = false

                                                try {
                                                    transaction {
                                                        existingProfile =
                                                            ModProfile.find { ModProfiles.name eq profileName.toString() }
                                                                .singleOrNull()
                                                    }

                                                    if (existingProfile != null) {
                                                        screen.clear()

                                                        textGraphics.foregroundColor = TextColor.ANSI.CYAN
                                                        textGraphics.putString(1, 0, "Confirm Overwrite")
                                                        textGraphics.putString(
                                                            1,
                                                            1,
                                                            "=".repeat(terminalSize1.columns - 2)
                                                        )

                                                        textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                                        textGraphics.putString(
                                                            1,
                                                            3,
                                                            "Profile already exists. Overwrite?"
                                                        )

                                                        textGraphics.foregroundColor = TextColor.ANSI.BLUE
                                                        textGraphics.putString(
                                                            1,
                                                            terminalSize1.rows - 2,
                                                            "Y: Yes   N: No"
                                                        )

                                                        screen.refresh()

                                                        var confirmDone = false

                                                        while (!confirmDone) {
                                                            val confirmInput = screen.readInput()

                                                            when (confirmInput.keyType) {
                                                                KeyType.Character -> {
                                                                    when (confirmInput.character.lowercaseChar()) {
                                                                        'y' -> {
                                                                            confirm = true
                                                                            confirmDone = true
                                                                        }

                                                                        'n' -> {
                                                                            confirm = false
                                                                            confirmDone = true
                                                                        }
                                                                    }
                                                                }

                                                                KeyType.Escape -> {
                                                                    confirm = false
                                                                    confirmDone = true
                                                                }

                                                                else -> {
                                                                }
                                                            }
                                                        }
                                                    } else {
                                                        confirm = true
                                                    }

                                                    if (confirm) {
                                                        saveProfileWithTuiLogging(
                                                            screen = screen,
                                                            profileName = profileName.toString(),
                                                            overwrite = existingProfile != null,
                                                            onComplete = {
                                                                try {
                                                                    transaction {
                                                                        profiles = ModProfile.all().sortedBy { it.name }
                                                                            .toList()
                                                                    }
                                                                } catch (e: Exception) {
                                                                    statusMessage =
                                                                        "Error refreshing profiles: ${e.message}"
                                                                }
                                                                statusMessage =
                                                                    if (existingProfile != null) "Profile updated successfully" else "Profile saved successfully"
                                                            }
                                                        )
                                                    } else {
                                                        statusMessage = "Save cancelled"
                                                    }
                                                } catch (e: Exception) {
                                                    statusMessage = "Error checking profile: ${e.message}"
                                                }
                                            } else {
                                                statusMessage = "No name entered, save cancelled"
                                            }
                                        }

                                        KeyType.Backspace -> {
                                            if (profileName.isNotEmpty()) {
                                                profileName.deleteCharAt(profileName.length - 1)

                                                textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                                textGraphics.putString(3, 5, " ".repeat(terminalSize1.columns - 4))
                                                textGraphics.putString(3, 5, profileName.toString())
                                                screen.refresh()
                                            }
                                        }

                                        KeyType.Character -> {
                                            profileName.append(keyStroke.character)

                                            textGraphics.foregroundColor = TextColor.ANSI.WHITE
                                            textGraphics.putString(3, 5, profileName.toString())
                                            screen.refresh()
                                        }

                                        else -> {
                                        }
                                    }
                                }
                            }
                        }
                    }

                    'v' -> {
                        if (activePane == Pane.TOP && !profileListActive) {
                            try {
                                validateModLoadOrderWithTuiLogging(
                                    screen = screen,
                                    onComplete = {
                                        statusMessage = "Validation completed"
                                    }
                                )
                            } catch (e: Exception) {
                                statusMessage = "Error validating mods: ${e.message}"
                            }
                        }
                    }

                    'l' -> {
                        if (activePane == Pane.TOP && profileListActive && profiles.isNotEmpty() && selectedProfileIndex < profiles.size) {
                            val profile = profiles[selectedProfileIndex]

                            try {
                                transaction {
                                    UnpackedMods.update { it[enabled] = false }
                                    profile.mods.forEach { it.enabled = true }
                                    mods = UnpackedMod.all().sorted().toList()
                                }
                                statusMessage = "Profile ${profile.name} loaded successfully"
                            } catch (e: Exception) {
                                statusMessage = "Error loading profile: ${e.message}"
                            }
                        }
                    }

                    ' ' -> {
                        if (activePane == Pane.TOP && !profileListActive && mods.isNotEmpty() && topSelectedIndex < mods.size) {
                            val mod = mods[topSelectedIndex]

                            if (!mod.isBaseGame) {
                                if (pickedModIndex == null) {
                                    pickedModIndex = topSelectedIndex
                                    statusMessage = "Picked up ${mod.name}. Use ↑/↓ to position, Space to drop."
                                } else {
                                    val pickIndex = pickedModIndex
                                    val pickedMod = mods[pickIndex]

                                    if (pickIndex == topSelectedIndex || topSelectedIndex == 0) {
                                        pickedModIndex = null
                                        statusMessage = "Dropped ${pickedMod.name} (no change)"
                                    } else {
                                        try {
                                            transaction {
                                                val pickedModLoadOrder = pickedMod.loadOrder ?: 0
                                                val targetLoadOrder = if (topSelectedIndex < mods.size) {
                                                    mods[topSelectedIndex].loadOrder ?: 0
                                                } else {
                                                    (mods.mapNotNull { it.loadOrder }.maxOrNull() ?: 0) + 1
                                                }

                                                if (pickedModLoadOrder < targetLoadOrder) {
                                                    mods.forEach { mod ->
                                                        val modLoadOrder = mod.loadOrder ?: 0
                                                        if (modLoadOrder in (pickedModLoadOrder + 1)..targetLoadOrder && !mod.isBaseGame && mod.id != pickedMod.id) {
                                                            mod.loadOrder = modLoadOrder - 1
                                                        }
                                                    }
                                                } else if (pickedModLoadOrder > targetLoadOrder) {
                                                    mods.forEach { mod ->
                                                        val modLoadOrder = mod.loadOrder ?: 0
                                                        if (modLoadOrder in targetLoadOrder..<pickedModLoadOrder && !mod.isBaseGame && mod.id != pickedMod.id) {
                                                            mod.loadOrder = modLoadOrder + 1
                                                        }
                                                    }
                                                }

                                                pickedMod.loadOrder = targetLoadOrder

                                                mods = UnpackedMod.all().sorted().toList()
                                            }

                                            val newIndex = mods.indexOfFirst { it.id == pickedMod.id }
                                            if (newIndex != -1) {
                                                topSelectedIndex = newIndex
                                            }

                                            statusMessage = "Moved ${pickedMod.name} to new position"
                                        } catch (e: Exception) {
                                            statusMessage = "Error moving mod: ${e.message}"
                                        }

                                        pickedModIndex = null
                                    }
                                }
                            } else {
                                statusMessage = "Cannot move the base game"
                            }
                        }
                    }
                }
            }

            else -> {
            }
        }
    }

    try {
        screen.stopScreen()
    } catch (e: IOException) {
        println("Error stopping screen: ${e.message}")
    }
}
