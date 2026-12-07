package life.xchange.settings

import life.xchange.carefully
import life.xchange.charSetSafeRead
import life.xchange.settingsFile
import life.xchange.util.setHidden
import org.koin.core.annotation.Single
import org.koin.mp.KoinPlatform.getKoin
import java.io.StringReader
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.createFile
import kotlin.io.path.exists
import kotlin.io.path.outputStream
import kotlin.reflect.KProperty

interface SettingsSaver {
  fun save() {}
  fun loadFrom(path: Path) {}
}

@Single
class SettingsProvider : Properties()

@Single
class FileSettingsSaver(private val provider: SettingsProvider) : SettingsSaver {
  override fun save() {
    if (!settingsFile.exists()) {
      settingsFile.createFile()
      settingsFile.setHidden()
    }
    settingsFile.outputStream().use { provider.store(it, null) }
  }

  override fun loadFrom(path: Path) {
    if (path.exists()) {
      carefully {
       provider.load(StringReader(path.charSetSafeRead()))
      }
    }
  }
}

sealed class Setting<T>(private val defaultValueMaker: () -> T, private val onSave: (T) -> Unit = {}) {

  abstract fun serialize(settingValue: T): String
  abstract fun deserialize(propertiesValue: String?): T?

  operator fun getValue(thisRef: Any?, property: KProperty<*>): T = getKoin().get<SettingsProvider>().getProperty(property.name)?.let(::deserialize) ?: defaultValueMaker()
  operator fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
    updateSettings { it[property.name] = serialize(value) }
    onSave(value)
  }

  companion object {
    private fun updateSettings(f: (SettingsProvider) -> Unit) {
      carefully {
        f(getKoin().get<SettingsProvider>())
        getKoin().get<SettingsSaver>().save()
      }
    }
  }
}
