package life.xchange.rework

import life.xchange.*
import life.xchange.compatibility.Checker
import life.xchange.db.UnpackedMod
import life.xchange.logging.Logger
import life.xchange.logging.Logger.Flag
import life.xchange.model.mod.PassageName
import life.xchange.passage.HTMLPassage
import life.xchange.passage.ScriptElement
import life.xchange.passage.TweePassage
import life.xchange.util.ReplacementFromTo
import life.xchange.util.Replacer
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Path
import java.util.*
import kotlin.io.path.Path
import kotlin.io.path.bufferedWriter

object HTMLFileBuilder {
  fun Path.buildTo(output: Path, logger: Logger, profile: String? = null) {
    logger.info("Reading html file...", Flag.LOAD_DEBUG)
    val document = parsePath(this)
    var gameText = document.outerHtml()
    logger.info("Parsing passages...", Flag.LOAD_DEBUG)
    val passages = document.htmlPassages.toMutableMap()
    val aroundedPassages = mutableMapOf<PassageName, PassageName>()
    val scripts = mutableSetOf<String>()

    fun processTweeFile(text: String) {
      text.tweePassages.forEach { tweePassage ->
        var passage = tweePassage

        if (passage.tags.contains("around")) {
          val existing = passages[passage.name] ?: return@forEach

          val destPassage = HTMLPassage(
            existing.name.value + "-aop-" + UUID.randomUUID(),
            existing.attributes + ("tags" to ""),
            existing.contents
          )

          if (aroundedPassages[existing.name] == null) {
            aroundedPassages[existing.name] = destPassage.name
          }
          passages[destPassage.name] = destPassage

          val wrapperPassage = passage.withTags(passage.tags.filter { it != "around" } + existing.tags)
          val wrapperHtml = if (document.supportsXLoweAroundAttribute) {
            val attributes = wrapperPassage.toHtmlPassage().attributes + ("xlowe-around" to destPassage.name.value)
            HTMLPassage(wrapperPassage.name.value, attributes, wrapperPassage.contents)
          } else {
            wrapperPassage.contents =
              "(set:const-type _around to &quot;${destPassage.name.value}&quot;)" + wrapperPassage.contents
            wrapperPassage.toHtmlPassage()
          }
          passages[wrapperPassage.name] = wrapperHtml
        } else {
          aroundedPassages[passage.name]?.let {
            passage = passage.withName(it)
          }
          val htmlPassage = passage.toHtmlPassage()
          passages[passage.name] = htmlPassage
        }
      }
    }

    val modsPassageName = PassageName("__mods__")
    val modsEnabledPassageName = PassageName("__modsenabled__")
    val modsButtonPassageName = PassageName("__modbutton__")
    val modsVariablePassageName = PassageName("__modsvariable__")

    logger.info("Opening transaction...", Flag.LOAD_DEBUG)
    val modLoadOrder = transaction {
      logger.info("Updating load orders...", Flag.LOAD_DEBUG)
      when {
        profile != null -> Checker.topologicalSort(ModProcessor.mods(profile))
        else -> ModProcessor.updateLoadOrders()
      }.with(UnpackedMod::files).onEach { mod ->
        if (mod == baseGame) return@onEach
        logger.info("Processing ${mod.name}...", indent = 1, Flag.LOAD_DEBUG)
        mod.files
          .filter { ModFileType.from(Path(it.path)) in listOf(ModFileType.TWEE, ModFileType.JS) }
          .forEach { modFile ->
            logger.info(modFile.path, indent = 2, Flag.LOAD_DEBUG)
            val path = mod.baseDirectory.resolve(modFile.path)
            when (ModFileType.from(path)) {
              ModFileType.TWEE -> processTweeFile(path.charSetSafeRead())
              ModFileType.JS -> scripts.add(";\n/* ${mod.name} - ${modFile.path} */\n${path.charSetSafeRead()};")
              else -> {}
            }
          }
      }
    }

    logger.info("Building mods passage...", 1, Flag.LOAD_DEBUG)
    passages[modsPassageName]?.let { modsPassage ->
      passages[modsPassageName] = modsPassage.withContent(modLoadOrder.joinToString("\n") { it.name })
    }

    logger.info("Building mods enabled passage...", 1, Flag.LOAD_DEBUG)
    passages[modsEnabledPassageName]?.let { modsEnabledPassage ->
      passages[modsEnabledPassageName] = modsEnabledPassage.withContent("(MODDED)")
    }

    logger.info("Building mods button passage...", 1, Flag.LOAD_DEBUG)
    passages[modsButtonPassageName]?.let { modsButtonPassage ->
      passages[modsButtonPassageName] = modsButtonPassage.withContent("""(display:"mod list")""")
    }

    logger.info("Building mods variable passage...", 1, Flag.LOAD_DEBUG)
    val varPassage = TweePassage(modsVariablePassageName, "header", "").apply {
      contents = htmlEscape(
        $$"""
        (set:$enabled_mods to (dm:$${
          modLoadOrder.joinToString(",") {
            """"${it.name}",(dm:"name","${it.name}","version","${it.version}","author","${it.author}")"""
          }
        }))(set:$mod_enabled to (macro:str-type _name, ...codehook-type _hooks, [(set:_enabled to 1st of _hooks)(set:_not_enabled to 2nd of (_hooks + (a:[])))(out:)[(if:(dmnames:$enabled_mods) contains _name)[_enabled](else:)[_not_enabled]]]))(set:$mod_not_enabled to (macro:str-type _name, codehook-type _hook, [(out:)[($mod_enabled:_name, [], _hook)]]))
      """.trimIndent()
      )
    }
    passages[modsVariablePassageName] = varPassage.toHtmlPassage()

    logger.info("Creating script element...", Flag.LOAD_DEBUG)
    val scriptElement = document.scriptElement ?: ScriptElement.create().also {
      val passageTag = passages.values.first().tag
      gameText = gameText.replace(passageTag, it.full + passageTag)
    }

    val startScript = Regex.escape(scriptElement.tag).toRegex()
    val endScript = Regex.escape(scriptElement.endTag).toRegex()
    val startPassages = """(?<!</tw-passagedata>)<tw-passagedata\b""".toRegex()
    val endPassages = """</tw-passagedata>(?!<tw-passagedata\b)""".toRegex()
    logger.info("Putting it all together...", Flag.LOAD_DEBUG)
    output.bufferedWriter().use { writer ->
      Replacer.replace(
        gameText,
        listOf(
          ReplacementFromTo(
            startScript,
            endScript,
            sequenceOf(
              scriptElement.tag,
              scriptElement.contents,
              *scripts.toTypedArray(),
              scriptElement.endTag
            )
          ),
          ReplacementFromTo(startPassages, endPassages, passages.values.asSequence().map(HTMLPassage::full)),
        ),
        writer::appendLine
      )
    }
    logger.info("Done building HTML", Flag.LOAD_DEBUG)
  }
}
