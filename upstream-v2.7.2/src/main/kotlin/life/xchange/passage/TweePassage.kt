package life.xchange.passage

import life.xchange.model.mod.PassageName
import life.xchange.model.mod.Passage

class TweePassage private constructor(
  override val name: PassageName,
  private val attributes: Map<String, String>,
  var contents: String = ""
) : Passage {
  constructor(
    name: PassageName,
    tags: String,
    metadata: String
  ) : this(
    name,
    // incredibly naive JSON parse, but good enough for what twee does
    attributes = mapOf("name" to name.value, "tags" to tags) +
        """"(.*?)"\s*:\s*"(.*?)"""".toRegex().findAll(metadata).associate {
          it.groupValues[1] to it.groupValues[2]
        })

  override val tags: List<String>
    get() = attributes["tags"]?.split(' ', '\t')?.filter { it.isNotBlank() } ?: emptyList()

  override var filePath: String? = null

  override val passageText: String
    get() = contents

  fun withTags(tags: List<String> = this.tags) = TweePassage(
    name,
    attributes + ("tags" to tags.joinToString(" ")),
    contents
  )

  fun withName(newName: PassageName) = TweePassage(
    newName,
    attributes = attributes + ("name" to newName.value),
    contents = contents
  )

  fun toHtmlPassage(): HTMLPassage = HTMLPassage(name.value, attributes, contents)

  override fun hashCode(): Int = name.hashCode()
  override fun equals(other: Any?): Boolean = other is TweePassage && other.name == name
}