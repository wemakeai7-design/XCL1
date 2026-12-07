package life.xchange.ui

import life.xchange.compatibility.ModLoadOrder
import life.xchange.db.ModReference
import life.xchange.db.UnpackedMod
import life.xchange.util.capitalize
import life.xchange.util.friendly
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.text.NumberFormat
import javax.swing.JScrollPane
import javax.swing.JTree
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel

class ModInfoDisplay(mod: UnpackedMod) : JScrollPane() {
  private val treeModel = DefaultTreeModel(modNode(mod))
  private val tree = JTree(treeModel)

  init {
    setViewportView(tree)
    fullyExpandTree(tree)
  }

  private fun modNode(mod: UnpackedMod): DefaultMutableTreeNode = when {
    mod.metadataReadFailure != null -> metadataReadFailureAsNode(mod)
    mod.version == null -> noModInfoAsNode(mod)
    else -> modInfoAsNode(mod)
  }

  private fun noModInfoAsNode(mod: UnpackedMod): DefaultMutableTreeNode {
    return DefaultMutableTreeNode(mod.name).apply {
      add(DefaultMutableTreeNode("No metadata provided"))
      addCounts(mod)
      addReferences(mod)
    }
  }

  private fun metadataReadFailureAsNode(mod: UnpackedMod): DefaultMutableTreeNode {
    val e = mod.metadataReadFailure ?: error("${mod.name} didn't fail to load its metadata, how did we get here?")

    return DefaultMutableTreeNode(mod.name).apply {
      add(DefaultMutableTreeNode("Failed to read metadata"))
      add(DefaultMutableTreeNode(e))
      addCounts(mod)
      addReferences(mod)
    }
  }

  private fun String.countToNode(node: DefaultMutableTreeNode, num: Number) {
    val format = NumberFormat.getIntegerInstance()

    node.add(DefaultMutableTreeNode("${format.format(num)} $this${if (num.toInt() > 1) "s" else ""}"))
  }

  private fun DefaultMutableTreeNode.addCounts(mod: UnpackedMod) {
    transaction {
      mod.files.filterNot { it.isSpecial }.takeUnless { it.isEmpty() }?.let {
        "file".countToNode(this@addCounts, it.size)
      }
      mod.passages.takeUnless { it.empty() }?.let {
        "passage".countToNode(this@addCounts, it.count())
      }
    }
  }

  private fun modInfoAsNode(mod: UnpackedMod): DefaultMutableTreeNode {
    val root = DefaultMutableTreeNode(mod.name)

    val lastUpdateStr = mod.lastUpdate?.let { local ->
      "Last update installed: ${local.friendly}" + if (mod.isUpdateAvailable) " (UPDATE AVAILABLE)" else ""
    }

    listOfNotNull(
      "By ${mod.author}",
      "Version ${mod.version}",
      mod.baseGameVersion?.let { "For base game version $it" },
      lastUpdateStr,
    ).map(::DefaultMutableTreeNode).forEach(root::add)

    root.addCounts(mod)
    root.addReferences(mod)

    return root
  }

  private fun DefaultMutableTreeNode.addReferences(mod: UnpackedMod) {
    transaction {
      mod.references.groupBy { it.relationship }.forEach { (relationship, references) ->
        references.addTo(this@addReferences, "${relationship.name.lowercase().capitalize()} Mods")
      }
    }
  }

  private fun List<ModReference>.addTo(root: DefaultMutableTreeNode, title: String) {
    if (isNotEmpty()) {
      val node = DefaultMutableTreeNode(title)
      map {
        DefaultMutableTreeNode(buildString {
          append(it.otherModName)
          if (it.versionSpec != null) append(" version ${it.versionSpec}")
          val order = it.order?.takeUnless(ModLoadOrder.ANY::equals)
          if (order != null) append(" - load $order")
          if (it.isManual) append(" (manual)")
        })
      }.forEach(node::add)
      root.add(node)
    }
  }
}