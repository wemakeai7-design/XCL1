package life.xchange.settings

class IntSetting(defaultValueMaker: () -> Int, onSave: (Int) -> Unit = {}) : Setting<Int>(
  defaultValueMaker, onSave) {
  constructor(defaultValue: Int, onSave: (Int) -> Unit = {}) : this({ defaultValue }, onSave)

  override fun serialize(settingValue: Int): String = "$settingValue"
  override fun deserialize(propertiesValue: String?) = propertiesValue?.toIntOrNull()
}