package life.xchange.cli.operations

import life.xchange.*
import life.xchange.cli.operations.Executable.Companion.logger
import life.xchange.compatibility.ModLoadOrder
import life.xchange.db.ModProfile
import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedMods
import life.xchange.rework.ModFileAdder
import life.xchange.server.GameServer
import life.xchange.settings.Settings
import life.xchange.tui.runTui
import life.xchange.ui.theme.Colors
import life.xchange.util.capitalize
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Named
import org.koin.mp.KoinPlatform
import java.text.NumberFormat
import kotlin.io.path.Path
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.notExists
import kotlin.reflect.full.declaredMemberProperties

@Factory
@Named("add")
fun add() = Operation { args ->
  args.map(::Path).forEach { path ->
    logger.info("$path")

    when {
      path.notExists() -> logger.err("File not found")
      else -> ModFileAdder.addModFile(path.toFile(), doConfirm = false, logger = logger)
    }
  }
}

/**
 * Little cheat for myself so I can see what colors the keys in the current LAF resolve to
 */
@Factory
@Named("colors")
fun colors() = Operation {
  Colors::class.declaredMemberProperties.forEach {
    logger.info("${it.name} = ${it.get(Colors)}")
  }
}

@Factory
@Named("compare")
fun compare() = Operation { args ->
  val previousPath = args.getOrNull(0)?.let(::Path)
  val currentPath = args.getOrNull(1)?.let(::Path)

  crashOut(previousPath == null || currentPath == null) { "Two html files are required to compare" }
  compare(previousPath!!, currentPath!!)
}

@Factory
@Named("disable")
fun disable() = Operation { args ->
  transaction {
    UnpackedMod.find { UnpackedMods.name inList args }.filterNot(UnpackedMod::isBaseGame).forEach { mod ->
      logger.info("Disabling ${mod.name}")
      mod.enabled = false
    }
  }
}

@Factory
@Named("enable")
fun enable() = Operation { args ->
  transaction {
    UnpackedMod.find { UnpackedMods.name inList args }.filterNot(UnpackedMod::isBaseGame).forEach { mod ->
      logger.info("Enabling ${mod.name}")
      mod.enabled = true
    }
  }
}

@Factory
@Named("info")
fun info() = Operation { args ->
  fun String.count(num: Number): String {
    val format = NumberFormat.getIntegerInstance()
    return "${format.format(num)} $this${if (num.toInt() > 1) "s" else ""}"
  }
  transaction {
    val modList = when {
      args.isEmpty() -> listOf(baseGame)
      else -> args.mapNotNull { UnpackedMod.find { UnpackedMods.name eq it }.singleOrNull() }
    }
    modList.forEach { mod ->
      logger.info(mod.name)
      when (val failure = mod.metadataReadFailure) {
        null -> {
          listOfNotNull(
            "No metadata provided".takeIf { mod.version == null },
            mod.author?.let { "By $it" },
            mod.version?.let { "Version $it" },
            mod.baseGameVersion?.let { "For base game version $it" },
          ).forEach { logger.info(it, 1) }
        }
        else -> {
          logger.info("Failed to read metadata", 1)
          logger.info(failure, 1)
        }
      }
      mod.files.filterNot { it.isSpecial }.takeUnless { it.isEmpty() }?.let { logger.info("file".count(it.size), 1) }
      mod.passages.takeUnless { it.empty() }?.let { logger.info("passage".count(it.count()), 1) }
      mod.references.groupBy { it.relationship }.forEach { (relationship, references) ->
        logger.info("${relationship.name.lowercase().capitalize()} Mods", 1)
        references.forEach { ref ->
          logger.info(buildString {
            append(ref.otherModName)
            if (ref.versionSpec != null) append(" version ${ref.versionSpec}")
            ref.order?.takeUnless(ModLoadOrder.ANY::equals)?.let { append(" - load $it") }
            if (ref.isManual) append(" (manual)")
          }, 2)
        }
      }
    }
  }
}

@Factory
@Named("load")
fun load() = Operation {
  ModProcessor(logger).loadMods(htmlFile, moddedDir)
}

@Factory
@Named("query")
fun query() = Operation {
  logger.info("* means the mod is enabled")
  transaction {
    UnpackedMod.all().sorted().forEach { mod ->
      logger.info(buildString {
        append(if (mod.enabled) " * " else "   ")
        append("'${mod.name}'")
        mod.version?.let { append(" version $it") }
        mod.author?.let { append(" by $it") }
      })
    }
  }
}

@Factory
@Named("recover")
fun recover() = Operation {
  ModFileAdder.processBaseGame(logger = logger)
  unpackedDir.listDirectoryEntries().forEach {
    ModFileAdder.restoreUnpackedMod(it, logger = logger)
  }
  logger.info("All done!")
}

@Factory
@Named("refresh")
fun refresh() = Operation {
  ModFileAdder.processBaseGame(logger = logger)
  ModFileAdder.refreshAllModInfo(logger = logger)
}

@Factory
@Named("remove")
fun remove() = Operation { args ->
  transaction {
    val mods = UnpackedMod.find { UnpackedMods.name inList args }.filterNot(UnpackedMod::isBaseGame)

    ModFileAdder.removeMods(mods, doConfirm = false, logger = logger)
  }
}

@Factory
@Named("serve")
fun serve() = Operation {
  val server = KoinPlatform.getKoin().get<GameServer>()
  val profiles = when {
    Settings.serveProfiles -> transaction { ModProfile.all().map(ModProfile::name).toTypedArray() }
    else -> emptyArray()
  }

  watchUnpacked(logger)

  logger.info("Building modded game...")
  server.run(logger, profiles = profiles)
  logger.info("Serving modded game at ${server.uri}, press Ctrl+C to stop")
}

@Factory
@Named("textui")
fun textui() = Operation {
  runTui()
}