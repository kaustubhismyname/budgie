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

@Composable fun budgieColorScheme() = androidx.compose.material3.lightColorScheme(
    primary = androidx.compose.ui.graphics.Color(0xFF006C4C), secondary = androidx.compose.ui.graphics.Color(0xFF476456), tertiary = androidx.compose.ui.graphics.Color(0xFF3D6373)
)
