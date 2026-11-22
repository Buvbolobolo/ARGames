package com.example.argames.game

enum class PieceType { PAWN, KNIGHT, BISHOP, ROOK, QUEEN, KING }

data class Piece(val type: PieceType, val color: PlayerColor)

/**
 * Клетка доски. file: 0..7 (a..h), rank: 0..7 (1..8).
 * Например, e2 = Square(4, 1).
 */
data class Square(val file: Int, val rank: Int)

/** Начальная расстановка фигур. */
fun startingPosition(): Map<Square, Piece> {
    val backRank = listOf(
        PieceType.ROOK, PieceType.KNIGHT, PieceType.BISHOP, PieceType.QUEEN,
        PieceType.KING, PieceType.BISHOP, PieceType.KNIGHT, PieceType.ROOK
    )
    val result = mutableMapOf<Square, Piece>()
    for (file in 0..7) {
        result[Square(file, 0)] = Piece(backRank[file], PlayerColor.WHITE)
        result[Square(file, 1)] = Piece(PieceType.PAWN, PlayerColor.WHITE)
        result[Square(file, 6)] = Piece(PieceType.PAWN, PlayerColor.BLACK)
        result[Square(file, 7)] = Piece(backRank[file], PlayerColor.BLACK)
    }
    return result
}