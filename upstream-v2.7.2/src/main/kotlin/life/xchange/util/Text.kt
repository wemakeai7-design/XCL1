package life.xchange.util

import kotlinx.datetime.*
import kotlinx.datetime.TimeZone
import kotlinx.datetime.format.*
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.net.URI
import java.util.*
import kotlin.math.pow
import kotlin.time.Clock
import kotlin.time.Instant

private object Sizes {
  val K = 2.0.pow(10).toLong()
  val M = 2.0.pow(20).toLong()
  val G = 2.0.pow(30).toLong()
  val T = 2.0.pow(40).toLong()
}

fun Long.divide(divisor: Long, places: Int) = this * 10.0.pow(places).toLong() / divisor / 10.0.pow(places)

val Long.sizeDisplay: String get() = when(this) {
  in Sizes.K until Sizes.M -> "${divide(Sizes.K, 1)} KB"
  in Sizes.M until Sizes.G -> "${divide(Sizes.M, 1)} MB"
  in Sizes.G until Sizes.T -> "${divide(Sizes.G, 1)} GB"
  in Sizes.T..Long.MAX_VALUE -> "${divide(Sizes.T, 1)} TB"
  else -> "$this B"
}

fun Instant.display(block: DateTimeFormatBuilder.WithDateTimeComponents.() -> Unit) =
  format(DateTimeComponents.Format(block), timeZone.offsetAt(this))

private val timeZone = TimeZone.currentSystemDefault()
val Instant.asLocalDateTime get() = toLocalDateTime(timeZone)
val Instant.friendly: String get() = display {
  monthName(MonthNames.ENGLISH_FULL)
  char(' ')
  day(Padding.NONE)
  if (yearsUntil(Clock.System.now(), timeZone) > 0) {
    char(' ')
    year(Padding.NONE)
  }
  chars(", ")
  amPmHour(Padding.NONE)
  char(':')
  minute(Padding.ZERO)
  amPmMarker("AM", "PM")
}
val Instant.friendlyShort: String get() = display {
  monthNumber(Padding.NONE)
  char('/')
  day(Padding.NONE)
  char('/')
  yearTwoDigits(asLocalDateTime.year - 99)
}

fun String.capitalize() = replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
fun String.kebabCase() = lowercase()
  .replace(Regex("[^a-z0-9]+"), "-")
  .trim('-')

fun Map<String, String>.prettyColumns(spaces: Int = 3): List<String> {
  val width = keys.maxOf(String::length)
  return map { "${it.key}${" ".repeat(width - it.key.length + spaces)}${it.value}" }
}

enum class ReplacingStatus { BeforeMatch, InMatch, AfterMatch }
data class ReplacementFromTo(val start: Regex, val end: Regex, val replacements: Sequence<String>, val onStatusChange: (ReplacingStatus) -> Unit = {})

class Replacer private constructor(private val string: String, private val iter: Iterator<ReplacementFromTo>, private val output: (String) -> Unit) {
  companion object {
    fun replace(string: String, replacements: List<ReplacementFromTo>, output: (String) -> Unit) {
      Replacer(string, replacements.iterator(), output).doReplace()
    }

    fun replaceAll(string: String, replacement: ReplacementFromTo, output: (String) -> Unit) {
      Replacer(string, object : Iterator<ReplacementFromTo> {
        override fun next() = replacement
        override fun hasNext() = true
      }, output).doReplace()
    }
  }

  private lateinit var rep: ReplacementFromTo
  private var status = ReplacingStatus.BeforeMatch

  private fun replaceFromBefore(line: String) {
    when {
      rep.start.containsMatchIn(line) -> {
        status = ReplacingStatus.InMatch.also(rep.onStatusChange)
        val split = line.split(rep.start)[0]
        if (split.isNotBlank()) output(split)
        rep.replacements.forEach { output(it) }
        replaceFromIn(line)
      }

      else -> output(line)
    }
  }

  private fun replaceFromIn(line: String) {
    if (rep.end.containsMatchIn(line)) {
      val split = line.split(rep.end, 2)[1]

      if (iter.hasNext()) {
        rep = iter.next()
        status = ReplacingStatus.BeforeMatch.also(rep.onStatusChange)
        replaceFromBefore(split)
      } else {
        status = ReplacingStatus.AfterMatch.also(rep.onStatusChange)
        output(split)
      }
    }
  }

  fun doReplace() {
    if (!iter.hasNext()) return string.lineSequence().forEach(output)

    rep = iter.next()

    string.lineSequence().forEach { line ->
      when (status) {
        ReplacingStatus.BeforeMatch -> replaceFromBefore(line)
        ReplacingStatus.InMatch -> replaceFromIn(line)
        ReplacingStatus.AfterMatch -> output(line)
      }
    }
  }
}

fun browseToURI(uri: URI) {
  Desktop.getDesktop().browse(uri)
}

fun copyURIToClipboard(uri: URI) {
  Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(uri.toString()), null)
}

fun browseOrCopyToClipboard(uri: URI) = try {
  browseToURI(uri)
  null
} catch (_: Exception) {
  copyURIToClipboard(uri)
  "Copied to clipboard"
}