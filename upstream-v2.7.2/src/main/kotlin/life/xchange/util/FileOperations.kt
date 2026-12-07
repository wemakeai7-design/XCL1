package life.xchange.util

import com.sun.nio.file.ExtendedWatchEventModifier
import life.xchange.carefully
import life.xchange.logging.Logger
import life.xchange.logging.printLnLogger
import life.xchange.settings.Settings
import java.io.*
import java.nio.file.*
import java.nio.file.StandardWatchEventKinds.*
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import kotlin.concurrent.thread
import kotlin.io.path.*

fun Path.extractZipTo(dir: Path, onCopy: (Path) -> Unit = {}) {
  if (exists()) {
    ZipFile(toFile()).extractTo(dir, onCopy)
  }
}

fun ZipFile.extractTo(dir: Path, onCopy: (Path) -> Unit = {}) {
  dir.createDirectories()
  use { zipFile ->
    zipFile.entries().asSequence().filterNot(ZipEntry::isDirectory).forEach { zipEntry ->
      val path = dir.resolve(zipEntry.name)

      zipFile.copyEntryToPath(zipEntry, path)
      onCopy(path.relativeTo(dir))
    }
  }
}

fun ZipFile.copyEntryToPath(entry: ZipEntry, path: Path, replaceExisting: Boolean = true): Long {
  val options: Array<CopyOption> = when {
    replaceExisting -> arrayOf(StandardCopyOption.REPLACE_EXISTING)
    else -> emptyArray()
  }
  return getInputStream(entry).use { Files.copy(it, path, *options) }
}

fun File.download(inputStream: InputStream, onDownloadedBytes: (Long) -> Unit) {
  BufferedInputStream(inputStream).use { input ->
    BufferedOutputStream(FileOutputStream(this)).use { output ->
      val data = ByteArray(1024)
      var downloaded = 0L
      var x: Int

      while (input.read(data, 0, 1024).also { x = it } >= 0) {
        downloaded += x

        onDownloadedBytes(downloaded)

        output.write(data, 0, x)
      }
    }
  }
}

fun Path.setHidden() {
  carefully {
    Files.setAttribute(this, "dos:hidden", true, LinkOption.NOFOLLOW_LINKS)
  }
}

fun Path.walk(): Sequence<Path> = sequence {
  when {
    !exists() -> {}
    isDirectory() -> useDirectoryEntries { seq ->
      seq.sortedBy { it.name.lowercase() }.forEach { path -> yieldAll(path.walk()) }
    }
    else -> yield(this@walk)
  }
}

fun Path.watch(
  logger: Logger = printLnLogger,
  skipDirectories: Boolean = true,
  events: Array<WatchEvent.Kind<*>> = arrayOf(ENTRY_CREATE, ENTRY_MODIFY, ENTRY_DELETE),
  block: (WatchEvent<Path>) -> Unit
): WatchService? {
  if (!OS.isWindows) {
    logger.info("The file watcher only meaningfully works on Windows right now, sadface", Logger.Flag.FILE_OPERATION)
    return null
  }
  if (bundledBestGuess) {
    logger.info("The jpackage process strips out something the file watcher needs to run right, sadface", Logger.Flag.FILE_OPERATION)
    return null
  }
  val watcher = FileSystems.getDefault().newWatchService()
  thread {
    try {
      register(watcher, events, ExtendedWatchEventModifier.FILE_TREE)
      logger.info("File watcher registered for $this", Logger.Flag.FILE_OPERATION)
      while (true) {
        val key = try {
          watcher.take()
        } catch (_: InterruptedException) {
          break
        }

        key.pollEvents().filterIsInstance<WatchEvent<Path>>().forEach {
          if (skipDirectories && it.context().isDirectory()) return@forEach
          logger.info("Got ${it.kind()} watch event for ${it.context()}", Logger.Flag.FILE_OPERATION)
          block(it)
        }

        if (!key.reset()) break
      }
    } catch (_: ClosedWatchServiceException) {
      logger.debug("Watch service closed for $this", Logger.Flag.FILE_OPERATION)
    } catch (e: Exception) {
      logger.err(e)
    }
    logger.info("Done watching $this", Logger.Flag.FILE_OPERATION)
  }

  return watcher
}

data class FileInfo(val path: String, val fileSize: Long)
fun Path.info() = FileInfo(normalize().toString(), if (exists()) fileSize() else 0)

private var supportsSoftLinks: Boolean? = null

// Try once to make a soft link and save whether the filesystem allowed it or not
fun Path.softOrHardLink(target: Path): Path = when {
  supportsSoftLinks == false || Settings.preferHardLinks -> try {
    createLinkPointingTo(target)
  } catch (e: Exception) {
    when (e) {
      is FileSystemException, is UnsupportedOperationException -> throw LinksUnsupportedException(e)
      else -> throw e
    }
  }
  else -> try {
    createSymbolicLinkPointingTo(target).also { supportsSoftLinks = true }
  } catch (e: Exception) {
    when (e) {
      is FileSystemException, is SecurityException, is UnsupportedOperationException -> {
        supportsSoftLinks = false
        softOrHardLink(target)
      }
      else -> throw e
    }
  }
}

class LinksUnsupportedException(cause: Throwable?) : Exception("File links are not supported on this filesystem", cause)
