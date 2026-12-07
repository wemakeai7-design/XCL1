package life.xchange.settings

import java.nio.file.Path
import kotlin.io.path.Path
import kotlin.io.path.exists

class PathSetting(defaultValueMaker: () -> Path, onSave: (Path) -> Unit = {}) : Setting<Path>(defaultValueMaker, onSave) {
  override fun serialize(settingValue: Path) = settingValue.toString()
  override fun deserialize(propertiesValue: String?) = propertiesValue?.let(::Path)?.takeIf(Path::exists)
}