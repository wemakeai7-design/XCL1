package life.xchange.server

import life.xchange.settings.SettingsProvider
import life.xchange.DummySettingsSaver
import life.xchange.setBaseFile
import life.xchange.settings.Settings
import life.xchange.settings.SettingsSaver
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.koin.test.KoinTest
import org.koin.test.inject
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.io.path.writeText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals

class ServerTest : KoinTest {
  val testModule = module {
    single { GameServer() }
    single { SettingsProvider() }
    single<SettingsSaver> { DummySettingsSaver(get()) }
  }

  val server: GameServer by inject()

  @BeforeEach
  fun setup() {
    startKoin {
      modules(testModule)
    }

    val testHtmlFile = Files.createTempFile("test-game-", ".html").apply {
      toFile().deleteOnExit()
      writeText("""
        <html>
          <body>
            <tw-storydata>
              <tw-passagedata pid="1" name="Start" tags="">Hello</tw-passagedata>
            </tw-storydata>
            <script role="script" id="twine-user-script" type="text/twine-javascript"></script>
          </body>
        </html>
      """.trimIndent())
    }

    setBaseFile(testHtmlFile, 0, 0) { "mem:test" }
  }

  @AfterEach
  fun teardown() {
    server.stop()

    stopKoin()
  }

  @Test
  fun `test server uri`() {
    Settings.serverPort = 9999
    Settings.openServerToLAN = false
    assertEquals("http://localhost:9999", server.uri.toString())

    // We can't easily test LAN IP because it depends on the machine,
    // but we can check if it's not "localhost" when openServerToLAN is true.
    Settings.openServerToLAN = true
    assertNotEquals("http://localhost:9999", server.uri.toString())
  }

  @Test
  fun `test server start and stop`() {
    assertFalse(server.isRunning)
    var stateChangedToRunning = false
    var stateChangedToStopped = false

    server.addStateChangeListener { running ->
      if (running) stateChangedToRunning = true
      else stateChangedToStopped = true
    }

    assertFalse(stateChangedToRunning)
    assertFalse(stateChangedToStopped)

    server.run()
    assertTrue(server.isRunning)
    assertTrue(stateChangedToRunning)
    assertFalse(stateChangedToStopped)

    server.stop()
    assertFalse(server.isRunning)
    assertTrue(stateChangedToStopped)
  }

  @Test
  fun `test serving html file`() {
    server.run()

    val response = requestString("")

    assertEquals(200, response.statusCode())
    assertTrue(response.body().contains("Hello"))
  }

  @Test
  fun `test 404 for unknown file`() {
    server.run()

    val response = requestString("non-existent.js")

    assertEquals(404, response.statusCode())
  }

  fun requestString(path: String): HttpResponse<String> = HttpClient.newBuilder().build().send(
    HttpRequest.newBuilder()
      .uri(server.uri.resolve("/$path"))
      .build(),
    HttpResponse.BodyHandlers.ofString()
  )
}