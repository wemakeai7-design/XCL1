package life.xchange.settings

import life.xchange.*
import life.xchange.passage.PassageViewColorTheme
import life.xchange.ui.FontSize
import life.xchange.util.OS
import org.koin.mp.KoinPlatform.getKoin
import java.nio.file.Path
import javax.swing.JFrame
import kotlin.io.path.name

const val SETTINGS_VERSION: Int = 1

object Settings {
  var settingsVersion by IntSetting(0)
  var laf by StringSetting("Blessing") { reloadLaf() }
  var showMetadataReadFailures by BooleanSetting(false)
  var showFixBugsButton by BooleanSetting(true)
  var launchVersionCheck by BooleanSetting(false)
  var modVersionCheck by BooleanSetting(false)
  var deleteArchiveOnAdd by BooleanSetting(false)
  var enableModsOnAdd by BooleanSetting(true)
  var showNewPassages by BooleanSetting(true)
  var debugLoadProcess by BooleanSetting(false)
  var debugServerProcess by BooleanSetting(false)
  var showFiles by BooleanSetting(true)
  var showFileOperations by BooleanSetting(false)
  var columnOrder by ListSetting(listOf("Enabled", "Mod Name", "Version", "Author", "Load Order"))
  var preferHardLinks by BooleanSetting(OS::isWindows)
  var copyInsteadOfLink by BooleanSetting(false)
  var showOverwritten by BooleanSetting(true)
  var cleanModdedOnLoad by BooleanSetting(false)
  var closeAfterLoad by BooleanSetting(false)
  var runAfterLoad by BooleanSetting(false)
  var runAfterLoadURI by StringSetting(::defaultURI)
  var keepOldFiles by IntSetting(0)
  var serverPort by IntSetting(9153)
  var openServerToLAN by BooleanSetting(false)
  var browseAtServerStart by BooleanSetting(false)
  var initialModDirectory by PathSetting({ rootDir })
  var knownHtmlFiles by ListSetting(emptyList())
  var downloadFormat by StringSetting("jar")
  var maximized by IntSetting(JFrame.NORMAL)
  var alwaysShowInSystemTray: Boolean by BooleanSetting(false) { carefully { gui.syncTrayIcon() } }
  var closeToSystemTray by BooleanSetting(false)
  var openInSystemTray by BooleanSetting(false)
  var serveProfiles by BooleanSetting(false)
  var profileToBrowseTo by StringSetting("")
  var debugRefreshProcess by BooleanSetting(false)
  var passageColorTheme by StringSetting({ defaultPassageColorTheme.displayName })
  var confirmUpdateMods by BooleanSetting(true)
  var rememberLastAddLocation by BooleanSetting(true)
  var fontSize by StringSetting({ FontSize.NORMAL.displayName })
  var alwaysExtractAllFiles by BooleanSetting(false)
  var loadModsAfterAdding by BooleanSetting(false)

  val initialDirectoryOrRoot get() = when {
    rememberLastAddLocation -> initialModDirectory
    else -> rootDir
  }

  val defaultPassageColorTheme get() = when (laf) {
    "Light", "Pink" -> PassageViewColorTheme.Parchment
    else -> PassageViewColorTheme.Blessing
  }

  val shownColumns: BooleanMapSetting = BooleanMapSetting(Settings::shownColumns)
  val manualLLIds: IntMapSetting = IntMapSetting(Settings::manualLLIds)

  val defaultURI: String get() = moddedDir.resolve(htmlFile.name).toUri().toString()

  fun remove(key: Any?) {
    getKoin().get<SettingsProvider>().remove(key)
  }

  fun loadFrom(path: Path) {
    getKoin().get<SettingsSaver>().loadFrom(path)
  }
}
