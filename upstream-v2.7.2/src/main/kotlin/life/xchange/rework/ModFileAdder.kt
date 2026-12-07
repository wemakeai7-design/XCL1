package life.xchange.rework

import life.xchange.*
import life.xchange.compatibility.*
import life.xchange.db.*
import life.xchange.logging.Logger
import life.xchange.logging.Logger.Flag
import life.xchange.logging.noopLogger
import life.xchange.logging.printLnLogger
import life.xchange.model.mod.*
import life.xchange.settings.Settings
import life.xchange.ui.ColumnDefinition
import life.xchange.ui.DefinedTable
import life.xchange.ui.DefinedTableModel
import life.xchange.ui.confirm
import life.xchange.util.*
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.dao.Entity
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.awt.Dimension
import java.io.File
import java.nio.file.Path
import java.nio.file.Paths
import javax.swing.BoxLayout
import kotlin.io.path.*
import kotlin.time.Clock

@OptIn(ExperimentalPathApi::class)
object ModFileAdder {
  fun removeMod(mod: UnpackedMod, doConfirm: Boolean = true, logger: Logger): Boolean = transaction {
    if (doConfirm) {
      val profiles = mod.profiles.toList()
      val message = when {
        profiles.isEmpty() -> "Are you sure you want to delete ${mod.name}?"
        else -> "${mod.name} is enabled in ${profiles.size.pluralProfiles}. Are you sure you want to delete it?"
      }
      if (!confirm(message, "Delete?")) return@transaction false
    }

    doRemoveMod(mod, logger)

    mod.delete()

    true
  }

  private val Number.pluralProfiles get() = "$this profile${if (toInt() == 1) "" else "s"}"

  fun removeMods(mods: Collection<UnpackedMod>, doConfirm: Boolean = true, logger: Logger): Boolean =
    mods.isNotEmpty() && transaction {
      if (doConfirm) {
        val modsInProfiles = mods.filterNot { it.profiles.empty() }.associateWith { it.profiles.count() }

        data class DeleteMod(val name: String, val profileCount: Long)
        class DeleteModsTable(private val columns: List<ColumnDefinition<DeleteMod, *>>) : DefinedTable<DeleteMod, DeleteModsTable.TableModel>() {
          override val tableModel = TableModel()
          inner class TableModel : DefinedTableModel<DeleteMod>(columns) {
            override fun loadItems(): List<DeleteMod> = mods.map { DeleteMod(it.name, modsInProfiles[it] ?: 0) }
          }
          init {
            initTableStuff()
          }
        }

        val message: String
        val columns: List<ColumnDefinition<DeleteMod, *>>
        val nameDefinition = ColumnDefinition(DeleteMod::name, String::class.java, "Mod Name", 200)
        val countDefinition = ColumnDefinition(DeleteMod::profileCount, Long::class.java, "Profiles", 50)

        when {
          modsInProfiles.isEmpty() -> {
            message = "Are you sure you want to delete ${mods.size} mods?"
            columns = listOf(nameDefinition)
          }
          else -> {
            message = "Are you sure you want to delete ${mods.size} mods? ${modsInProfiles.size} of them are enabled in profiles."
            columns = listOf(nameDefinition, countDefinition)
          }
        }

        val panel = buildPanel(axis = BoxLayout.PAGE_AXIS) {
          text(message)
          scroll(DeleteModsTable(columns), Dimension(200, 300))
        }

        if (!confirm(panel, "Delete?")) return@transaction false
      }

      mods.forEach {
        doRemoveMod(it, logger)
        it.delete()
      }

      true
    }

  private fun doRemoveMod(mod: UnpackedMod, logger: Logger) {
    logger.info("Removing ${mod.name}")
    mod.baseDirectory.takeIf { it.exists() }?.deleteRecursively()
  }

  fun addModFile(
    file: File,
    skipOverwrite: Boolean = false,
    doConfirm: Boolean = Settings.confirmUpdateMods,
    logger: Logger = printLnLogger,
  ): UnpackedMod? {
    val path = file.toPath()
    Settings.initialModDirectory = path.toAbsolutePath().parent
    val mod = Mod.from(path) ?: error("That's not a mod")

    logger.info("Adding mod ${mod.name} (${path.name})")

    val newDir = mod.baseDirectory

    val existing: UnpackedMod? = transaction { UnpackedMod.find { UnpackedMods.name eq mod.name }.singleOrNull() }

    if (existing != null) {
      if (skipOverwrite || (doConfirm && !confirm("$existing is already loaded. Update it from $path?", "Update?"))) return null
      logger.info("Overwriting ${existing.name}", 1)
    }

    return when (mod) {
      is TweeMod -> addTweeMod(mod, existing, newDir, logger)
      is JSMod -> addJSMod(mod, existing, newDir, logger)
      is ZipMod -> addZipModFile(mod, existing, newDir, logger)
      else -> null
    }.also {
      if (Settings.deleteArchiveOnAdd) carefully(file::delete)
    }
  }

  fun restoreUnpackedMod(directory: Path, logger: Logger = printLnLogger): UnpackedMod {
    val mod = DirectoryMod(directory, ModName(directory.name))

    logger.info("Restoring ${mod.name}")

    val existing = transaction { UnpackedMod.find { UnpackedMods.name eq mod.name }.singleOrNull() }

    return addDirectoryModFile(mod, existing, mod.baseDirectory, logger)
  }

  fun refreshAllModInfo(logger: Logger = noopLogger) {
    transaction {
      UnpackedMod.all().filterNot(UnpackedMod::isBaseGame).sortedBy(UnpackedMod::name).forEach { doModInfoRefresh(it, logger) }
    }
    logger.info(" ")
  }

  private fun Transaction.doModInfoRefresh(unpackedMod: UnpackedMod, logger: Logger = noopLogger) {
    val passages = mutableSetOf<Passage>()

    logger.info("Refreshing ${unpackedMod.name} info...")

    logger.time("Updating files and passages", Flag.REFRESH_DEBUG) {
      updateFiles(unpackedMod, unpackedMod.fileWalker.onEach { path ->
        if (ModFileType.from(path) == ModFileType.TWEE) {
          passages.addAll(
            path.charSetSafeRead().tweePassages
              .onEach { it.filePath = path.relativeTo(unpackedMod.baseDirectory).toString() })
        }
      })
    }

    upsertPassages(unpackedMod, passages)
  }

  private fun updateFiles(unpackedMod: UnpackedMod, files: Sequence<Path> = unpackedMod.fileWalker) {
    val existing = unpackedMod.files.map(UnpackedModFile::path).toSet()
    val currentFiles = files.map { it.relativeTo(unpackedMod.baseDirectory).toString() }.toSet()

    val toRemove = existing - currentFiles
    val toAdd = currentFiles - existing

    UnpackedModFiles.deleteWhere { path inList toRemove }
    toAdd.forEach {
      UnpackedModFile.new {
        mod = unpackedMod
        path = it
      }
    }
  }

  fun processBaseGame(baseGamePath: Path = htmlFile, logger: Logger = noopLogger) {
    logger.info("Refreshing ${baseGame.name} info...")
    val document = logger.time("Parsing base game file", Flag.REFRESH_DEBUG) {
      parsePath(baseGamePath)
    }
    val passages = logger.time("Extracting base game passages", Flag.REFRESH_DEBUG) {
      document.htmlPassages.onEach { it.value.filePath = baseGamePath.toString() }
    }
    val version = logger.time("Finding base game version", Flag.REFRESH_DEBUG) {
      findBaseGameVersion(passages) ?: "UNKNOWN"
    }

    val baseGameInfo = knownBaseGames[document.storyData.ifid] ?: knownBaseGames.values.first()

    transaction {
      baseGame.version = Version(version)
      baseGame.baseGameVersion = VersionSpec(exactly = version)
      baseGame.loversLabId = baseGameInfo.loversLabId
      baseGame.lastUpdate = baseGame.lastUpdate ?: Clock.System.now()

      upsertPassages(baseGame, passages.values)

      logger.time("Updating base game files", Flag.REFRESH_DEBUG) {
        updateFiles(baseGame)
      }
    }
  }

  private fun Path.appendTweeLines(sequence: Sequence<String>) {
    if (!exists()) createFile()
    sequence.dropWhile { !it.startsWith(":: ") }.chunked(1_000).forEach { chunk ->
      appendText(chunk.joinToString("\n") + "\n")
    }
  }

  private fun addMod(modToAdd: Mod, existing: UnpackedMod?, newDir: Path, logger: Logger, updateFiles: Transaction.(UnpackedMod, (Path) -> Unit) -> Unit): UnpackedMod {
    newDir.createDirectories()

    return transaction {
      val unpackedMod = existing ?: UnpackedMod.new { name = modToAdd.name; enabled = Settings.enableModsOnAdd }
      unpackedMod.version = modToAdd.version
      unpackedMod.lastUpdate = Clock.System.now()

      modToAdd.metadata?.let { metadata ->
        unpackedMod.baseGameVersion = metadata.baseGameVersion
        unpackedMod.author = metadata.author
        unpackedMod.loversLabId = metadata.loversLabId

        unpackedMod.loversLabIdOrManual?.let { llId ->
          UnpackedMod.find { UnpackedMods.loversLabId eq llId }.forEach {
            it.lastUpdate = Clock.System.now()
          }
          Settings.manualLLIds.asMap().filterValues { it == llId }.forEach { (name) ->
            UnpackedMod.find { UnpackedMods.name eq name }.forEach {
              it.lastUpdate = Clock.System.now()
            }
          }
        }

        upsertRelationships(unpackedMod, metadata)
      }

      modToAdd.metadataReadFailure?.let { failure ->
        unpackedMod.metadataReadFailure = failure

        logger.warn("Failure reading metadata", 1)
        logger.warn(failure, 2)
      }

      val existingFiles = unpackedMod.files.toMutableSet()

      updateFiles(unpackedMod) { newPath ->
        upsert(existingFiles, newPath.relativeTo(newDir).toString(), { it == path }, UnpackedModFile::new, false) { pathString ->
          mod = unpackedMod
          path = pathString
        }
      }

      existingFiles.forEach(UnpackedModFile::delete)

      commit()

      unpackedMod
    }
  }

  private fun addJSMod(jsMod: JSMod, existing: UnpackedMod?, newDir: Path, logger: Logger): UnpackedMod =
    addMod(jsMod, existing, newDir, logger) { _, unpackFile ->
      newDir.resolve(jsMod.path.name).also { jsFile ->
        logger.info("Copying file", 1)
        jsMod.path.copyTo(jsFile)

        unpackFile(jsFile)
      }
    }

  private fun addTweeMod(tweeMod: TweeMod, existing: UnpackedMod?, newDir: Path, logger: Logger): UnpackedMod =
    addMod(tweeMod, existing, newDir, logger) { unpackedMod, unpackFile ->
      newDir.resolve("twee.twee").also { tweeFile ->
        tweeFile.deleteIfExists()

        logger.info("Writing passages", 1)

        upsertPassages(unpackedMod, tweeMod.passages
          .onEach { it.filePath = tweeFile.relativeTo(newDir).toString() })

        tweeMod.path.charSetSafeLineSequence { tweeFile.appendTweeLines(it) }

        unpackFile(tweeFile)
      }

      tweeMod.metadata?.let { metadata ->
        newDir.resolve("meta.meta").also { metadataFile ->
          logger.info("Extracting metadata", 1)
          metadataFile.outputStream().buffered().use { metadata.streamTo(it) }

          unpackFile(metadataFile)
        }
      }
    }

  private fun addZipModFile(zipMod: ZipMod, existing: UnpackedMod?, newDir: Path, logger: Logger): UnpackedMod =
    addMod(zipMod, existing, newDir, logger) { unpackedMod, unpackFile ->
      val passages = mutableSetOf<Passage>()

      val existingFileInfo = mutableMapOf<String, FileInfo>()
      existing?.walkFiles {
        existingFileInfo[it.relativeTo(existing.baseDirectory).normalize().toString()] = it.info()
      }

      zipMod.withZipFile { zip ->
        zip.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
          val entryPath = newDir.resolve(entry.name)
          when (entryPath.extension.lowercase()) {
            ModFileType.ZIP.extension, ModFileType.XCL.extension -> logger.info("Nested mods are not supported, ignoring ${entry.name}", 1)
            "exe", "msi", "bat", "com", "cmd", "pif", "scr", "ps1", "reg",
            "deb", "rpm", "sh", "",
            "dmg", "app" -> logger.warn("Skipping potentially harmful file ${entry.name}", 1)
            else -> {
              val type = ModFileType.from(entryPath)
              val outPath = when (type) {
                ModFileType.META -> newDir.resolve("meta.meta")
                else -> entryPath
              }
              logger.info("Extracting ${entry.name}", 1)

              val pathKey = outPath.relativeTo(newDir).normalize().toString()
              val existingInfo = existingFileInfo[pathKey]
              val alwaysUpdate = type?.isText == true || Settings.alwaysExtractAllFiles
              val whenChanged = existingInfo == null || entry.size != existingInfo.fileSize

              if (alwaysUpdate || whenChanged) {
                outPath.createParentDirectories()
                zip.copyEntryToPath(entry, outPath)
              } else {
                logger.info("Already exists with same file size, assuming unchanged", 2)
              }

              if (type == ModFileType.TWEE) {
                passages.addAll(zip.charSetSafeRead(entry).tweePassages.onEach { it.filePath = pathKey })
              }

              existingFileInfo.remove(pathKey)

              unpackFile(outPath)
            }
          }
        }
      }

      existingFileInfo.forEach { (_, info) ->
        Paths.get(info.path).deleteExisting()
      }

      upsertPassages(unpackedMod, passages)
    }

  /**
   * Read information from a directory in .unpacked to restore a mod to the database when things have changed outside our control
   */
  private fun addDirectoryModFile(
    directoryMod: DirectoryMod,
    existing: UnpackedMod?,
    newDir: Path,
    logger: Logger
  ): UnpackedMod =
    addMod(directoryMod, existing, newDir, logger) { unpackedMod, unpackFile ->
      val passages = mutableSetOf<Passage>()

      directoryMod.path.walk().forEach { path ->
        val entryPath = newDir.resolve(path.relativeTo(directoryMod.path))

        if (ModFileType.from(path) == ModFileType.TWEE) {
          passages.addAll(path.charSetSafeRead().tweePassages
            .onEach { it.filePath = path.relativeTo(directoryMod.path).toString() })
        }

        unpackFile(entryPath)
      }

      upsertPassages(unpackedMod, passages)
    }
}

fun <T : Entity<*>, V> Transaction.upsert(
  unpackedMod: UnpackedMod,
  values: Iterator<V>,
  supplier: (UnpackedMod) -> Iterable<T>,
  where: T.(V) -> Boolean,
  create: (T.() -> Unit) -> T,
  doUpdate: Boolean = true,
  update: T.(V) -> Unit = {},
) {
  val existing = supplier(unpackedMod).filterNot { it is ManuallyCreated && it.isManual }.toMutableSet()

  values.forEach { upsert(existing, it, where, create, doUpdate, update) }

  existing.forEach(Entity<*>::delete)
}

fun <T : Entity<*>, V> Transaction.upsert(
  existing: MutableCollection<T>,
  value: V,
  where: T.(V) -> Boolean,
  create: (T.() -> Unit) -> T,
  doUpdate: Boolean = true,
  update: T.(V) -> Unit = {},
) {
  when (val entity = existing.firstOrNull { it.where(value) }) {
    null -> create { update(value) }
    else -> entity.also {
      existing.remove(it)
      if (doUpdate) it.update(value)
    }
  }
}

fun Transaction.upsertPassages(unpackedMod: UnpackedMod, passages: Iterable<Passage>) {
  upsert(unpackedMod, passages.iterator(), UnpackedMod::passages, { it.name.value == name }, UnpackedModPassage::new) {
    mod = unpackedMod
    name = it.name.value
    tags = it.tags
    filePath = it.filePath
  }
}

fun Transaction.upsertRelationships(unpackedMod: UnpackedMod, metadata: ModMetadata) {
  val relationships = mapOf(
    ModRelationship.REQUIRED to metadata.requiredMods,
    ModRelationship.COMPATIBLE to metadata.compatibleMods,
    ModRelationship.INCOMPATIBLE to metadata.incompatibleMods,
    ModRelationship.EQUIVALENT to metadata.equivalentMods,
  ).flatten()

  upsert(unpackedMod, relationships.iterator(), UnpackedMod::references, { otherModName == it.second.name }, ModReference::new) { (rel, ref) ->
    mod = unpackedMod
    otherModName = ref.name
    otherModLoversLabId = ref.loversLabId
    versionSpec = ref.version
    order = when (val order = ref.loadMyMod) {
      null -> ModLoadOrder.AFTER.takeIf { rel == ModRelationship.REQUIRED }
      else -> order
    }
    relationship = rel
  }
}
