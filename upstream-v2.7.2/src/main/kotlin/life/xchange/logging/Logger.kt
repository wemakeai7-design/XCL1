package life.xchange.logging

import life.xchange.settings.Settings
import org.koin.core.annotation.Single
import org.koin.mp.KoinPlatform

typealias Level = org.koin.core.logger.Level

open class Logger(val logLine: (String) -> Unit, var level: Level = Level.DEBUG) {
  enum class Flag(val setting: () -> Boolean) {
    FILE_OPERATION(Settings::showFileOperations),
    NEW_FILE(Settings::showFiles),
    OVERWRITTEN_FILE(Settings::showOverwritten),
    NEW_PASSAGE(Settings::showNewPassages),
    OVERWRITTEN_PASSAGE(Settings::showOverwritten),
    LOAD_DEBUG(Settings::debugLoadProcess),
    SERVER_DEBUG(Settings::debugServerProcess),
    REFRESH_DEBUG(Settings::debugRefreshProcess),
  }

  open fun appendLine(message: String) {
    logLine(message)
  }

  open fun log(message: Any, messageLevel: Level = Level.INFO, indent: Int = 0, vararg messageFlags: Flag) {
    if (messageFlags.isNotEmpty() && messageFlags.none { it.setting() }) return
    if (messageLevel < level) return

    appendLine(" ".repeat(2 * indent) + message)
  }

  fun err(message: Any, indent: Int = 0, vararg flags: Flag) = log(message, Level.ERROR, indent, *flags)
  fun err(message: Any, vararg flags: Flag) = err(message, 0, *flags)
  fun warn(message: Any, indent: Int = 0, vararg flags: Flag) = log(message, Level.WARNING, indent, *flags)
  fun warn(message: Any, vararg flags: Flag) = warn(message, 0, *flags)
  fun info(message: Any, indent: Int = 0, vararg flags: Flag) = log(message, Level.INFO, indent, *flags)
  fun info(message: Any, vararg flags: Flag) = info(message, 0, *flags)
  fun debug(message: Any, indent: Int = 0, vararg flags: Flag) = log(message, Level.DEBUG, indent, *flags)
  fun debug(message: Any, vararg flags: Flag) = debug(message, 0, *flags)

  fun newLine(messageLevel: Level = Level.INFO) {
    if (messageLevel >= level) appendLine("")
  }

  fun <T> time(action: String = "Doing a thing", vararg flags: Flag = emptyArray(), indent: Int = 1, block: () -> T): T {
    debug("$action...", indent, *flags)
    val start = System.nanoTime()

    return block().also {
      val end = System.nanoTime()

      debug("$action time: ${(end - start) / 1e6} ms", indent, *flags)
    }
  }

  operator fun plus(other: Logger) = CompositeLogger(this, other)
}

class CompositeLogger(vararg val loggers: Logger) : Logger({}) {
  override fun log(message: Any, messageLevel: Level, indent: Int, vararg messageFlags: Flag) {
    loggers.forEach {
      it.log(message, messageLevel, indent, *messageFlags)
    }
  }
}

@Single
class PrintLnLogger : Logger(::println)

class ThreadNameLogger(logline: (String) -> Unit, level: Level = Level.DEBUG) : Logger(logline, level) {
  override fun appendLine(message: String) {
    super.appendLine("${Thread.currentThread().name}: $message")
  }

  constructor(other: Logger) : this(other.logLine, other.level)
}

val printLnLogger get() = KoinPlatform.getKoin().get<PrintLnLogger>()

val noopLogger = Logger({})