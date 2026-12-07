package life.xchange.compatibility

import life.xchange.baseGame
import life.xchange.db.*
import life.xchange.findBaseGameVersion
import life.xchange.htmlPassages
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.dao.with
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.nio.file.Path

class Checker(private val baseGameVersion: String?) {
  constructor(inputPath: Path) : this(findBaseGameVersion(inputPath.htmlPassages))

  companion object {
    const val CHILDREN_TEXT = ":::::"
    const val CHILDREN_SEPARATOR = ";;;;;"

    fun checkModCompatibility(baseGameVersion: String?) =
      Checker(baseGameVersion).checkModCompatibility()

    @Throws(CircularLoadOrderException::class)
    fun topologicalSort(mods: Iterable<UnpackedMod>): List<UnpackedMod> {
      val loadsAfter = mods.sortedBy(UnpackedMod::name).associateWith { setOf<UnpackedMod>() }.toMutableMap()

      mods.forEach { mod ->
        mod.references.filter { it.relationship != ModRelationship.INCOMPATIBLE }.forEach { other ->
          mods.filter(other.otherModName::equivalentTo).forEach { otherMod ->
            when (other.order) {
              ModLoadOrder.AFTER -> loadsAfter.compute(mod) { _, set -> (set ?: setOf()) + otherMod }
              ModLoadOrder.BEFORE -> loadsAfter.compute(otherMod) { _, set -> (set ?: setOf()) + mod }
              else -> {}
            }
          }
        }
      }

      val order = mutableListOf(baseGame)
      val orderSet = mutableSetOf(baseGame)
      while (loadsAfter.isNotEmpty()) {
        val next = loadsAfter.entries.firstOrNull { (_, set) -> (set - orderSet).isEmpty() }
        if (next != null) {
          order.add(next.key)
          orderSet.add(next.key)
          loadsAfter.remove(next.key)
        } else {
          throw CircularLoadOrderException()
        }
      }

      return order
    }
  }

  private val errors = mutableMapOf<String, List<String>>()

  private fun addError(key: String, msg: String) {
    errors.compute(key) { _, list -> list?.plusElement(msg) ?: listOf(msg) }
  }

  fun checkModCompatibility(): Map<String, List<String>> {
    if (baseGameVersion == null) {
      val msg = "Unable to determine the base game version - The Mod Loader may be out of date. " +
          "Mods will not be checked for compatibility with the base game."
      addError("Overall", msg)
    }

      transaction {
        val activeMods = UnpackedMod.find { UnpackedMods.enabled eq true }
        val modsByName = activeMods.associateBy { it.name }

        activeMods.forEach { mod ->
          if (baseGameVersion?.let { mod.baseGameVersion?.matchesVersion(it)?.not() } == true) {
            val msg = "Does not support base game version $baseGameVersion (requires ${mod.baseGameVersion})"
            addError(mod.name, msg)
          }

          mod.references.forEach {
            when (it.relationship) {
              ModRelationship.REQUIRED -> {
                val equivalence: ModEquivalence? = modsByName.values.firstNotNullOfOrNull(it.otherModName::equivalenceTo)
                var msg: String? = null
                when (val otherMod = modsByName[it.otherModName]) {
                  null -> when (equivalence) {
                    null -> msg = "Requires another mod named ${it.otherModName}, which could not be found"
                    else -> when (val version = equivalence.reference.versionSpec?.exactly) {
                      null -> msg = "Requires version ${it.versionSpec} of ${it.otherModName}. ${equivalence.mod.name} is equivalent, but does not specify to which version."
                      else -> {
                        val actualVersion = Version(version)
                        if (it.versionSpec?.matchesVersion(actualVersion) == false) {
                          msg = "Requires version ${it.versionSpec} of ${it.otherModName}, but an equivalent to version $actualVersion is loaded (${equivalence.mod.name} version ${equivalence.mod.version})"
                        }
                      }
                    }
                  }
                  else -> {
                    val actualVersion = otherMod.version
                    if (it.versionSpec?.matchesVersion(actualVersion) == false) {
                      msg =
                        "Requires version ${it.versionSpec} of ${otherMod.name}, but version $actualVersion is loaded"
                    }
                  }
                }
                if (msg != null) {
                  addError(mod.name, msg)
                }
              }

              ModRelationship.COMPATIBLE -> {
                val actualVersion = modsByName[it.otherModName]?.version
                if (it.versionSpec?.matchesVersion(actualVersion) == false) {
                  addError(
                    mod.name,
                    "Is compatible with version ${it.versionSpec} of ${it.otherModName}, but version $actualVersion is loaded"
                  )
                }
              }

              ModRelationship.INCOMPATIBLE -> {
                val otherMod = modsByName[it.otherModName]
                if (otherMod != null) {
                  val spec = it.versionSpec
                  val actualVersion = otherMod.version
                  val msg = if (spec == null || actualVersion == null) {
                    "Explicitly marked as incompatible with ${it.otherModName}"
                  } else if (spec.matchesVersion(actualVersion)) {
                    "Explicitly marked as incompatible with version $actualVersion of ${it.otherModName}"
                  } else null
                  if (msg != null) {
                    addError(mod.name, msg)
                  }
                }

              }
              ModRelationship.EQUIVALENT -> {
                val otherMod = modsByName[it.otherModName]
                if (otherMod != null) {
                  val spec = it.versionSpec
                  val actualVersion = otherMod.version
                  val msg = when {
                    spec == null && actualVersion == null -> "Marked as equivalent to ${it.otherModName}"
                    actualVersion == null -> "Marked as equivalent to version $spec of ${it.otherModName}"
                    spec == null -> "Marked as equivalent to ${it.otherModName} ($actualVersion loaded)"
                    else -> "Marked as equivalent to version $spec of ${it.otherModName} ($actualVersion loaded)"
                  }
                  addError(mod.name, msg)
                }
              }
            }
          }
        }

        determineUnresolvedConflicts().groupBy(ModConflict::modA).forEach { (mod, conflictList) ->
          conflictList.groupBy(ModConflict::modB).forEach { (otherMod, list) ->
            addError(mod, "Overlaps with $otherMod$CHILDREN_TEXT${list.joinToString(CHILDREN_SEPARATOR) { it.passage }}.")
          }
        }
      }

    return errors
  }

  /**
   * Get all the passages that at least two mods have without 'around'
   *
   * @return a map of passage names to a collection of the mods that specify that passage
   */
  private fun findPotentiallyConflictingPassages(): Map<String, Iterable<UnpackedMod>> {
    val enabled = UnpackedMods.enabled eq true
    val notBaseGame = UnpackedMods.id neq 0
    val notAround = not(stringLiteral("around") eq anyFrom(UnpackedModPassages.tags))
    val nameHasMultipleMods = UnpackedModPassages.name inSubQuery UnpackedModPassages.innerJoin(UnpackedMods)
      .select(UnpackedModPassages.name)
      .where(enabled and notAround and notBaseGame)
      .groupBy(UnpackedModPassages.name)
      .having { UnpackedModPassages.mod.count() greater 1 }

    return UnpackedModPassage.wrapRows(
      UnpackedModPassages.innerJoin(UnpackedMods).selectAll()
        .where(enabled and notAround and notBaseGame and nameHasMultipleMods)
        .orderBy(UnpackedModPassages.name to SortOrder.ASC, UnpackedMods.name to SortOrder.ASC)
    )
      .with(UnpackedModPassage::mod)
      .groupBy({ it.name }, { it.mod })
  }

  /**
   * Check all the mods for each passage against each other. If neither specifies compatibility, it's a conflict.
   *
   * @return a set of ModConflicts representing each pair of mods that conflict on a passage name
   */
  private fun determineUnresolvedConflicts(): Set<ModConflict> = buildSet {
    findPotentiallyConflictingPassages().forEach { (passage, mods) ->
      val toCheck = mods.toMutableSet()
      mods.forEach { mod ->
        toCheck -= mod
        toCheck.forEach { otherMod ->
          val modSpecifiesCompatibility =
            mod.references.any { it.isCompatible && it.otherModName.equivalentTo(otherMod) }
          val otherSpecifiesCompatibility =
            otherMod.references.any { it.isCompatible && it.otherModName.equivalentTo(mod) }

          if (!modSpecifiesCompatibility && !otherSpecifiesCompatibility) {
            add(ModConflict(mod.name, otherMod.name, passage))
          }
        }
      }
    }
  }

  class ModConflict(val modA: String, val modB: String, val passage: String) {
    override fun equals(other: Any?): Boolean = when {
      other !is ModConflict -> false
      passage != other.passage -> false
      else -> setOf(modA, modB).containsAll(setOf(other.modA, other.modB))
    }

    override fun hashCode(): Int =
      31 * (modA.hashCode() + modB.hashCode()) + passage.hashCode()
  }
}

class CircularLoadOrderException : RuntimeException()
class MissingRequirementsException(val requiredModNames: Collection<String>) : RuntimeException()
