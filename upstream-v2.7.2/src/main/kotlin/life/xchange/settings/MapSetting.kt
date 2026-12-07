package life.xchange.settings

import kotlinx.serialization.json.Json
import kotlin.reflect.KProperty

abstract class MapSetting<K, V>(
  val property: KProperty<MapSetting<K, V>>,
  onSave: (Map<K, V>) -> Unit = {}
) : Setting<MutableMap<K, V>>({ mutableMapOf() }, onSave) {
  private val map by lazy { getValue(Settings, property) }
  fun asMap() = map.toMap()

  operator fun get(key: K) = map[key]
  operator fun set(key: K, value: V?) {
    when (value) {
      null -> map.remove(key)
      else -> map[key] = value
    }
    setValue(Settings, property, map)
  }
}

class BooleanMapSetting(
  property: KProperty<BooleanMapSetting>,
  onSave: (Map<String, Boolean>) -> Unit = {}
) : MapSetting<String, Boolean>(property, onSave) {
  override fun serialize(settingValue: MutableMap<String, Boolean>) = Json.encodeToString(settingValue)
  override fun deserialize(propertiesValue: String?): MutableMap<String, Boolean>? = propertiesValue?.let(Json.Default::decodeFromString)
}

class IntMapSetting(
  property: KProperty<IntMapSetting>,
  onSave: (Map<String, Int>) -> Unit = {}
) : MapSetting<String, Int>(property, onSave) {
  override fun serialize(settingValue: MutableMap<String, Int>) = Json.encodeToString(settingValue)
  override fun deserialize(propertiesValue: String?): MutableMap<String, Int>? {
    val returned: MutableMap<String, Int>? = propertiesValue?.let(Json.Default::decodeFromString)
    return returned
  }
}