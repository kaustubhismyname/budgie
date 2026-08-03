package com.kaustubh.budgie

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kaustubh.budgie.ui.BudgieApp
import com.kaustubh.budgie.backup.readLimited
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = budgieColorScheme()) {
            val model: BudgieViewModel = viewModel()
            val chooseBackupFolder = rememberLauncherForActivityResult(
                ActivityResultContracts.StartActivityForResult(),
            ) { result ->
                val resultIntent = result.data
                val uri = resultIntent?.data
                if (result.resultCode != RESULT_OK || uri == null) {
                    model.reportOperationFailure("Backup folder selection cancelled")
                } else {
                    val permissionFlags = resultIntent.flags and (
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    runCatching {
                        check(permissionFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
                            "The selected provider did not grant read access"
                        }
                        check(permissionFlags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) {
                            "The selected provider did not grant write access"
                        }
                        contentResolver.takePersistableUriPermission(uri, permissionFlags)
                        queryFolderName(contentResolver, uri)
                    }.onSuccess { folderName ->
                        model.configureBackupFolder(uri, folderName)
                    }.onFailure {
                        model.reportOperationFailure(it.message ?: "Could not access the selected backup folder")
                    }
                }
            }
            val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { lifecycleScope.launch { runCatching { val data = model.exportJson(); withContext(Dispatchers.IO) { checkNotNull(contentResolver.openOutputStream(it)) { "Could not open the selected file" }.bufferedWriter().use { writer -> writer.write(data) } } }.onFailure { model.reportOperationFailure(it.message ?: "JSON export failed") } } } }
            val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { lifecycleScope.launch { runCatching { val data = model.exportCsv(); withContext(Dispatchers.IO) { checkNotNull(contentResolver.openOutputStream(it)) { "Could not open the selected file" }.bufferedWriter().use { writer -> writer.write(data) } } }.onFailure { model.reportOperationFailure(it.message ?: "CSV export failed") } } } }
            val importJson = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { lifecycleScope.launch { runCatching { withContext(Dispatchers.IO) {
                checkNotNull(contentResolver.openInputStream(it)) { "Could not open the selected file" }.use { input ->
                    val bytes = input.readLimited(10 * 1024 * 1024)
                    bytes.toString(Charsets.UTF_8)
                }
            } }.onSuccess(model::importJson).onFailure { model.reportOperationFailure(it.message ?: "JSON import failed") } } } }
            BudgieApp(
                model,
                onChooseBackupFolder = {
                    chooseBackupFolder.launch(
                        Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                                Intent.FLAG_GRANT_PREFIX_URI_PERMISSION,
                        ),
                    )
                },
                onExportJson = { exportJson.launch("budgie-backup.json") },
                onExportCsv = { exportCsv.launch("budgie-transactions.csv") },
                onImportJson = { importJson.launch(arrayOf("application/json", "text/json", "text/plain")) },
            )
        } }
    }
}

private fun queryFolderName(resolver: ContentResolver, treeUri: Uri): String = runCatching {
    val documentUri = DocumentsContract.buildDocumentUriUsingTree(
        treeUri,
        DocumentsContract.getTreeDocumentId(treeUri),
    )
    resolver.query(
        documentUri,
        arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (!cursor.moveToFirst()) null
        else cursor.getString(
            cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
        )
    }
}.getOrNull()?.takeIf { it.isNotBlank() } ?: "Selected folder"

@Composable fun budgieColorScheme() = androidx.compose.material3.darkColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF56E6B1),
    onPrimary = androidx.compose.ui.graphics.Color(0xFF002116),
    primaryContainer = androidx.compose.ui.graphics.Color(0xFF005236),
    secondary = androidx.compose.ui.graphics.Color(0xFF85D2FF),
    tertiary = androidx.compose.ui.graphics.Color(0xFFB8A1FF),
    background = androidx.compose.ui.graphics.Color(0xFF000000),
    surface = androidx.compose.ui.graphics.Color(0xFF090B0D),
    surfaceVariant = androidx.compose.ui.graphics.Color(0xFF14191D),
    onBackground = androidx.compose.ui.graphics.Color(0xFFE5E8EA),
    onSurface = androidx.compose.ui.graphics.Color(0xFFE5E8EA),
    outline = androidx.compose.ui.graphics.Color(0xFF8B949B),
)
