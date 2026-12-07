package life.xchange.settings

import kotlinx.serialization.json.Json

class ListSetting(defaultValueMaker: () -> List<String>, onSave: (List<String>) -> Unit = {}) : Setting<List<String>>(
  defaultValueMaker, onSave) {
  constructor(defaultValue: List<String>, onSave: (List<String>) -> Unit = {}) : this(
    { defaultValue },
    onSave
  )

  override fun serialize(settingValue: List<String>): String = Json.encodeToString(settingValue)
  override fun deserialize(propertiesValue: String?): List<String>? = try {
    propertiesValue?.let<String, List<String>>(Json.Default::decodeFromString)
  } catch (_: Exception) {
    null
  }
}