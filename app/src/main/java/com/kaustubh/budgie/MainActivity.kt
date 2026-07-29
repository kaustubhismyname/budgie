package com.kaustubh.budgie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kaustubh.budgie.ui.BudgieApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState); enableEdgeToEdge()
        setContent { MaterialTheme(colorScheme = budgieColorScheme()) { BudgieApp(viewModel()) } }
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
