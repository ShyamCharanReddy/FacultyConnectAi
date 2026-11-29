package com.facultyconnect.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.facultyconnect.ai.ui.navigation.AppNavigation
import com.facultyconnect.ai.ui.theme.FacultyConnectAiTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FacultyConnectAiTheme {
                AppNavigation()
            }
        }
    }
}
