package life.xchange

import java.nio.file.Path
import kotlin.io.path.extension

enum class ModFileType(val isText: Boolean = false, val isSource: Boolean = false) {
  JS(true, true), TWEE(true, true), ZIP, XCL, META(true);

  val extension: String
    get() = name.lowercase()

  companion object {
    fun from(path: Path): ModFileType? = from(path.extension)
    fun from(extension: String): ModFileType? = try {
      ModFileType.valueOf(extension.uppercase())
    } catch (_: Exception) {
      null
    }
  }
}