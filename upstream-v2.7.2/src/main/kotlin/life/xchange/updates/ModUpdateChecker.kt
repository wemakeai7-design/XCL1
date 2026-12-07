package life.xchange.updates

import kotlinx.serialization.Contextual
import kotlinx.serialization.Serializable
import life.xchange.logging.Logger
import life.xchange.logging.noopLogger
import life.xchange.util.HTTPS
import life.xchange.util.helpfulStackTrace
import kotlin.time.Instant

object ModUpdateChecker {
  private const val MOD_DB_URL = "https://gitgud.io/Chloeana/xcl-mod-announce-bot/-/raw/master/mod_db.json?ref_type=heads"

  @Serializable
  data class UpdateInfo(
    @Suppress("PropertyName") val last_updated: String,
  ) {
    @Contextual val lastUpdated: Instant = Instant.parse(last_updated)
  }

  var infoMap: Map<Int, UpdateInfo> = emptyMap()
    private set

  fun refresh(logger: Logger = noopLogger) {
    try {
      HTTPS.getOkJsonResponse<Map<String, UpdateInfo>>(MOD_DB_URL).mapKeys { it.key.toIntOrNull() ?: -1 }.let {
        infoMap = it
      }
    } catch (e: Exception) {
      logger.err("Error refreshing mod update information")
      e.helpfulStackTrace(false) {
        logger.err(it, 1)
      }
    }
  }
}