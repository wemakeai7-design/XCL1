package life.xchange

import com.formdev.flatlaf.FlatDarculaLaf
import com.formdev.flatlaf.FlatIntelliJLaf
import life.xchange.cli.CLI
import life.xchange.cli.operations.Operation
import life.xchange.compare.CompareHTMLFilesPanel
import life.xchange.db.*
import life.xchange.logging.Logger
import life.xchange.logging.Logger.Flag
import life.xchange.logging.printLnLogger
import life.xchange.model.mod.Passage
import life.xchange.rework.upsertPassages
import life.xchange.server.GameServer
import life.xchange.settings.SETTINGS_VERSION
import life.xchange.settings.Settings
import life.xchange.ui.*
import life.xchange.ui.theme.BlessingLaf
import life.xchange.ui.theme.PinkLaf
import life.xchange.util.OS
import life.xchange.util.helpfulStackTrace
import life.xchange.util.setHidden
import life.xchange.util.watch
import okhttp3.internal.closeQuietly
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.core.context.GlobalContext.startKoin
import org.koin.core.logger.Level
import org.koin.core.parameter.parametersOf
import org.koin.mp.KoinPlatform.getKoin
import org.koin.plugin.module.dsl.modules
import java.awt.Component
import java.awt.Font
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.geom.AffineTransform
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.MalformedInputException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchService
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.swing.*
import javax.swing.UIManager.LookAndFeelInfo
import kotlin.io.path.*
import kotlin.system.exitProcess

const val CONFIG_DIR_WIN_MAC = "X-Change Life Mod Loader"
const val CONFIG_DIR_LINUX = "x-change-life-mod-loader"
const val SETTINGS_FILENAME = "settings.properties"
const val LEGACY_SETTINGS_FILENAME = ".mod-loader.settings"

val userHome: Path by lazy { Path(System.getProperty("user.home") ?: "") }

val appConfigDir: Path by lazy {
  when {
    OS.isWindows -> {
      val base = System.getenv("APPDATA")?.takeIf(String::isNotBlank)
        ?: System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)
        ?: userHome.toString()
      Path(base).resolve(CONFIG_DIR_WIN_MAC)
    }
    OS.isMac -> {
      val base = userHome.resolve("Library").resolve("Application Support")
      base.resolve(CONFIG_DIR_WIN_MAC)
    }
    else -> {
      val base = System.getenv("XDG_CONFIG_HOME")?.takeIf(String::isNotBlank)?.let(::Path)
        ?: userHome.resolve(".config")
      base.resolve(CONFIG_DIR_LINUX)
    }
  }.apply {
    carefully { createDirectories() }
  }
}

val gui: GUI by lazy { getKoin().get() }

lateinit var loaderDir: Path
  private set
lateinit var rootDir: Path
  private set
lateinit var jarFile: Path
  private set
lateinit var htmlFile: Path
  private set
lateinit var baseGame: UnpackedMod
  private set
val unpackedDir: Path get() = rootDir.resolve(".unpacked").absolute().normalize()
val moddedDir: Path get() = rootDir.resolve("modded").absolute().normalize()
val settingsFile: Path get() = appConfigDir.resolve(SETTINGS_FILENAME).absolute().normalize()
val modLoaderName: String get() = htmlFile.name.replace(".html", " Mod Loader").replace("X-Change", "X-Change™")

val modsDir: Path get() = rootDir.resolve("mods")
val disabledDir: Path get() = modsDir.resolve("disabled")
val appliedDir: Path get() = modsDir.resolve("applied")
val backupZip: Path get() = rootDir.resolve(".originals.zip")

var fromVersion1X = false
var outTrace = 0
var fileTrace = 1

private fun chooseBase(): File? {
  CustomSplash.setStatus("Select base game HTML...")
  JOptionPane.showMessageDialog(CustomSplash.parentComponent, """
    We couldn't find your base game HTML automatically.
    
    Please select your base game HTML file to continue.
    (Usually named something like "X-Change Life.html")
  """.trimIndent(),
    "Select Base Game HTML",
    JOptionPane.INFORMATION_MESSAGE
  )
  return chooseFile(setOf("html"), "HTML Files", root = userHome.toFile(), parent = CustomSplash.parentComponent)
}

data class BaseGameInfo(val name: String, val author: String, val ifid: String, val loversLabId: Int?)
val knownBaseGames = listOf(
  BaseGameInfo("X-Change™ Life", "Aphrodite", "A395D6EB-1B75-425F-A08C-63E866B6F337", 25615),
  BaseGameInfo("The Goblin's Pet", "Aphrodite", "6B3CE620-DAF8-4A67-AD60-75258CB4C3C9", null)
).associateBy { it.ifid }

fun Transaction.upsertBaseGame(ifid: String? = null) {
  baseGame = (UnpackedMod.findById(0) ?: UnpackedMod.new(0) {}).apply {
    val baseGameInfo = knownBaseGames[ifid] ?: knownBaseGames.values.first()
    name = baseGameInfo.name
    author = baseGameInfo.author
    enabled = true
    loadOrder = 0
  }
}

private val looksAndFeels = mapOf(
    "Dark" to LookAndFeelInfo("Dark", FlatDarculaLaf::class.java.name),
    "Light" to LookAndFeelInfo("Light", FlatIntelliJLaf::class.java.name),
    "Pink" to LookAndFeelInfo("Pink", PinkLaf::class.java.name),
    "Blessing" to LookAndFeelInfo("Blessing", BlessingLaf::class.java.name)
)

val defaultFont: Font get() = UIManager.getLookAndFeelDefaults()["defaultFont"] as Font
fun reloadLaf() {
  carefully {
    looksAndFeels[Settings.laf]?.let { UIManager.setLookAndFeel(it.className) }
    val existingFont = defaultFont
    val scale = FontSize.current.scale
    val newFont = existingFont.deriveFont(existingFont.size * scale)
    UIManager.getLookAndFeelDefaults()["defaultFont"] = newFont
    componentScaleMap.forEach { (component, scale) ->
      component.get()?.let {
        it.font = newFont.deriveFont(AffineTransform.getScaleInstance(scale, scale))
      }
    }
  }
}

fun carefully(block: () -> Unit) = try { block() } catch (_: Exception) {}

private val charsets = mutableListOf(
  StandardCharsets.UTF_8,
  StandardCharsets.UTF_16,
  StandardCharsets.ISO_8859_1,
  StandardCharsets.US_ASCII,
  StandardCharsets.UTF_16LE,
  StandardCharsets.UTF_16BE,
)

private inline fun <T> T.charSetSafeLineSequence(lineConsumer: (Sequence<String>) -> Unit, crossinline streamMaker: (T) -> InputStream) {
  var lastException = MalformedInputException(1)

  charsets.forEachIndexed { index, charset ->
    try {
      InputStreamReader(streamMaker(this), charset).useLines(lineConsumer)

      // Try this one first next time
      if (index > 0) {
        charsets.remove(charset)
        charsets.add(0, charset)
      }
      return
    } catch (e: MalformedInputException) {
      lastException = e
    }
  }

  throw lastException
}

private inline fun <T> T.charSetSafeRead(streamMaker: (T) -> InputStream): String {
  var lastException = MalformedInputException(1)

  charsets.forEachIndexed { index, charset ->
    try {
      val output = InputStreamReader(streamMaker(this), charset).use(InputStreamReader::readText)

      // Try this one first next time
      if (index > 0) {
        charsets.remove(charset)
        charsets.add(0, charset)
      }
      return output
    } catch (e: MalformedInputException) {
      lastException = e
    }
  }

  throw lastException
}

fun Path.charSetSafeRead(): String = charSetSafeRead { Files.newInputStream(this) }
fun ZipFile.charSetSafeRead(entry: ZipEntry): String = charSetSafeRead { getInputStream(entry) }
fun Path.charSetSafeLineSequence(lineConsumer: (Sequence<String>) -> Unit) { charSetSafeLineSequence(lineConsumer) { Files.newInputStream(this) } }

val wrenchIcon: Image by lazy { ImageIcon(GUI::class.java.getResource("/icon.png")).image }

fun main(args: Array<String>) {
  // Don't display splash screen if using CLI commands
  try {
    val cmd = CLI.parse(args)

    if (cmd.hasOption(CLI.help)) {
      CLI.showHelp()
      return
    }

    val logLevel = when {
      cmd.hasOption(CLI.debug) -> Level.DEBUG
      cmd.hasOption(CLI.quiet) -> Level.WARNING
      cmd.hasOption(CLI.silent) -> Level.ERROR
      else -> Level.INFO
    }

    val isCLI = cmd.argList.isNotEmpty()

    startKoin {
      when {
        isCLI -> modules(CliModule::class)
        else -> modules(UiModule::class)
      }
      printLogger(logLevel)
    }

    printLnLogger.level = logLevel

    UIManager.setInstalledLookAndFeels(looksAndFeels.values.toTypedArray())

    jarFile = when {
      cmd.hasOption(CLI.debug) -> Path("./mod-loader.jar")
      else -> File(GUI::class.java.protectionDomain.codeSource.location.toURI()).toPath()
    }
    loaderDir = jarFile.parent

    rootDir = when {
      cmd.hasOption(CLI.root) -> cmd.getParsedOptionValue(CLI.root)
      cmd.hasOption(CLI.html) -> cmd.getParsedOptionValue<Path>(CLI.html).absolute().parent
      else -> loaderDir
    }.absolute().normalize()

    Settings.loadFrom(settingsFile)

    if (!isCLI && !Settings.openInSystemTray) {
      CustomSplash.show(minDuration = 2500)
      CustomSplash.setProgress(6, "Loading settings...")
    }

    if (Settings.settingsVersion < 1) {
      // ignore laf prior to settingsVersion 1
      Settings.remove("laf")
      // delete the old file. we only need the settings file if the user actually changes settings, now
      settingsFile.deleteIfExists()
    }

    Settings.settingsVersion = SETTINGS_VERSION
    reloadLaf()

    CustomSplash.setProgress(14, "Locating base game...")

    val htmlFile = cmd.getParsedOptionValue<Path>(CLI.html)?.absolute()?.also {
      crashOut(it.notExists()) { "HTML file '$it' does not exist" }
      crashOut(!parsePath(it).hasStoryData) { "HTML file '$it' has no tw-storydata element" }
    }
        ?: rootDir.resolve("index.html").takeIf { it.exists() && parsePath(it).hasStoryData }
        ?: rootDir.resolve("X-Change Life.html").takeIf { it.exists() && parsePath(it).hasStoryData }
        ?: try { // mac disallows listing certain protected folders, guard in case we're run from one of those
             rootDir.listDirectoryEntries("*.html").singleOrNull()?.takeIf { parsePath(it).hasStoryData }
           } catch (_: Exception) { null }
        ?: Settings.knownHtmlFiles.map(::Path).lastOrNull { it.exists() && parsePath(it).hasStoryData }
        ?: if (isCLI) {
          System.err.println("No html file found, please specify using the --${CLI.html.longOpt} or --${CLI.root.longOpt} option")
          exitProcess(1)
        } else chooseBase()?.toPath()
        ?: return

    CustomSplash.setProgress(26, "Initializing...")

    fromVersion1X = appliedDir.exists()
    cleanupOldStuff()

    if (cmd.hasOption(CLI.debug)) {
      outTrace = 1
      fileTrace = 0
    }

    CustomSplash.setProgress(40, "Opening database...")

    setBaseFile(htmlFile)

    CustomSplash.setProgress(62, "Launching...")

    val legacySettings = rootDir.resolve(LEGACY_SETTINGS_FILENAME)
    if (legacySettings.exists()) {
      Settings.loadFrom(legacySettings)
      Settings.settingsVersion = SETTINGS_VERSION
      reloadLaf()

      legacySettings.deleteIfExists()
    }

    if (!unpackedDir.exists()) {
      unpackedDir.createDirectories()
      unpackedDir.setHidden()
    }

    Operation.dispatch(cmd.argList) {
      CustomSplash.setProgress(85, "Opening window...")

      SwingUtilities.invokeAndWait {
        getKoin().get<GUI> { parametersOf(modLoaderName) }
      }

      CustomSplash.setProgress(100, "Ready")
      CustomSplash.close()
    }
  } catch (e: Throwable) {
    crashOut { e.helpfulStackTrace() }
  } finally {
    CustomSplash.close(force = true)
  }
}

var fileWatcher: WatchService? = null

fun setBaseFile(file: Path, outTraceValue: Int = outTrace, fileTraceValue: Int = fileTrace, dbPathBuilder: () -> String = { rootDir.resolve(".modLoader").toString() }) {
  fileWatcher?.closeQuietly()
  htmlFile = file
  rootDir = htmlFile.parent.absolute().normalize()
  Settings.knownHtmlFiles = Settings.knownHtmlFiles.filter { Path(it).exists() } - htmlFile.pathString + htmlFile.pathString

  ModDatabase.init(dbPathBuilder(), outTrace = outTraceValue, fileTrace = fileTraceValue)

  transaction {
    upsertBaseGame(parsePath(file).storyData.ifid)
  }
}

fun watchUnpacked(logger: Logger = printLnLogger) {
  fileWatcher = unpackedDir.watch(logger) { watchEvent ->
    val modDir = watchEvent.context().firstOrNull() ?: return@watch
    val parentMod = transaction { UnpackedMod.find { UnpackedMods.name eq modDir.name }.firstOrNull() } ?: return@watch

    val relativePath = watchEvent.context().relativeTo(modDir)
    val type = ModFileType.from(relativePath)
    val server = getKoin().get<GameServer>()

    when (watchEvent.kind()) {
      StandardWatchEventKinds.ENTRY_CREATE -> transaction {
        logger.info("Saving $relativePath to ${parentMod.name}", 1, Flag.FILE_OPERATION)
        UnpackedModFile.new {
          path = relativePath.toString()
          mod = parentMod
        }
      }

      StandardWatchEventKinds.ENTRY_DELETE -> transaction {
        logger.info("Removing $relativePath from ${parentMod.name}", 1, Flag.FILE_OPERATION)
        UnpackedModFiles.deleteWhere {
          UnpackedModFiles.path.eq(relativePath.toString()) and UnpackedModFiles.mod.eq(parentMod.id)
        }
      }
    }

    if (type == ModFileType.TWEE) transaction {
      val passages = mutableSetOf<Passage>()
      parentMod.fileWalker.filter { ModFileType.from(it) == ModFileType.TWEE }.forEach { path ->
        passages.addAll(path.charSetSafeRead().tweePassages.onEach { it.filePath = path.relativeTo(parentMod.baseDirectory).toString() })
      }
      upsertPassages(parentMod, passages)
    }

    if (type?.isSource == true) server.rebuild(parentMod)
  }
}

fun buttonsDialog(
  message: Any,
  title: String? = null,
  messageType: Int = JOptionPane.PLAIN_MESSAGE,
  parentComponent: Component? = null,
  icon: Icon? = null,
  vararg options: Pair<String, (JDialog) -> Unit>,
  defaultOption: String? = null,
) {
  val optionMap = options.associate { (label) -> label to JButton(label) }
  val opts = options.map(Pair<String, *>::first).map(optionMap::get).toTypedArray()

  val dialog = JOptionPane(message, messageType, JOptionPane.OK_CANCEL_OPTION, icon, opts, defaultOption?.let(optionMap::get))
    .createDialog(parentComponent, title)

  options.forEach { (label, action) ->
    optionMap[label]?.addActionListener { action(dialog) }
  }

  dialog.isVisible = true
}

fun optionsDialog(
  message: Any,
  title: String? = null,
  messageType: Int = JOptionPane.PLAIN_MESSAGE,
  parentComponent: Component? = null,
  icon: Icon? = null,
  vararg options: Pair<String, () -> Unit>,
  defaultOption: String? = null,
) = buttonsDialog(message, title, messageType, parentComponent, icon, *options.map { (label, action) -> label to { d: JDialog ->
  action()
  d.dispose()
} }.toTypedArray(), defaultOption = defaultOption)

fun crashOut(condition: Boolean = true, buildMessage: () -> String) {
  if (condition) {
    CustomSplash.close(force = true)

    val message = buildMessage()

    buttonsDialog(message, title = "Error", messageType = JOptionPane.ERROR_MESSAGE, options = arrayOf(
      "Copy to clipboard" to { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(message), null) },
      "OK" to JDialog::dispose
    ), defaultOption = "OK")

    System.err.print(message)
    exitProcess(1)
  }
}

fun compare(previousPath: Path, currentPath: Path) {
  crashOut(previousPath.notExists()) { "File '$previousPath' does not exist" }
  crashOut(currentPath.notExists()) { "File '$currentPath' does not exist" }

  EscFrame.show("Compare Versions", CompareHTMLFilesPanel(previousPath, currentPath), parent = null)
}