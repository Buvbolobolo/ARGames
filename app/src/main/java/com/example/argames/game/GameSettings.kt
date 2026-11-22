package com.example.argames.game

/**
 * Уровни сложности бота.
 * skillLevel: значение Skill Level для Stockfish (0–20)
 * searchDepth: глубина поиска для запасного движка на Kotlin
 */
enum class Difficulty(
    val title: String,
    val description: String,
    val skillLevel: Int,
    val searchDepth: Int
) {
    NOVICE("Новичок", "Часто ошибается. Для знакомства с игрой", 0, 1),
    EASY("Лёгкий", "Видит простые угрозы и тактику", 5, 2),
    MEDIUM("Средний", "Играет осмысленно, наказывает за зевки", 12, 3),
    STRONG("Сильный", "Максимум нашего бота. Придётся думать", 20, 4)
}

/** За какой цвет играет человек. */
enum class PlayerColor(val title: String) {
    WHITE("Белые"),
    BLACK("Чёрные")
}