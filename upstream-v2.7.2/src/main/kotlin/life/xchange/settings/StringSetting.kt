package life.xchange.settings

class StringSetting(defaultValueMaker: () -> String, onSave: (String) -> Unit = {}) : Setting<String>(
  defaultValueMaker, onSave) {
  constructor(defaultValue: String, onSave: (String) -> Unit = {}) : this({ defaultValue }, onSave)

  override fun serialize(settingValue: String): String = settingValue
  override fun deserialize(propertiesValue: String?) = propertiesValue
}