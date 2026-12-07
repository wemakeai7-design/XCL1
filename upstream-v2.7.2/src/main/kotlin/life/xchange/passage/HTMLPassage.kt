package life.xchange.passage

import com.fleeksoft.ksoup.nodes.Element
import life.xchange.model.mod.PassageName
import life.xchange.htmlEscape
import life.xchange.model.mod.Passage
import kotlin.collections.associate

abstract class HTMLElement(
    private val tagName: String,
    full: String,
    val tag: String,
    val attributes: Map<String, String>,
    val endTag: String = "</$tagName>"
) {
  var full: String = full
    protected set
  val contents get() = full.replace(tag, "").replace(endTag, "")

  abstract fun replaceContents(contents: String): String

  override fun hashCode() = full.hashCode()
  override fun equals(other: Any?) = other is HTMLElement && full == other.full

  companion object {
    fun String.extractAttributes(tagName: String): Map<String, String> =
      replace("^<$tagName\\s+|\\s*>$".toRegex(), "").split("(?<=\")\\s+".toRegex())
        .mapNotNull { """([^=]+)="(.*)"""".toRegex().find(it)?.destructured }
        .associate { (key, value) -> key to value }

    fun Map<String, String>.buildTag(tagName: String) =
      "<$tagName ${entries.joinToString(" ") { (key, value) -> """$key="$value"""" }}>"
  }
}

class HTMLPassage(
    full: String,
    tag: String,
    attributes: Map<String, String> = tag.extractAttributes(TAG_NAME)
) : HTMLElement(TAG_NAME, full, tag, attributes), Passage {
  companion object {
    const val TAG_NAME = "tw-passagedata"
    const val END_TAG = "</$TAG_NAME>"

    fun buildTag(attributes: Map<String, String>) = attributes.buildTag(TAG_NAME)
  }

  constructor(name: String, attributes: Map<String, String>, contents: String) : this(
      buildTag(attributes + mapOf("name" to name)) + contents + END_TAG,
      buildTag(attributes + mapOf("name" to name)),
      attributes + mapOf("name" to name)
  )

  constructor(el: Element) : this(el.outerHtml(), "<${el.tag()}${el.attributes()}>") {
    assert(el.tagName() == TAG_NAME)
  }

  override val name = attributes["name"]?.let(::PassageName) ?: error("Passage has no name")

  override val tags: List<String>
    get() = attributes["tags"]?.split(' ', '\t')?.filter { it.isNotBlank() } ?: emptyList()

  override var filePath: String? = null

  override val passageText: String
    get() = contents

  override fun replaceContents(contents: String) = "$tag${htmlEscape(contents)}$endTag"

  fun withContent(contents: String) = HTMLPassage(name.value, attributes, contents)
}

class ScriptElement(
    full: String,
    tag: String,
    attributes: Map<String, String> = tag.extractAttributes(TAG_NAME)
) : HTMLElement(TAG_NAME, full, tag, attributes) {
  companion object {
    const val TAG_NAME = "script"
    fun create(): ScriptElement {
      val tag = mapOf(
          "role" to "script",
          "id" to "twine-user-script",
          "type" to "text/twine-javascript"
      ).buildTag(TAG_NAME)
      return ScriptElement("$tag</$TAG_NAME>", tag)
    }
  }

  constructor(el: Element) : this(el.outerHtml(), "<${el.tag()}${el.attributes()}>") {
    assert(el.tagName() == TAG_NAME)
  }

  override fun replaceContents(contents: String) = "$tag$contents$endTag"
}