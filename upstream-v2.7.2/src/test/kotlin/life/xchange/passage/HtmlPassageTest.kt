package life.xchange.passage

import com.fleeksoft.ksoup.Ksoup
import life.xchange.htmlPassages
import life.xchange.model.mod.PassageName
import life.xchange.passage
import kotlin.test.Test
import kotlin.test.assertEquals

class HtmlPassageTest {

  val passageName = PassageName("existing passage")
  val passageText = """
    This is an existing passage. It contains
    
    NEWLINES!
  """.trimIndent()
  val html = """
      <html><body><tw-passagedata pid="1" name="$passageName" tags="">$passageText</tw-passagedata></body></html>
  """.trimIndent()

  @Test
  fun `document parsing reproduces passage properly`() {
    val document = Ksoup.parse(html)
    val passages = document.htmlPassages

    assertEquals(passages.size, 1)
    assertEquals(passages[passageName]?.passageText, passageText)

    assertEquals(document.passage(passageName), passages[passageName])
  }
}