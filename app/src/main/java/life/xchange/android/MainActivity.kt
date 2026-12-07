package life.xchange.android

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { LoaderScreen() } }
    }
}

@Composable
private fun LoaderScreen() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var gameFolder by remember { mutableStateOf<Uri?>(null) }
    var gameName by remember { mutableStateOf("No game folder selected") }
    var archiveUri by remember { mutableStateOf<Uri?>(null) }
    var archiveName by remember { mutableStateOf("No mod archive selected") }
    var status by remember { mutableStateOf("Select your game folder, then choose a mod ZIP to inspect or install.") }
    var modEntries by remember { mutableStateOf(listOf<String>()) }
    var installedMods by remember { mutableStateOf(listOf<String>()) }
    var busy by remember { mutableStateOf(false) }

    fun refreshInstalled() {
        val uri = gameFolder ?: return
        val root = DocumentFile.fromTreeUri(context, uri)
        installedMods = root?.findFile("Mods")?.listFiles()?.filter { it.isDirectory }?.mapNotNull { it.name }?.sorted() ?: emptyList()
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            gameFolder = uri
            gameName = DocumentFile.fromTreeUri(context, uri)?.name ?: "Selected folder"
            refreshInstalled()
            status = "Folder access granted. Installed mods are read from its Mods subfolder."
        }
    }
    val zipPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            archiveUri = uri
            archiveName = DocumentFile.fromSingleUri(context, uri)?.name ?: "Selected archive"
            busy = true
            scope.launch {
                try {
                    val entries = withContext(Dispatchers.IO) { ModArchiveManager.inspect(context, uri) }
                    modEntries = entries
                    status = "Archive inspected: ${entries.size} files. Review its contents before installing."
                } catch (e: Exception) {
                    modEntries = emptyList()
                    status = "Could not read archive: ${e.message}"
                } finally { busy = false }
            }
        }
    }

    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("XCL Mod Loader", style = MaterialTheme.typography.headlineMedium)
            Text("Android port • development build")
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Game folder", style = MaterialTheme.typography.titleMedium)
                    Text(gameName)
                    Button(onClick = { folderPicker.launch(null) }, enabled = !busy) { Text("Choose game folder") }
                }
            }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Mod archive", style = MaterialTheme.typography.titleMedium)
                    Text(archiveName)
                    OutlinedButton(onClick = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")) }, enabled = !busy) { Text("Choose mod ZIP") }
                    if (archiveUri != null) Button(onClick = {
                        val folder = gameFolder
                        val archive = archiveUri
                        if (folder == null || archive == null) { status = "Choose both the game folder and a mod archive first." }
                        else {
                            busy = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) { ModArchiveManager.install(context, folder, archive, archiveName) }
                                    refreshInstalled()
                                    status = "Installed ${result.installedFolder} (${result.files} files)."
                                } catch (e: Exception) { status = "Install failed: ${e.message}" }
                                finally { busy = false }
                            }
                        }
                    }, enabled = !busy && gameFolder != null) { Text("Install selected mod") }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (modEntries.isNotEmpty()) {
                Text("Archive contents (${modEntries.size})", style = MaterialTheme.typography.titleMedium)
                Card(Modifier.fillMaxWidth().heightIn(max = 180.dp)) {
                    LazyColumn(Modifier.padding(10.dp)) { items(modEntries.take(300)) { Text(it, style = MaterialTheme.typography.bodySmall) } }
                }
                if (modEntries.size > 300) Text("Showing first 300 entries.", style = MaterialTheme.typography.bodySmall)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Installed mods", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { refreshInstalled() }, enabled = gameFolder != null) { Text("Refresh") }
            }
            if (installedMods.isEmpty()) Text("No installed mod folders found.", style = MaterialTheme.typography.bodySmall)
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(installedMods, key = { it }) { name ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(name, Modifier.weight(1f))
                            TextButton(onClick = {
                                val folder = gameFolder
                                if (folder != null) {
                                    val ok = ModArchiveManager.remove(context, folder, name)
                                    refreshInstalled()
                                    status = if (ok) "Removed Mods/$name." else "Could not remove Mods/$name."
                                }
                            }, enabled = !busy) { Text("Remove") }
                        }
                    }
                }
            }
            HorizontalDivider()
            Text(status, style = MaterialTheme.typography.bodyMedium)
            Text("This development build currently supports safe ZIP inspection, extraction into Mods/, and removal of those extracted folders. It does not yet implement the original database-backed mod engine, enable/disable state, load ordering, profiles, compatibility rules, comparison, exports, updates or web server.", style = MaterialTheme.typography.bodySmall)
        }
    }
}
