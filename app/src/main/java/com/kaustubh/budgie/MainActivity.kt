package com.kaustubh.budgie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kaustubh.budgie.ui.BudgieApp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.Scope
import com.google.api.services.drive.DriveScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = budgieColorScheme()) {
            val model: BudgieViewModel = viewModel()
            val signIn = remember { GoogleSignIn.getClient(this@MainActivity, GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN).requestEmail().requestScopes(Scope(DriveScopes.DRIVE_APPDATA)).build()) }
            val connectDrive = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result -> GoogleSignIn.getSignedInAccountFromIntent(result.data).result?.email?.let(model::connectDrive) }
            val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { lifecycleScope.launch { val data = model.exportJson(); withContext(Dispatchers.IO) { contentResolver.openOutputStream(it)?.bufferedWriter()?.use { writer -> writer.write(data) } } } } }
            val exportCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { lifecycleScope.launch { val data = model.exportCsv(); withContext(Dispatchers.IO) { contentResolver.openOutputStream(it)?.bufferedWriter()?.use { writer -> writer.write(data) } } } } }
            BudgieApp(model, onConnectDrive = { connectDrive.launch(signIn.signInIntent) }, onExportJson = { exportJson.launch("budgie-backup.json") }, onExportCsv = { exportCsv.launch("budgie-transactions.csv") })
        } }
    }
}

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
