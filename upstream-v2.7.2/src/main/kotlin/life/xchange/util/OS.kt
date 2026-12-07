package life.xchange.util

import java.nio.file.Path
import kotlin.io.path.Path

object OS {
  val name: String get() = System.getProperty("os.name", "Unknown")
  val version: String get() = System.getProperty("os.version", "Unknown")
  val javaVersion: String get() = System.getProperty("java.runtime.version", "Unknown")
  val javaHome: Path get() = Path(System.getProperty("java.home", "."))

  val isWindows get() = name.contains("win", ignoreCase = true)
  val isMac get() = name.contains("mac", ignoreCase = true)
}