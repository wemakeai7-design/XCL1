package life.xchange.ui.profiles

import life.xchange.*
import life.xchange.db.ModProfile
import life.xchange.db.UnpackedMod
import life.xchange.db.UnpackedMods
import life.xchange.db.baseGameRootPaths
import org.jetbrains.exposed.v1.core.Transaction
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import org.koin.core.annotation.Factory
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import javax.swing.*

@Suppress("UnusedReceiverParameter")
@Factory
class ManageProfilesPanel : JPanel() {
  private val list = ProfileTable().apply {
    onMouse(pressed = {
      if (it.clickCount == 2 && it.button == MouseEvent.BUTTON1) {
        selectedItem?.let(::applyProfile)
      }
    })
    onKey {
      when (it.keyCode) {
        KeyEvent.VK_DELETE -> selectedItem?.let(::deleteProfile)
        KeyEvent.VK_ENTER -> {
          selectedItem?.let(::applyProfile)
          it.consume()
        }
      }
    }
    selectionModel.addListSelectionListener {
      transaction { loadModList(selectedItem) }
      selectionDependentButtons.forEach {
        it.isEnabled = selectedItem != null
      }
    }
  }

  private fun Transaction.loadModList(profile: ModProfile?) {
    modList.setListData(
      profile?.mods?.filterNot { it.id.value == 0 }
        ?.sortedBy { it.name }
        ?.map { it.name + if (it.author != null) " by ${it.author}" else "" }
        ?.toTypedArray()
        ?: emptyArray<String>()
    )
  }

  private fun Transaction.saveModsToProfile(profile: ModProfile) {
    profile.mods = UnpackedMod.find { UnpackedMods.enabled eq true }
  }

  private fun deleteProfile(profile: ModProfile) {
    val i = list.selectedRow
    transaction {
      profile.delete()
      list.refresh()
    }
    list.selectRow(i)
  }

  private fun applyProfile(profile: ModProfile) {
    transaction {
      UnpackedMods.update { it[enabled] = false }
      profile.mods.forEach { it.enabled = true }
    }
    gui.update()
  }

  private fun String.validateProfileName(): String? {
    when (val trimmed = trim()) {
      "" -> {
        JOptionPane.showMessageDialog(
          this@ManageProfilesPanel,
          "Profile name must not be empty",
          "Error",
          JOptionPane.ERROR_MESSAGE
        )
      }

      in baseGameRootPaths -> {
        val paths = baseGameRootPaths.dropLast(1).joinToString(", ") { "'$it'" } + ", and '${baseGameRootPaths.last()}'"

        JOptionPane.showMessageDialog(
          this@ManageProfilesPanel,
          "$paths would confuse the server and I don't feel like fixing that yet, please choose a different name",
          "Error",
          JOptionPane.ERROR_MESSAGE
        )
      }

      in transaction { ModProfile.all().map { it.name } } -> {
        JOptionPane.showMessageDialog(
          this@ManageProfilesPanel,
          "'$trimmed' already exists, please choose a different name or use the Save button to overwrite it",
          "Error",
          JOptionPane.ERROR_MESSAGE
        )
      }

      else -> return trimmed
    }

    return null
  }

  private val modList = JList<String>()

  private lateinit var newButton: JButton
  private lateinit var saveButton: JButton
  private lateinit var applyButton: JButton
  private lateinit var deleteButton: JButton

  private val selectionDependentButtons
    get() = setOf(saveButton, applyButton, deleteButton)

  init {
    layout = BorderLayout(5, 5)
    border = BorderFactory.createEmptyBorder(5, 5, 5, 5)

    panel(constraints = BorderLayout.NORTH, layout = BorderLayout(5, 5)) {
      toolbar(constraints = BorderLayout.WEST) {
        isFloatable = false
        alignmentX = LEFT_ALIGNMENT
        border = null
        isOpaque = false
        preferredSize = Dimension(100, 0)

        newButton = toolbarButton("➕ New", tooltip = "Add a new profile with the currently enabled mod list", action = {
          JOptionPane.showInputDialog(
            this@ManageProfilesPanel,
            "Please enter a name for the new profile",
            "New Profile",
            JOptionPane.PLAIN_MESSAGE
          )?.validateProfileName()?.let {
            val profile = transaction {
              ModProfile.new {
                name = it
                saveModsToProfile(this)
              }.also {
                list.refresh()
              }
            }
            list.selectItem(profile)
          }
        })
        saveButton = toolbarButton("\uD83D\uDCBE Save", tooltip = "Save the selected profile with the currently enabled mod list", action = {
          list.selectedItem?.let {
            transaction {
              saveModsToProfile(it)
              loadModList(it)
            }
          }
        })
        applyButton = toolbarButton("✅ Apply", tooltip = "Apply the selected profile to your mod list, enabling its mods and disabling everything else", action = {
          list.selectedItem?.let(::applyProfile)
        })
        deleteButton = toolbarButton("🗑 Delete", tooltip = "Delete the selected profile", action = {
          list.selectedItem?.let(::deleteProfile)
        })
      }
      scroll(list, Dimension(100, 250), constraints = BorderLayout.CENTER)
    }

    panel(BoxLayout.PAGE_AXIS, constraints = BorderLayout.CENTER) {
      text("Mods enabled in profile") {
        isEnabled = false
        alignmentX = LEFT_ALIGNMENT
      }
      scroll(modList, Dimension(500, 300)) {
        alignmentX = LEFT_ALIGNMENT
      }
    }

    selectionDependentButtons.forEach {
      it.isEnabled = list.selectedItem != null
    }
  }
}