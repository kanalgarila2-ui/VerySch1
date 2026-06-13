package com.veryschool.android

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.russhwolf.settings.SharedPreferencesSettings
import com.veryschool.shared.prefs.PrefsRepository
import com.veryschool.shared.repo.AndroidFirebaseDataSource
import com.veryschool.shared.viewmodel.AuthState
import com.veryschool.shared.viewmodel.SharedViewModel
import com.veryschool.shared.viewmodel.UiEvent
import kotlinx.coroutines.flow.collectLatest

/**
 * MainActivity для Android.
 * SharedViewModel содержит всю бизнес-логику.
 * UI экраны из :shared (Compose Multiplatform) или из androidApp.
 */
class MainActivity : ComponentActivity() {

    private lateinit var viewModel: SharedViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Инициализация SharedViewModel
        val settings = PrefsRepository(
            SharedPreferencesSettings(
                getSharedPreferences("veryschool_prefs", MODE_PRIVATE)
            )
        )
        val repo = AndroidFirebaseDataSource()
        viewModel = SharedViewModel(repo, settings)

        setContent {
            // Подписываемся на события UI
            LaunchedEffect(Unit) {
                viewModel.uiEvent.collectLatest { event ->
                    when (event) {
                        is UiEvent.Error   -> Toast.makeText(this@MainActivity, event.msg, Toast.LENGTH_LONG).show()
                        is UiEvent.Success -> Toast.makeText(this@MainActivity, event.msg, Toast.LENGTH_SHORT).show()
                        is UiEvent.NavigateToChat -> { /* навигация обрабатывается в VerySchoolApp */ }
                    }
                }
            }

            VerySchoolApp(viewModel = viewModel)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        viewModel.destroy()
    }
}
