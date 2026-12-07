package life.xchange.compatibility

import org.junit.jupiter.api.Assertions.assertTrue
import kotlin.test.Test

class VersionTest {
  companion object {
    fun assertGreater(version1: String, version2: String) =
      assertTrue(Version(version1) > Version(version2), "$version1 > $version2")

    fun assertEqual(version1: String, version2: String) =
      assertTrue(Version(version1) == Version(version2), "$version1 == $version2")

    fun assertSimilarityAtLeast(version1: String, version2: String, match: Version.Matches) =
      assert(Version(version1).matchesAtLeast(Version(version2), match))

    fun assertDiffersAt(version1: String, version2: String, match: Version.Matches) =
      assert(Version(version1).differsAt(Version(version2), match))
  }

  @Test
  fun `major version differences`() {
    assertGreater("2", "1.1")
    assertGreater("2.0", "1.1")
    assertGreater("2.1", "1")
  }

  @Test
  fun `minor version differences`() {
    assertGreater("1.1", "1")
    assertGreater("1.1", "1.0")
    assertGreater("1.2", "1.1")
  }

  @Test
  fun `adding alpha works`() {
    assertGreater("0.20.0a", "0.20")
    assertGreater("0.20.0a", "0.20.0")
    assertGreater("0.20.0b", "0.20.0a")
    assertGreater("0.20.1", "0.20.0b")
  }

  @Test
  fun `trivial equality`() {
    assertEqual("1.4", "1.4")
  }

  @Test
  fun `unequal lengths work with intermediate zeroes`() {
    assertGreater("0.25.0.3", "0.25")
  }

  @Test
  fun `unequal lengths work with trailing zeroes`() {
    assertEqual("0.25", "0.25.0")
  }

  @Test
  fun `alpha works with trailing zeroes`() {
    assertGreater("0.25a", "0.25.0")
  }

  @Test
  fun `alpha works with no trailing zeroes`() {
    assertGreater("0.25a", "0.25")
  }

  @Test
  fun `empty versions count as 0`() {
    assertGreater("0.1", "")
    assertEqual("", "")
    assertEqual("0.0.0", "")
  }

  @Test
  fun `no similarity`() {
    assertSimilarityAtLeast("0.2", "1.2", Version.Matches.NONE)
    assertDiffersAt("0.2", "1.2", Version.Matches.MAJOR)
    assertDiffersAt("0.2", "1.2", Version.Matches.MINOR)
    assertDiffersAt("0.2", "1.2", Version.Matches.PATCH)
  }

  @Test
  fun `same major version`() {
    assertSimilarityAtLeast("0.24", "0.25.1", Version.Matches.MAJOR)
    assertDiffersAt("0.24", "0.25.1", Version.Matches.MINOR)
    assertDiffersAt("0.24", "0.25.1", Version.Matches.PATCH)
  }

  @Test
  fun `same minor version`() {
    assertSimilarityAtLeast("0.25", "0.25.1", Version.Matches.MAJOR)
    assertSimilarityAtLeast("0.25", "0.25.1", Version.Matches.MINOR)
    assertDiffersAt("0.25", "0.25.1", Version.Matches.PATCH)
  }

  @Test
  fun `same patch version`() {
    assertSimilarityAtLeast("0.25.1", "0.25.1", Version.Matches.MAJOR)
    assertSimilarityAtLeast("0.25.1", "0.25.1", Version.Matches.MINOR)
    assertSimilarityAtLeast("0.25.1", "0.25.1", Version.Matches.PATCH)
  }
}