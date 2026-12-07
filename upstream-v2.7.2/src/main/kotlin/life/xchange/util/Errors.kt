package life.xchange.util

import life.xchange.*
import java.nio.file.Files
import kotlin.io.path.absolute

private fun printStackTrace(e: Throwable, caption: String? = "", doClassFilter: Boolean = true, addLine: (String) -> Unit) {
  addLine("$caption$e")
  e.stackTrace.filter { !doClassFilter || it.className.startsWith("life.xchange") }.forEach {
    addLine("  at $it")
  }
}

val bundledBestGuess by lazy {
  try {
    OS.javaHome.absolute().parent samePathAs jarFile.absolute().parent.parent
  } catch (_: Exception) {
    false
  }
}

val versionsString: String
  get() = """
    Version: ${AppProperties.appVersion}
    Operating System: ${OS.name}
    OS Version: ${OS.version}
    Java version: ${if (bundledBestGuess) "Bundled " else ""}${OS.javaVersion}
  """.trimIndent()

fun Throwable.helpfulStackTrace(discordHelp: Boolean = true, doClassFilter: Boolean = true, addLine: (String) -> Unit) {
  printStackTrace(this@helpfulStackTrace, doClassFilter = doClassFilter, addLine = addLine)

  val dejaVu = mutableSetOf(this@helpfulStackTrace)
  var cause = cause
  while (cause != null && cause !in dejaVu) {
    dejaVu.add(cause)
    printStackTrace(cause, "Caused by: ", doClassFilter = doClassFilter, addLine = addLine)
    cause = cause.cause
  }

  if (discordHelp) {
    addLine("")
    addLine("The Mod Loader mod channel of the official Discord may be able to help with this.")
    addLine("")
    versionsString.lineSequence().forEach { addLine(it) }
    carefully {
      val fileStore = Files.getFileStore(rootDir)
      addLine("File System Format: ${fileStore.type()}")
    }
  }
}

fun Throwable.helpfulStackTrace(discordHelp: Boolean = true, doClassFilter: Boolean = true): String = buildString {
  helpfulStackTrace(discordHelp, doClassFilter, ::appendLine)
}
