package life.xchange.passage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import oniguruma.OnigLib
import org.codroid.textmate.Registry
import org.codroid.textmate.RegistryOptions
import org.codroid.textmate.TokenizeLineResult
import org.codroid.textmate.Tokenizer
import org.codroid.textmate.grammar.StateStack
import org.codroid.textmate.parseRawGrammar
import java.nio.file.Path
import kotlin.io.path.readLines

@Serializable
data class TokenColorSettings(
  val foreground: String,
  val fontStyle: String? = null,
)

@Serializable
data class TokenColor(
  val name: String,
  val scope: List<String>,
  val settings: TokenColorSettings
)

@Serializable
data class ColorThemes(
  val name: String = "none",
  val colors: Map<String, String> = emptyMap(),
  val tokenColors: List<TokenColor> = emptyList(),
  ) {
  val tokenColorMap: Map<String, TokenColorSettings> by lazy {
    buildMap {
      tokenColors.forEach { tc ->
        putAll(tc.scope.associateWith { tc.settings })
      }
    }
  }
//  val tokenColorMap = tokenColors.flatMap { it.scope.map { color -> color to name } }.toMap()
  companion object {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(name: String): ColorThemes =
      ColorThemes::class.java.getResourceAsStream("/twee/$name-color-theme.json")?.use { stream ->
        json.decodeFromString(stream.bufferedReader().readText())
      } ?: ColorThemes()
  }
}

enum class PassageViewColorTheme(private val display: String? = null) {
  Blessing, Cerise, Dark, DMG01("DMG-01"), Dream,
  NorthwestPassage("Northwest Passage"), Ocean, Parchment, Royal,
  SummerCity("Summer City"), Valentine
  ;
  val displayName: String get() = display ?: name
  val jsonFileName: String get() = (display ?: name).lowercase().replace(' ', '-')
  fun load(): ColorThemes = ColorThemes.load("xcl-$jsonFileName")
  companion object {
    fun findByDisplayName(search: String) = entries.find { it.displayName == search }
  }
}

val registry: Registry? by lazy {
  ColorThemes::class.java.getResourceAsStream("/twee/xcl-twee.tmLanguage.json")?.let { input ->
    Registry(RegistryOptions(
      regexLib = OnigLib(),
      loadGrammar = {
        when (it) {
          "source.xcl-twee" -> parseRawGrammar(input, "./twee/xcl-twee.tmLanguage.json")
          else -> null
        }
      }
    ))
  }
}

val grammar: Tokenizer? by lazy {
  registry?.loadGrammar("source.xcl-twee")
}

fun parse(path: Path, block: (String, TokenizeLineResult) -> Unit) =
  parse(path.readLines(), null, block)

fun parse(string: String, block: (String, TokenizeLineResult) -> Unit) =
  parse(string.lines(), ":: passage", block)

private fun parse(lines: Iterable<String>, init: String? = null, block: (String, TokenizeLineResult) -> Unit) {
  grammar?.run {
    var ruleStack = init?.let { tokenizeLine(it, StateStack.Null, 0).ruleStack }
      ?: StateStack.Null
    lines.forEach { line ->
      val result = tokenizeLine(line, ruleStack, 0)
      block(line, result)
      ruleStack = result.ruleStack
    }
  }
}