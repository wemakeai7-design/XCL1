package life.xchange.util

import life.xchange.compatibility.Version
import life.xchange.logging.Logger

val versionFinder: VersionFinder = GitGudReleasesAPIVersionFinder()

interface VersionFinder {
  fun getLatestVersion(): Version?
  val latestRelease: Release

  /**
   * Gets the latest release with progress logging.
   * @param logger A function that logs progress messages.
   * @return The latest release.
   */
  fun getLatestReleaseWithLogging(logger: Logger): Release
}

class GitGudReleasesAPIVersionFinder : VersionFinder {
  companion object {
    const val RELEASES_API = "https://gitgud.io/api/v4/projects/19166/releases"
  }

  override fun getLatestVersion(): Version = latestRelease.version

  override val latestRelease: Release = HTTPS.getJsonResponse<List<Release>>(RELEASES_API).first { !it.upcomingRelease }

  override fun getLatestReleaseWithLogging(logger: Logger): Release {
    logger.info("Connecting to GitGud API...")
    logger.info("Fetching release information...")

    val releases = HTTPS.getJsonResponse<List<Release>>(RELEASES_API)
    logger.info("Processing release data...")

    val latestRelease = releases.first { !it.upcomingRelease }
    logger.info("Found latest release: ${latestRelease.name}")

    return latestRelease
  }
}
