package life.xchange.db

import life.xchange.compatibility.ModRelationship
import life.xchange.compatibility.Version
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.SizedCollection
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer.OrderAnnotation
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull

@TestMethodOrder(OrderAnnotation::class)
class ModDatabaseTest {
  @Test
  @Order(1)
  fun `create mod`() {
    transaction {
      assertEquals(0, UnpackedMod.count())

      UnpackedMod.new {
        name = MOD_NAME
        author = MOD_AUTHOR
        version = modVersion
        enabled = false
      }
    }

    findMod { mod ->
      assertNotNull(mod)
      assertEquals(MOD_NAME, mod.name)
      assertEquals(MOD_AUTHOR, mod.author)
      assertEquals(modVersion, mod.version)
      assertFalse(mod.enabled)
    }
  }

  @Test
  @Order(2)
  fun `create file`() {
    findMod {
      assertNotNull(it)
      assertEquals(0, UnpackedModFile.count())

      UnpackedModFile.new {
        mod = it
        path = FILE_PATH
      }

      val files = it.files

      assertEquals(1, files.count())
      assertEquals(FILE_PATH, files.single().path)
    }
  }

  @Test
  @Order(3)
  fun `create passage`() {
    findMod {
      assertNotNull(it)
      assertEquals(0, UnpackedModPassage.count())

      UnpackedModPassage.new {
        mod = it
        name = PASSAGE_NAME
        tags = listOf()
      }

      val passages = it.passages

      assertEquals(1, passages.count())
      assertEquals(PASSAGE_NAME, passages.single().name)
    }
  }

  @Test
  @Order(4)
  fun `create reference`() {
    findMod {
      assertNotNull(it)
      assertEquals(0, ModReference.count())

      ModReference.new {
        mod = it
        otherModName = REFERENCED_NAME
        relationship = ModRelationship.COMPATIBLE
      }

      val references = it.references

      assertEquals(1, references.count())
      assertEquals(REFERENCED_NAME, references.single().otherModName)
    }
  }

  @Test
  @Order(5)
  fun `create profile`() {
    findMod {
      assertNotNull(it)
      assertEquals(0, ModProfile.count())

      transaction {
        ModProfile.new {
          name = PROFILE_NAME
          mods = SizedCollection(listOf(it))
        }
      }

      val profiles = it.profiles

      assertEquals(1, profiles.count())
      assertEquals(PROFILE_NAME, profiles.single().name)

      assertEquals(1, profiles.single().mods.count())
      assertEquals(it, profiles.single().mods.single())
    }
  }

  @Test
  @Order(6)
  fun `delete mod`() {
    transaction {
      assertEquals(1, UnpackedMod.count())
      assertEquals(1, UnpackedModFile.count())
      assertEquals(1, UnpackedModPassage.count())
      assertEquals(1, ModReference.count())
      assertEquals(1, ModProfile.count())
      assertEquals(1, ModProfileMods.selectAll().count())
    }

    findMod { it?.delete() }

    transaction {
      assertEquals(0, UnpackedMod.count())
      assertEquals(0, UnpackedModFile.count())
      assertEquals(0, UnpackedModPassage.count())
      assertEquals(0, ModReference.count())
      assertEquals(1, ModProfile.count())
      assertEquals(0, ModProfileMods.selectAll().count())
    }
  }

  companion object {
    private const val MOD_NAME = "Test Mod"
    private const val REFERENCED_NAME = "Other Mod"
    private const val MOD_AUTHOR = "Author"
    private const val PASSAGE_NAME = "Mod Passage"
    private const val FILE_PATH = "Mod File"
    private const val PROFILE_NAME = "Profile"
    private val modVersion = Version("1.0")

    private fun findMod(block: (UnpackedMod?) -> Unit = {}): UnpackedMod? =
      transaction { UnpackedMod.find { UnpackedMods.name eq MOD_NAME }.singleOrNull().also(block) }

    @JvmStatic
    @BeforeAll
    fun setupBaseGame() {
      ModDatabase.init("mem:test", 0, 0)
    }
  }
}