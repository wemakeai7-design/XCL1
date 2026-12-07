package life.xchange.server

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import life.xchange.*
import life.xchange.db.*
import life.xchange.logging.Logger
import life.xchange.logging.Logger.Flag
import life.xchange.logging.ThreadNameLogger
import life.xchange.logging.noopLogger
import life.xchange.logging.printLnLogger
import life.xchange.rework.HTMLFileBuilder.buildTo
import life.xchange.settings.Settings
import life.xchange.ui.theme.Colors
import life.xchange.util.helpfulStackTrace
import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.koin.core.annotation.Single
import java.awt.Cursor
import java.awt.Desktop
import java.awt.FlowLayout
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import java.awt.event.MouseEvent
import java.awt.font.TextAttribute
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import javax.swing.JPanel
import kotlin.concurrent.thread
import kotlin.io.path.Path
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.io.path.relativeTo

@Single
class GameServer {
  private var logger: Logger = noopLogger

  val runningMessagePanel: JPanel
    get() = buildPanel {
      layout = FlowLayout(FlowLayout.CENTER, 1, 0)

      text("Serving modded game at ")
      text("$uri") {
        foreground = Colors.textHighlight
        font = font.deriveFont(mapOf(TextAttribute.UNDERLINE to TextAttribute.UNDERLINE_ON))
        scaleFontSize()
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        val browse: (ActionEvent?) -> Unit = { carefully { Desktop.getDesktop().browse(uri) } }
        val copyUri: (ActionEvent?) -> Unit = { carefully {
          Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(uri.toString()), null)
        }}
        componentPopupMenu = popupMenu(
          "Open in default browser" to browse,
          "Copy to clipboard" to copyUri
        )
        onMouse(pressed = {
          if (it.button == MouseEvent.BUTTON1) {
            try {
              Desktop.getDesktop().browse(uri)
            } catch (_: Exception) {
              copyUri(null)
            }
          }
        })
      }
    }

  private var server: HttpServer? = null
  private var handler: Handler? = null
  private val inetAddress: InetSocketAddress
    get() = InetSocketAddress(if (Settings.openServerToLAN) "0.0.0.0" else "localhost", Settings.serverPort)

  @Suppress("HttpUrlsUsage")
  val uri: URI
    get() = URI("http://${if (Settings.openServerToLAN) InetAddress.getLocalHost().hostAddress else "localhost"}:${inetAddress.port}")

  fun interface ServerStateListener {
    fun handleServerState(running: Boolean)
  }

  private val stateChangeListeners = mutableSetOf<ServerStateListener>()

  fun addStateChangeListener(listener: ServerStateListener) {
    stateChangeListeners.add(listener)
  }
  private fun notifyStateChange(state: Boolean) {
    stateChangeListeners.forEach { it.handleServerState(state) }
  }

  val isRunning: Boolean get() = server != null

  fun run(newLogger: Logger = noopLogger, port: Int = Settings.serverPort, vararg profiles: String) {
    logger = newLogger
    logger.info("Creating HTTP server...", Flag.SERVER_DEBUG)
    handler = Handler(logger, *profiles)
    server = HttpServer.create(InetSocketAddress(if (Settings.openServerToLAN) "0.0.0.0" else "localhost", port), 0).apply {
      logger.info("Creating handler...", Flag.SERVER_DEBUG)
      createContext("/", handler)
      executor = null
      logger.info("Starting server...", Flag.SERVER_DEBUG)
      start()
      notifyStateChange(true)
      val baseUri = when {
        Settings.profileToBrowseTo in profiles -> uri.resolve(Settings.profileToBrowseTo + "/")
        else -> uri
      }
      if (Settings.browseAtServerStart) Desktop.getDesktop().browse(baseUri)
    }
  }

  fun stop() {
    server?.stop(0)
    server = null
    handler = null
    notifyStateChange(false)
    logger.info("Server stopped")
  }

  fun rebuild(mod: UnpackedMod) {
    handler?.rebuild(mod)
  }

  private class Handler(logger: Logger, vararg val profiles: String): HttpHandler {
    val logger = ThreadNameLogger(logger)
    val tempFiles = profiles.associateWith(::tempFile) + when {
      profiles.isEmpty() -> emptyMap()
      else -> mapOf("" to tempFile())
    }
    val tempFile: Path = tempFiles.values.firstOrNull() ?: tempFile()

    private fun tempFile(profile: String? = null) = Files.createTempFile("xcl", ".html").apply {
      val profileText = profile?.let { " for profile $it" } ?: ""
      logger.info("Building HTML file$profileText...", Flag.SERVER_DEBUG)
      toFile().deleteOnExit()
      htmlFile.buildTo(this, logger, profile)
    }

    fun rebuild(mod: UnpackedMod) {
      val modProfiles = transaction { mod.profiles.map(ModProfile::name).intersect(profiles.toSet()) }
      if (!mod.enabled && (!Settings.serveProfiles || modProfiles.isEmpty())) return
      logger.info("Rebuilding root path", 1, Flag.SERVER_DEBUG)
      htmlFile.buildTo(tempFile, logger, null)
      modProfiles.forEach { profile ->
        logger.info("Rebuilding profile $profile", 1, Flag.SERVER_DEBUG)
        htmlFile.buildTo(tempFiles[profile] ?: tempFile(profile), logger, profile)
      }
      logger.info("Ready", 1, Flag.SERVER_DEBUG)
    }

    override fun handle(exchange: HttpExchange) {
      thread {
        val request = exchange.requestURI.path.trimStart('/')
        var requestPath = Path(request.lowercase())

        try {
          logger.info("Requesting '$request'", Flag.SERVER_DEBUG)

          val base = requestPath.firstOrNull()?.name?.takeIf(tempFiles::containsKey)?.also {
            requestPath = requestPath.relativeTo(requestPath.first())
          }

          when {
            request.isNotEmpty() && request == base -> {
              val redirect = "$request/"
              logger.info("Redirecting to '$redirect'", 1, Flag.SERVER_DEBUG)
              exchange.responseHeaders.add("Location", redirect)
              exchange.sendResponseHeaders(302, -1)
            }
            requestPath.toString() == "" -> {
              logger.info("Serving html file", 1, Flag.SERVER_DEBUG)
              exchange.sendFile(tempFiles[base] ?: tempFile)
            }

            else -> transaction {
              when (val modFile = UnpackedModFile.wrapRows(
                rows =
                  UnpackedModFiles.innerJoin(UnpackedMods)
                    .selectAll()
                    .where(
                      UnpackedModFiles.path.lowerCase().eq(requestPath.toString()) and when (base) {
                        null -> UnpackedMods.enabled.eq(true)
                        else -> exists(
                          ModProfileMods.innerJoin(ModProfiles).selectAll().where(
                            ModProfiles.name.eq(base) and ModProfileMods.mod.eq(UnpackedMods.id)
                          )
                        )
                      }
                    )
                    .orderBy(UnpackedMods.loadOrder to SortOrder.DESC)
              ).firstOrNull()) {
                null -> {
                  logger.info("Could not find $requestPath", 1, Flag.SERVER_DEBUG)
                  exchange.sendResponseHeaders(404, -1)
                }

                else -> {
                  val file = modFile.file
                  logger.info("Serving '$request' from $file via ${modFile.mod.name}", 1, Flag.SERVER_DEBUG)
                  exchange.sendFile(file)
                }
              }
            }
          }
        } catch (e: Exception) {
          carefully {
            exchange.sendResponseHeaders(500, -1)

            val errorLogger = ThreadNameLogger(printLnLogger + logger)

            errorLogger.err("Error while handling request for $request", 1, Flag.SERVER_DEBUG)

            e.helpfulStackTrace(false) {
              errorLogger.err(it, 2, Flag.SERVER_DEBUG)
            }
          }
        }
      }
    }

    fun HttpExchange.sendFile(path: Path) {
      // if content type for file type *.mjs is not recognized, serve it as text/javascript to enable importing js modules
      responseHeaders["Content-Type"] = Files.probeContentType(path) ?: when (path.extension.lowercase()) {
        "mjs" -> "text/javascript"
        else -> "application/octet-stream"
      }

      val size = Files.size(path)
      logger.info("Sending $size byte file $path", 1, Flag.SERVER_DEBUG)
      sendResponseHeaders(200, size)

      val start = System.currentTimeMillis()
      responseBody.use { Files.copy(path, it) }
      val end = System.currentTimeMillis()

      logger.info("Sent $path in ${end - start}ms", 1, Flag.SERVER_DEBUG)
    }
  }
}