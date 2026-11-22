package com.example.argames.ui

import com.example.argames.game.Difficulty
import com.example.argames.game.PlayerColor

/** Все экраны приложения. */
sealed interface Screen {
    data object MainMenu : Screen
    data object DifficultySelect : Screen
    data object Account : Screen
    data class Game(
        val difficulty: Difficulty,
        val playerColor: PlayerColor
    ) : Screen
}