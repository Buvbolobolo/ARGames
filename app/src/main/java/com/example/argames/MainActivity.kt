package com.example.argames

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.example.argames.ui.Screen
import com.example.argames.ui.ar.ArGameScreen
import com.example.argames.ui.menu.AccountScreen
import com.example.argames.ui.menu.DifficultyScreen
import com.example.argames.ui.menu.MainMenuScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                AppRoot()
            }
        }
    }
}

@Composable
fun AppRoot() {
    var screen by remember { mutableStateOf<Screen>(Screen.MainMenu) }

    // Системная кнопка «Назад»: из любого экрана, кроме главного, возвращаем в меню
    BackHandler(enabled = screen != Screen.MainMenu) {
        screen = if (screen is Screen.Game) Screen.DifficultySelect else Screen.MainMenu
    }

    when (val current = screen) {
        Screen.MainMenu -> MainMenuScreen(
            onPlayBot = { screen = Screen.DifficultySelect },
            onAccount = { screen = Screen.Account }
        )

        Screen.DifficultySelect -> DifficultyScreen(
            onBack = { screen = Screen.MainMenu },
            onStart = { difficulty, color -> screen = Screen.Game(difficulty, color) }
        )

        Screen.Account -> AccountScreen(onBack = { screen = Screen.MainMenu })

        is Screen.Game -> ArGameScreen(
            difficulty = current.difficulty,
            playerColor = current.playerColor,
            onExit = { screen = Screen.MainMenu }
        )
    }
}