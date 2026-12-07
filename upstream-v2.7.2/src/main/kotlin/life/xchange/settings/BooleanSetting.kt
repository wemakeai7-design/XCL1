package life.xchange.settings

class BooleanSetting(defaultValueMaker: () -> Boolean, onSave: (Boolean) -> Unit = {}) : Setting<Boolean>(
  defaultValueMaker, onSave) {
  constructor(defaultValue: Boolean, onSave: (Boolean) -> Unit = {}) : this(
    { defaultValue },
    onSave
  )

  override fun serialize(settingValue: Boolean): String = "$settingValue"
  override fun deserialize(propertiesValue: String?) = propertiesValue.toBoolean()
}