package life.xchange.export

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import life.xchange.ui.ColumnDefinition
import java.io.BufferedWriter

class JSONFormatter<T>(override val columns: List<ColumnDefinition<T, *>>) : Formatter<T> {
  override fun BufferedWriter.writeItems(items: Iterable<T>) {
    val value = JsonArray(items.map { item ->
      JsonObject(columns.associate { it.name to JsonPrimitive(it.property(item).toString()) })
    })

    append(Json.encodeToString(value))
  }
}