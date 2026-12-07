package life.xchange.cli.operations

import life.xchange.cli.operations.Executable.Companion.logger
import life.xchange.cli.operations.Operation.Companion.dispatch
import life.xchange.db.ModProfile
import life.xchange.db.ModProfiles
import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedMods
import life.xchange.util.prettyColumns
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Named

private val modSort: (UnpackedMod) -> String = { if (it.isBaseGame) "" else it.name.lowercase() }

@Factory
@Named("profile")
fun profile(): Operation = Operation { args ->
  dispatch<ProfileAction>(args, { showAll() }) {
    profile().execute(listOf("show") + args)
  }
}

private fun showAll() {
  transaction {
    logger.info("Profiles:")
    ModProfile.all().associate { it.name to "${it.mods.count() - 1} mods" }
      .prettyColumns().forEach { logger.info(it, indent = 1) }
  }
}

fun interface ProfileAction : Executable

@Factory
@Named("show")
fun showProfile() = ProfileAction { args ->
  transaction {
    val profiles = args.toMutableList()
    ModProfile.find { ModProfiles.name inList args }.forEach { profile ->
      profiles -= profile.name
      logger.info(profile)
      profile.mods.sortedBy(modSort).forEach {
        logger.info(it.name, indent = 1)
      }
    }
    profiles.forEach { logger.err("No profile named $it found") }
  }
}

@Factory
@Named("save")
fun saveProfile() = ProfileAction { args ->
  transaction {
    val profileName = args.first()
    val profile =
      ModProfile.find(ModProfiles.name eq profileName).singleOrNull() ?: ModProfile.new { name = profileName }

    profile.mods = UnpackedMod.find(UnpackedMods.enabled eq true)

    logger.info("Saved $profile - ${profile.mods.count() - 1} mods")
  }
}

@Factory
@Named("load")
fun loadProfile() = ProfileAction { args ->
  transaction {
    val name = args.first()
    ModProfile.find { ModProfiles.name eq name }.singleOrNull()?.let { profile ->
      UnpackedMods.update { it[enabled] = false }
      profile.mods.forEach { it.enabled = true }
      logger.info("Loaded $profile")
      profile.mods.sortedBy(modSort).forEach { logger.info(it, indent = 1) }
    } ?: logger.err("No profile named $name found")
  }
}

@Factory
@Named("delete")
fun deleteProfile() = ProfileAction { args ->
  transaction {
    val profiles = args.toMutableList()
    ModProfile.find { ModProfiles.name inList args }.forEach { profile ->
      profile.delete()
      profiles -= profile.name
      logger.info("Deleted $profile")
    }
    profiles.forEach {
      logger.err("No profile named $it found")
    }
  }
}

@Factory
@Named("profile")
fun profileHelp() = HelpOperation {
  mapOf(
    "<blank>" to "list all saved profiles",
    "(show )<name name...>" to "show the mods enabled in the named profile(s)",
    "save <name>" to "save current state as a named profile",
    "load <name>" to "load the named profile",
    "delete <name name...>" to "delete the named profile(s)",
  )
}
