package life.xchange.util

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import life.xchange.compatibility.Version

@Serializable
data class Release(
  val name: String,
  @SerialName("upcoming_release")
  val upcomingRelease: Boolean,
  val assets: Assets,
  val version: Version = Version(name.replaceFirst("v", "")),
)

@Serializable
data class Assets(
  val links: List<Asset>,
)

@Serializable
data class Asset(
  val name: String,
  @SerialName("direct_asset_url")
  val directAssetUrl: String,
  @SerialName("link_type")
  val linkType: String,
)
