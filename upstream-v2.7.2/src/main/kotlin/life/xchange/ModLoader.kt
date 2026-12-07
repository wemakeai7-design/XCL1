package life.xchange

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.parsePath
import kotlinx.coroutines.runBlocking
import life.xchange.compatibility.Checker
import life.xchange.compatibility.CircularLoadOrderException
import life.xchange.compatibility.Version
import life.xchange.db.ModProfile
import life.xchange.db.ModProfiles
import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedMods
import life.xchange.logging.Logger
import life.xchange.logging.Logger.Flag
import life.xchange.model.mod.PassageName
import life.xchange.passage.HTMLPassage
import life.xchange.passage.ScriptElement
import life.xchange.passage.TweePassage
import life.xchange.settings.Settings
import life.xchange.util.*
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.nio.file.Path
import java.nio.file.Paths
import java.util.*
import kotlin.io.path.*

private val TWEE_HEADER_REGEX = """^::\s+(.*?)\s*(?:\[(.*)])?\s*(?:\{(.*)})?\s*$""".toRegex()
private val HTML_COMMENT_START_REGEX = "<!--".toRegex()
private val HTML_COMMENT_END_REGEX = "-->".toRegex()
// X-Lowe 4.5.0 exposed xlowe-around metadata before all render paths honored it.
private val XLOWE_AROUND_ATTRIBUTE_MIN_VERSION = Version("4.5.1")

val Document.scriptElement: ScriptElement?
  get() {
    outputSettings().prettyPrint(false)
    return select("""script[id="twine-user-script"]""").firstOrNull()
      ?.let(::ScriptElement)
  }

fun parsePath(path: Path): Document = runBlocking {
  try {
    Ksoup.parsePath(path).apply { outputSettings().prettyPrint(false) }
  } catch (_: Exception) {
    Document(null)
  }
}
val Path.htmlPassages get() = parsePath(this).htmlPassages
val Document.htmlPassages: Map<PassageName, HTMLPassage>
  get() {
    outputSettings().prettyPrint(false)
    return select(HTMLPassage.TAG_NAME).map(::HTMLPassage).associateBy(HTMLPassage::name)
  }
fun Document.passageElement(name: PassageName): Element? {
  outputSettings().prettyPrint(false)
  return select("""${HTMLPassage.TAG_NAME}[name="$name"]""").singleOrNull()
}
fun Document.passage(name: PassageName): HTMLPassage? = passageElement(name)?.let(::HTMLPassage)
val Document.storyData: StoryData get() = expectFirst("tw-storydata").let {
  StoryData(it.attribute("format")?.value, it.attribute("format-version")?.value, it.attribute("ifid")?.value)
}
val Document.hasStoryData: Boolean get() = selectFirst("tw-storydata") != null
data class StoryData(val format: String?, val formatVersion: String?, val ifid: String?) {
  val isXLowe: Boolean get() = format == "X-Lowe"
  val version: Version get() = Version(formatVersion ?: "0")
}
internal val Document.supportsXLoweAroundAttribute: Boolean
  get() = storyData.isXLowe && storyData.version >= XLOWE_AROUND_ATTRIBUTE_MIN_VERSION

val String.tweePassages: Collection<TweePassage>
  get() {
    val passages = mutableSetOf<TweePassage>()
    var currentPassage: TweePassage? = null
    Replacer.replaceAll(
      string = this,
      replacement = ReplacementFromTo(HTML_COMMENT_START_REGEX, HTML_COMMENT_END_REGEX, emptySequence()),
      output = { line ->
        if (line.startsWith(":: ")) {
          val (name, tags, metadata) = TWEE_HEADER_REGEX.find(line)?.destructured ?: error("Malformed twee header")
          currentPassage = TweePassage(PassageName(name), tags, metadata).also { passages += it }
        } else {
          currentPassage?.let { passage ->
            passage.contents += htmlEscape(line) + "\n"
          }
        }
      }
    )
    return passages.onEach { it.contents = it.contents.trim() }
  }

fun htmlEscape(string: String): String =
  if (string.none { it in """&<>"'""" }) {
    string
  } else {
    buildString(string.length + 16) {
      string.forEach {
        append(
          when (it) {
            '&' -> "&amp;"
            '<' -> "&lt;"
            '>' -> "&gt;"
            '"' -> "&quot;"
            '\'' -> "&#39;"
            else -> it
          }
        )
      }
    }
  }

fun cleanupOldStuff() {
  if (appliedDir.exists()) {
    appliedDir.listDirectoryEntries().forEach {
      it.charSetSafeRead().lineSequence().forEach { addedFile ->
        rootDir.resolve(addedFile).deleteIfExists()
      }
      it.deleteIfExists()
    }

    carefully(appliedDir::deleteExisting)
  }

  if (backupZip.exists()) {
    backupZip.extractZipTo(rootDir)
    backupZip.deleteIfExists()
  }
}

infix fun Path.samePathAs(other: Path): Boolean = toAbsolutePath().normalize() == other.toAbsolutePath().normalize()

fun findBaseGameVersion(baseGamePassages: Map<PassageName, HTMLPassage>): String? {
  baseGamePassages[PassageName("InitVersion")]?.contents?.let { return it }
  val contents = baseGamePassages[PassageName("Game Version")]?.contents?.lines() ?: return null
  return contents.firstNotNullOfOrNull { "^Version (.*?)$".toRegex().find(it) }?.groupValues?.get(1)
}

@OptIn(ExperimentalPathApi::class)
class ModProcessor(val logger: Logger) {
  private lateinit var document: Document
  private lateinit var gameText: String
  private val passages = mutableMapOf<PassageName, HTMLPassage>()
  val passagesView: Map<PassageName, HTMLPassage> get() = passages
  private val aroundedPassages: MutableMap<PassageName, PassageName> = mutableMapOf()
  private val passageMods: MutableMap<PassageName, MutableSet<String>> = mutableMapOf()

  companion object {
    var loading = false

    private fun validateExists(path: Path, logger: Logger) {
      if (!path.exists()) {
        val error = "${path.name} not found"
        logger.err("ERROR: $error")
        error(error)
      }
    }

    fun validateMods(inputPath: Path, logger: Logger): Map<String, List<String>> {
      logger.info("Validating\n")

      validateExists(inputPath, logger)

      val (errors, loadOrder) = transaction {
        val checker = Checker(inputPath)
        checker.checkModCompatibility() to updateLoadOrders(mods)
      }

      logger.info("All done!")

      return loadOrder.associate { it.name to errors.getOrElse(it.name, ::listOf) }
    }

    private val mods: List<UnpackedMod>
      get() = transaction { UnpackedMod.find { UnpackedMods.enabled eq true }.sorted().with(UnpackedMod::files) }

    fun mods(profile: String) = transaction {
      ModProfile.find { ModProfiles.name eq profile }
        .singleOrNull()?.mods?.filterNot(UnpackedMod::isBaseGame)
        ?: emptyList()
    }

    @Throws(CircularLoadOrderException::class)
    fun updateLoadOrders(modList: Iterable<UnpackedMod> = mods): List<UnpackedMod> = transaction {
      UnpackedMods.update({ UnpackedMods.enabled eq false }) { it[loadOrder] = null }

      Checker.topologicalSort(modList.filterNot(UnpackedMod::isBaseGame)).onEachIndexed { index, mod ->
        mod.loadOrder = index
      }
    }
  }

  fun loadMods(inputHtmlFile: Path, outputDirectory: Path, copyFiles: Boolean = false): Map<String, List<String>> {
    if (loading) error("Another load process is already running")
    
    loading = true

    try {
      if (inputHtmlFile.parent samePathAs outputDirectory) error("Output directory must not contain input file")

      logger.info("Modding ${inputHtmlFile.name}")

      validateExists(inputHtmlFile, logger)
      if (Settings.cleanModdedOnLoad) {
        logger.info("Deleting existing modded directory", Flag.FILE_OPERATION)
        outputDirectory.createDirectories()
        outputDirectory.deleteRecursively()
      }
      outputDirectory.createDirectories()

      val modsPassageName = PassageName("__mods__")
      val modsEnabledPassageName = PassageName("__modsenabled__")
      val modsButtonPassageName = PassageName("__modbutton__")
      val modsVariablePassageName = PassageName("__modsvariable__")
      logger.info("Reading html file", Flag.LOAD_DEBUG)
      initializeHtml(inputHtmlFile)
      logger.info("Getting base game version", Flag.LOAD_DEBUG)
      val baseGameVersion = baseGame.version?.toString()

      logger.info("\nLoading and validating mod metadata")
      val errors = Checker.checkModCompatibility(baseGameVersion)

      var currentMod: String
      val fileMods = mutableMapOf<Path, MutableSet<String>>()
      val scripts = mutableSetOf<String>()

      val fileMap = mutableMapOf<String, FileInfo>()

      logger.info("\nApplying enabled mods")
      logger.info("Opening transaction", Flag.LOAD_DEBUG)
      val modLoadOrder = transaction {
        logger.info("Getting mods in load order", Flag.LOAD_DEBUG)
        updateLoadOrders().with(UnpackedMod::files).onEach { mod ->
          logger.info(mod.name, 1)
          currentMod = mod.name
          val modDir = mod.baseDirectory
          mod.walkFiles { filePath ->
            val relativePath = filePath.relativeTo(modDir)
            val inFile = modDir.resolve(relativePath)
            val path = relativePath.toString()

            val type = ModFileType.from(inFile)
            when {
              type == ModFileType.TWEE -> processTweeFile(currentMod, inFile.charSetSafeRead())
              type == ModFileType.META -> {}
              !mod.isBaseGame && type == ModFileType.JS -> {
                logger.info(path, 2, Flag.NEW_FILE)

                scripts.add(";\n/* ${mod.name} - $path */\n${inFile.charSetSafeRead()};")
              }

              else -> {
                fileMap[path] = inFile.info()

                val outFile = outputDirectory.resolve(path)
                val overwriting = outFile.exists() && !mod.isBaseGame

                logger.info(
                  path, 2, when {
                    overwriting -> Flag.OVERWRITTEN_FILE
                    else -> Flag.NEW_FILE
                  }
                )

                when {
                  overwriting -> {
                    val overwritten = fileMods.getOrPut(outFile) { mutableSetOf(baseGame.name) }
                    logger.info("Overwritten:", 3, Flag.OVERWRITTEN_FILE)
                    overwritten.forEach { name ->
                      logger.info(name, 4, Flag.OVERWRITTEN_FILE)
                    }
                    overwritten.add(currentMod)
                  }

                  else -> {
                    fileMods[outFile] = mutableSetOf(currentMod)
                    logger.info("New file", 3, Flag.NEW_FILE)
                  }
                }
              }
            }
          }
        }
          .also {
            logger.info("Done with mods, closing transaction", Flag.LOAD_DEBUG)
          }
      }

      logger.info("")

      val inputFileNameRegex = inputHtmlFile.name.replace(".", """(\.\d)?\.""").toRegex()
      outputDirectory.walk().forEach {
        val relative = it.relativeTo(outputDirectory)
        if (!fileMap.containsKey(relative.toString()) && !relative.toString().matches(inputFileNameRegex)) {
          logger.info("Deleting $it", Flag.FILE_OPERATION)
          it.deleteExisting()
        }
      }

      fileMap.forEach { (relativePath, info) ->
        val outputPath = outputDirectory.resolve(relativePath)
        if (!outputPath.exists() || info.fileSize != outputPath.fileSize()) {
          val sourceFile = Paths.get(info.path)
          outputPath.deleteIfExists()
          outputPath.createParentDirectories()
          if (copyFiles) {
            logger.info("Copying $sourceFile to $outputPath", Flag.FILE_OPERATION)
            sourceFile.copyTo(outputPath, true)
            outputPath.setLastModifiedTime(sourceFile.getLastModifiedTime())
          } else {
            logger.info("Linking $outputPath to $sourceFile", Flag.FILE_OPERATION)
            outputPath.softOrHardLink(sourceFile)
          }
        }
      }

      passages[modsPassageName]?.let { modsPassage ->
        logger.info("Building mods passage", Flag.LOAD_DEBUG)
        val newContents = when {
          modLoadOrder.isEmpty() -> ""
          else -> modLoadOrder.joinToString("\n") { it.name }
        }
        passages[modsPassageName] = modsPassage.withContent(newContents)
      }

      passages[modsEnabledPassageName]?.let { modsEnabledPassage ->
        logger.info("Building mods enabled passage", Flag.LOAD_DEBUG)
        val newContents = "(MODDED)"
        passages[modsEnabledPassageName] = modsEnabledPassage.withContent(newContents)
      }

      passages[modsButtonPassageName]?.let { modsButtonPassage ->
        logger.info("Building mods button passage", Flag.LOAD_DEBUG)
        val newContents = """(display:"mod list")"""
        passages[modsButtonPassageName] = modsButtonPassage.withContent(newContents)
      }

      val varPassage = TweePassage(modsVariablePassageName, "header", "").apply {
        contents = htmlEscape(
          $$"""
        (set:$enabled_mods to (dm:$${
          modLoadOrder.joinToString(",") {
            """"${it.name}",(dm:"name","${it.name}","version","${it.version}","author","${it.author}")"""
          }
        }))(set:$mod_enabled to (macro:str-type _name, ...codehook-type _hooks, [(set:_enabled to 1st of _hooks)(set:_not_enabled to 2nd of (_hooks + (a:[])))(out:)[(if:(dmnames:$enabled_mods) contains _name)[_enabled](else:)[_not_enabled]]]))(set:$mod_not_enabled to (macro:str-type _name, codehook-type _hook, [(out:)[($mod_enabled:_name, [], _hook)]]))
      """.trimIndent())
      }
      passages[modsVariablePassageName] = varPassage.toHtmlPassage()

      logger.info("Writing modded html", Flag.LOAD_DEBUG)
      val scriptElement = document.scriptElement ?: ScriptElement.create().also {
        logger.info("No twine user script found in html, creating a new one", Flag.LOAD_DEBUG)
        val passageTag = passages.values.first().tag
        gameText = gameText.replace(passageTag, it.full + passageTag)
      }

      val startScript = Regex.escape(scriptElement.tag).toRegex()
      val endScript = Regex.escape(scriptElement.endTag).toRegex()
      val startPassages = """(?<!</tw-passagedata>)<tw-passagedata\b""".toRegex()
      val endPassages = """</tw-passagedata>(?!<tw-passagedata\b)""".toRegex()
      val outputHtmlFile = outputDirectory.resolve(inputHtmlFile.name)
      logger.info("Keeping ${Settings.keepOldFiles} files", Flag.LOAD_DEBUG)
      (9 downTo Settings.keepOldFiles).forEach {
        val file = outputDirectory.resolve(outputHtmlFile.name.replace(".html", ".$it.html"))
        if (file.exists()) {
          logger.info("Deleting ${file.name}", Flag.FILE_OPERATION)
          file.deleteExisting()
        }
      }
      (Settings.keepOldFiles downTo 1).forEach {
        val oldFile = outputDirectory.resolve(outputHtmlFile.name.replace(".html", ".$it.html"))
        if (oldFile.exists()) {
          val newFile = outputDirectory.resolve(outputHtmlFile.name.replace(".html", ".${it + 1}.html"))
          logger.info("Moving ${oldFile.name} to ${newFile.name}", Flag.FILE_OPERATION)
          oldFile.moveTo(newFile)
        }
      }
      if (Settings.keepOldFiles > 0) {
        if (outputHtmlFile.exists()) {
          val newFile = outputDirectory.resolve(outputHtmlFile.name.replace(".html", ".1.html"))
          logger.info("Moving ${outputHtmlFile.name} to ${newFile.name}", Flag.FILE_OPERATION)
          outputHtmlFile.moveTo(newFile)
        }
      }
      logger.info("Writing $outputHtmlFile")
      outputHtmlFile.bufferedWriter().use { writer ->
        Replacer.replace(
          gameText,
          listOf(
            ReplacementFromTo(
              startScript,
              endScript,
              sequenceOf(scriptElement.tag, scriptElement.contents, *scripts.toTypedArray(), scriptElement.endTag)
            ) {
              logger.info("Found script element, appending new scripts", Flag.LOAD_DEBUG)
            },
            ReplacementFromTo(startPassages, endPassages, passages.values.asSequence().map(HTMLPassage::full)) {
              when (it) {
                ReplacingStatus.InMatch -> {
                  logger.info("Found start of passages, replacing with new passages", Flag.LOAD_DEBUG)
                }

                ReplacingStatus.AfterMatch -> {
                  logger.info("Found end of passages, resuming normal writing", Flag.LOAD_DEBUG)
                }

                else -> {}
              }
            },
          ),
          writer::appendLine
        )
      }

      // write results file
      rootDir.resolve("mod_results.txt").bufferedWriter().use { writer ->
        logger.info("Writing results file", Flag.FILE_OPERATION)
        writer.appendLine("Mods loaded:")

        modLoadOrder.map(UnpackedMod::toString).forEach(writer::appendLine)

        if (errors.isNotEmpty()) {
          writer.newLine()
          writer.appendLine("Overlaps:")

          errors.forEach { (modName, conflictList) ->
            writer.appendLine("$modName: ${conflictList.joinToString()}")
          }
        }

        mods.filter { it.metadataReadFailure != null }.forEach { mod ->
          val msg = "Warning: Failed to read mod metadata for ${mod.name}: ${mod.metadataReadFailure}"
          logger.warn(msg)
          writer.appendLine(msg)
        }

        logger.info("Finishing results file", Flag.LOAD_DEBUG)
      }

      logger.info("\nDone!")

      return errors
    } finally {
      loading = false
    }
  }

  /**
   * Initialize this processor with the given HTML file
   */
  fun initializeHtml(path: Path) {
    document = parsePath(path)
    gameText = document.outerHtml()
    passages.clear()
    passages.putAll(document.htmlPassages)
    passageMods.clear()
    passageMods.putAll(passages.keys.associateWith { mutableSetOf(baseGame.name) })
  }

  fun processTweeFile(currentMod: String, text: String) {
    text.tweePassages.forEach { tweePassage ->
      var passage = tweePassage

      data class Message(val str: String, val flag: Flag, val indent: Int = 0)
      val messages = mutableListOf<Message>()

      logger.info("Processing ${passage.name}", Flag.LOAD_DEBUG)

      if (passage.tags.contains("around")) {
        // this passage uses AOP, apply as around advice
        val existing = passages[passage.name] ?: run {
          logger.info("${passage.name}", 2)
          logger.info("Passage is marked as around advice but no existing passage of that name exists. Dropping.", 3)
          return@forEach
        }

        val destPassage = HTMLPassage(
          existing.name.value + "-aop-" + UUID.randomUUID(),
          existing.attributes + ("tags" to ""), // tags will be applied to the wrapper passage
          existing.contents
        )
        // record the original's new name if we're first to around it, otherwise we're arounding another around
        if (aroundedPassages[existing.name] == null) {
          logger.info("Computing around advice", Flag.LOAD_DEBUG)
          aroundedPassages[existing.name] = destPassage.name
          // Move the mods list for that passage to its new name so if anyone else overwrites it, it'll show properly in the log
          passageMods[destPassage.name] = passageMods[passage.name] ?: mutableSetOf()
          passageMods.remove(passage.name)
        }
        passages[destPassage.name] = destPassage

        // hide the around tag, add tags from wrapped passage
        val wrapperPassage = passage.withTags(tags = passage.tags.filter { it != "around" } + existing.tags)
        val wrapperHtml = if (document.supportsXLoweAroundAttribute) {
          val attributes = wrapperPassage.toHtmlPassage().attributes + ("xlowe-around" to destPassage.name.value)
          HTMLPassage(wrapperPassage.name.value, attributes, wrapperPassage.contents)
        } else {
          wrapperPassage.contents = "(set:const-type _around to &quot;${destPassage.name.value}&quot;)" + wrapperPassage.contents
          wrapperPassage.toHtmlPassage()
        }
        passages[wrapperPassage.name] = wrapperHtml

        messages.add(Message("Advising existing passage", Flag.OVERWRITTEN_PASSAGE))
      } else {
        //if passage was arounded, replace the displaced passage instead of the around passage
        aroundedPassages[passage.name]?.let {
          messages.add(Message("Overwriting displaced: $it", Flag.OVERWRITTEN_PASSAGE))
          passage = passage.withName(it)
        }
        // normal passage, replace or add
        val htmlPassage = passage.toHtmlPassage()

        when (passages[passage.name]) {
          null -> messages.add(Message("New passage", Flag.NEW_PASSAGE))
          else -> {
            messages.add(Message("Overwriting:", Flag.OVERWRITTEN_PASSAGE))
            passageMods[passage.name]?.let { overwritten ->
              overwritten.forEach {
                messages.add(Message(it, Flag.OVERWRITTEN_PASSAGE, 1))
              }
            }
          }
        }

        passages[passage.name] = htmlPassage
      }

      if (messages.any { it.flag.setting() }) {
        logger.info("${passage.name}", 2)
        messages.forEach { logger.info(it.str, 3 + it.indent, it.flag) }
      }

      passageMods.getOrPut(passage.name, ::mutableSetOf).add(currentMod)
    }
  }
}
