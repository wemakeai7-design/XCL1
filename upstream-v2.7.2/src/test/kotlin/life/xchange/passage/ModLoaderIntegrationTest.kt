package life.xchange.passage

import life.xchange.DummySettingsSaver
import life.xchange.model.mod.PassageName
import life.xchange.ModProcessor
import life.xchange.db.ModDatabase
import life.xchange.logging.Logger
import life.xchange.settings.SettingsProvider
import life.xchange.settings.SettingsSaver
import life.xchange.upsertBaseGame
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.nio.file.Files
import java.nio.file.Path
import kotlin.getValue
import kotlin.io.path.bufferedWriter

class ModLoaderIntegrationTest {
  val testModule = module {
    single { SettingsProvider() }
    single<SettingsSaver> { DummySettingsSaver(get()) }
  }

  @BeforeEach
  fun setup() {
    startKoin {
      modules(testModule)
    }
  }

  @AfterEach
  fun teardown() {
    stopKoin()
  }

  @Test
  fun `add passage`() {
    val processor = ModProcessor(Logger({}))
    processor.initializeHtml(tempFile)
    processor.processTweeFile("FakeMod", """
      :: new passage
      This is a new passage
    """.trimIndent())
    val outputPassages = processor.passagesView
    Assertions.assertEquals(2, outputPassages.size)
    Assertions.assertEquals("This is an existing passage", outputPassages[PassageName("existing passage")]!!.contents.trim())
    Assertions.assertEquals("This is a new passage", outputPassages[PassageName("new passage")]!!.contents.trim())
  }

  @Test
  fun `replace passage`() {
    val processor = ModProcessor(Logger({}))
    processor.initializeHtml(tempFile)
    processor.processTweeFile("FakeMod", """
      :: existing passage
      This is a replaced passage
    """.trimIndent())
    val outputPassages = processor.passagesView
    Assertions.assertEquals(1, outputPassages.size)
    Assertions.assertEquals("This is a replaced passage", outputPassages[PassageName("existing passage")]!!.contents.trim())
  }

  @Test
  fun `around advice uses legacy around prefix before X-Lowe 4_5`() {
    testUsesLegacyAround(tempFile, $$"(if:$some_condition)[(display:_around)]")
  }

  @Test
  fun `around advice uses legacy around prefix for X-Lowe 4_5_0`() {
    testUsesLegacyAround(tempXlowe45File, $$"(if:$some_condition)[(display:_around)]")
  }

  @Test
  fun `around advice uses xlowe-around attribute for X-Lowe 4_5_1`() {
    val aroundPassageText = $$"(if:$some_condition)[(display:_around)]"

    val processor = ModProcessor(Logger({}))
    processor.initializeHtml(tempXlowe451File)
    processor.processTweeFile("FakeMod", """
      :: $existingPassageName [around]
      $aroundPassageText
    """.trimIndent())
    val outputPassages = processor.passagesView
    Assertions.assertEquals(2, outputPassages.size)
    val wrapped = outputPassages.filter { it.key.value != existingPassageName }.values.single()
    val wrapper = outputPassages[PassageName(existingPassageName)]!!
    Assertions.assertEquals(existingPassageText, wrapped.contents.trim())
    Assertions.assertEquals(emptyList<String>(), wrapped.tags)
    Assertions.assertEquals(aroundPassageText, wrapper.contents.trim())
    Assertions.assertEquals(wrapped.name.value, wrapper.attributes["xlowe-around"])
    Assertions.assertEquals(existingPassageTags, wrapper.tags)
  }

  companion object {
    @JvmStatic
    val tempFile: Path by lazy { Files.createTempFile("temp", "xchange").apply { toFile().deleteOnExit() } }
    @JvmStatic
    val tempXlowe45File: Path by lazy { Files.createTempFile("temp", "xchange").apply { toFile().deleteOnExit() } }
    @JvmStatic
    val tempXlowe451File: Path by lazy { Files.createTempFile("temp", "xchange").apply { toFile().deleteOnExit() } }

    const val existingPassageName = "existing passage"
    const val existingPassageText = "This is an existing passage"
    @JvmStatic
    val existingPassageTags = listOf("sometag")

    fun tempFileText(format: String, formatVersion: String) = """
      <tw-storydata format="$format" format-version="$formatVersion">
        <tw-passagedata pid="1" name="$existingPassageName" tags="${existingPassageTags.joinToString(" ")}">
          $existingPassageText
        </tw-passagedata>
      </tw-storydata>
    """.trimIndent()

    fun testUsesLegacyAround(htmlFile: Path, aroundPassageText: String, modName: String = "FakeMod") {
      val processor = ModProcessor(Logger({}))
      processor.initializeHtml(htmlFile)
      processor.processTweeFile(modName, """
        :: $existingPassageName [around]
        $aroundPassageText
      """.trimIndent())
      val outputPassages = processor.passagesView
      Assertions.assertEquals(2, outputPassages.size)
      val wrapped = outputPassages.filter { it.key.value != existingPassageName }.values.single()
      val wrapper = outputPassages[PassageName(existingPassageName)]!!

      Assertions.assertEquals(existingPassageText, wrapped.contents.trim())
      Assertions.assertEquals(emptyList<String>(), wrapped.tags)

      Assertions.assertEquals("""
        (set:const-type _around to &quot;${wrapped.name.value}&quot;)$aroundPassageText
      """.trimIndent(), wrapper.contents.trim())
      Assertions.assertEquals(existingPassageTags, wrapper.tags)
      Assertions.assertNull(wrapper.attributes["xlowe-around"])
    }

    @JvmStatic
    @BeforeAll
    fun setupBaseGame() {
      tempFile.bufferedWriter().use { writer ->
        writer.append(tempFileText("harlowe", "3.3.9"))
      }
      tempXlowe45File.bufferedWriter().use { writer ->
        writer.append(tempFileText("X-Lowe", "4.5.0"))
      }
      tempXlowe451File.bufferedWriter().use { writer ->
        writer.append(tempFileText("X-Lowe", "4.5.1"))
      }
      ModDatabase.init("mem:test", 0, 0)
      transaction { upsertBaseGame() }
    }
  }
}
