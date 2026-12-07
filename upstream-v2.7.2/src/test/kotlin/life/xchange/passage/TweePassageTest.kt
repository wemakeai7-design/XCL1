package life.xchange.passage

import life.xchange.model.mod.PassageName
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class TweePassageTest {
  @Test
  fun `remove tag`() {
    assertEquals(listOf("tag1", "tag2"), TweePassage(PassageName("xxx"), "tag1 tag2", "").tags)
    assertEquals(listOf("tag2"), TweePassage(PassageName("xxx"), "tag1 tag2", "").withTags(listOf("tag2")).tags)
  }

  @Test
  fun `removing tag retains content`() {
    val orig = TweePassage(PassageName("xxx"), "tag1 tag2", "")
    orig.contents = "cont"
    assertEquals(orig.contents, orig.withTags(listOf("tag2")).contents)
  }
}