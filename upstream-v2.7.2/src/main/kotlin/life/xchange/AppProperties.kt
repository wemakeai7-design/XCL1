package life.xchange

import life.xchange.compatibility.Version
import java.util.Properties

object AppProperties {
  private const val FILENAME = "/loader.properties"

  private val properties by lazy {
    Properties().apply {
      AppProperties::class.java.getResourceAsStream(FILENAME).use {
        when (it) {
          null -> {
            putAll(mapOf(
              "version" to "0",
            ))
          }
          else -> load(it)
        }
      }
    }
  }

  val appVersion by lazy {
    Version(properties.getProperty("version") ?: "0")
  }
}