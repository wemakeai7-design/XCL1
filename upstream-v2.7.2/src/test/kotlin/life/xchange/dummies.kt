package life.xchange

import life.xchange.settings.SettingsProvider
import life.xchange.settings.SettingsSaver
import java.nio.file.Path

class DummySettingsSaver(private val provider: SettingsProvider) : SettingsSaver {
  override fun save() { println("Not actually saving $provider") }
  override fun loadFrom(path: Path) { println("Not actually loading from $path") }
}