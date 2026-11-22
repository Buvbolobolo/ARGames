package com.example.argames.ar

import com.example.argames.game.Square
import kotlin.math.floor

/**
 * Преобразует точку в локальных координатах доски
 * в координаты шахматной клетки.
 */
object BoardCoordinateMapper {

    fun toSquare(
        localX: Float,
        localZ: Float,
        flipForBlack: Boolean
    ): Square? {

        if (!localX.isFinite() || !localZ.isFinite()) {
            return null
        }

        // Для чёрных доска повёрнута на 180 градусов.
        // Поэтому возвращаем координаты в исходную ориентацию.
        val boardX = if (flipForBlack) -localX else localX
        val boardZ = if (flipForBlack) -localZ else localZ

        val cell = BoardDimensions.CELL
        val half = BoardDimensions.BOARD_SIZE / 2f

        // Проверяем, что точка находится внутри доски.
        if (
            boardX < -half ||
            boardX >= half ||
            boardZ > half ||
            boardZ <= -half
        ) {
            return null
        }

        // Определяем столбец и ряд.
        val file = floor(
            ((boardX + half) / cell).toDouble()
        ).toInt()

        val rank = floor(
            ((half - boardZ) / cell).toDouble()
        ).toInt()

        if (file !in 0..7 || rank !in 0..7) {
            return null
        }

        return Square(file, rank)
    }
}