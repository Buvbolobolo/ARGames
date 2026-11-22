package com.example.argames.game

import com.github.bhlangonijr.chesslib.Board as LibraryBoard
import com.github.bhlangonijr.chesslib.move.Move as LibraryMove
import com.github.bhlangonijr.chesslib.Piece as LibraryPiece
import com.github.bhlangonijr.chesslib.Side as LibrarySide
import com.github.bhlangonijr.chesslib.Square as LibrarySquare

/**
 * Результат шахматной партии.
 */
enum class ChessGameResult {
    IN_PROGRESS,
    WHITE_WINS,
    BLACK_WINS,
    DRAW
}

/**
 * Информация о текущем состоянии партии.
 */
data class ChessGameState(
    val fen: String,
    val sideToMove: PlayerColor,
    val isCheck: Boolean,
    val isCheckmate: Boolean,
    val isStalemate: Boolean,
    val isDraw: Boolean,
    val result: ChessGameResult
)

/**
 * Ход в формате, понятном остальной части приложения.
 */
data class ChessMove(
    val from: Square,
    val to: Square,
    val promotion: PieceType? = null
) {
    fun toUci(): String {
        val fromText = "${'a' + from.file}${from.rank + 1}"
        val toText = "${'a' + to.file}${to.rank + 1}"

        val promotionText = when (promotion) {
            PieceType.QUEEN -> "q"
            PieceType.ROOK -> "r"
            PieceType.BISHOP -> "b"
            PieceType.KNIGHT -> "n"
            else -> ""
        }

        return fromText + toText + promotionText
    }
}

/**
 * Основной класс шахматной логики.
 *
 * Chesslib отвечает за правила и проверку ходов.
 * Этот класс предоставляет удобный интерфейс для остального приложения.
 */
class ChessGame {

    private var board = LibraryBoard()

    /**
     * Начинает новую партию с начальной позиции.
     */
    fun reset() {
        board = LibraryBoard()
    }

    /**
     * Возвращает фигуру на указанной клетке.
     * Если клетка пустая, возвращает null.
     */
    fun getPieceAt(square: Square): Piece? {
        val librarySquare = toLibrarySquare(square)
        val piece = board.getPiece(librarySquare)

        if (piece == LibraryPiece.NONE) {
            return null
        }

        val type = when (piece) {
            LibraryPiece.WHITE_PAWN,
            LibraryPiece.BLACK_PAWN -> PieceType.PAWN

            LibraryPiece.WHITE_KNIGHT,
            LibraryPiece.BLACK_KNIGHT -> PieceType.KNIGHT

            LibraryPiece.WHITE_BISHOP,
            LibraryPiece.BLACK_BISHOP -> PieceType.BISHOP

            LibraryPiece.WHITE_ROOK,
            LibraryPiece.BLACK_ROOK -> PieceType.ROOK

            LibraryPiece.WHITE_QUEEN,
            LibraryPiece.BLACK_QUEEN -> PieceType.QUEEN

            LibraryPiece.WHITE_KING,
            LibraryPiece.BLACK_KING -> PieceType.KING

            else -> return null
        }

        val color = when (piece) {
            LibraryPiece.WHITE_PAWN,
            LibraryPiece.WHITE_KNIGHT,
            LibraryPiece.WHITE_BISHOP,
            LibraryPiece.WHITE_ROOK,
            LibraryPiece.WHITE_QUEEN,
            LibraryPiece.WHITE_KING -> PlayerColor.WHITE

            else -> PlayerColor.BLACK
        }

        return Piece(type, color)
    }

    /**
     * Возвращает все разрешённые ходы из указанной клетки.
     */
    fun getLegalMovesFrom(square: Square): List<ChessMove> {
        return board.legalMoves()
            .map { fromLibraryMove(it) }
            .filter { it.from == square }
    }

    /**
     * Возвращает все разрешённые ходы текущего игрока.
     */
    fun getAllLegalMoves(): List<ChessMove> {
        return board.legalMoves().map { fromLibraryMove(it) }
    }

    /**
     * Выполняет ход, если он разрешён правилами шахмат.
     *
     * Возвращает true, если ход выполнен успешно.
     * Возвращает false, если ход недопустим.
     */
    fun makeMove(move: ChessMove): Boolean {
        val legalMove = board.legalMoves()
            .map { fromLibraryMove(it) }
            .firstOrNull {
                it.from == move.from &&
                        it.to == move.to &&
                        it.promotion == move.promotion
            } ?: return false

        return try {
            val libraryMove = LibraryMove(
                legalMove.toUci(),
                board.getSideToMove()
            )

            if (!board.isMoveLegal(libraryMove, true)) {
                return false
            }

            board.doMove(libraryMove)
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Возвращает текущее состояние партии.
     */
    fun getGameState(): ChessGameState {

        val checkmate = board.isMated()
        val stalemate = board.isStaleMate()
        val draw = board.isDraw() || stalemate

        val result = when {
            checkmate && board.getSideToMove() == LibrarySide.WHITE ->
                ChessGameResult.BLACK_WINS

            checkmate && board.getSideToMove() == LibrarySide.BLACK ->
                ChessGameResult.WHITE_WINS

            draw -> ChessGameResult.DRAW

            else -> ChessGameResult.IN_PROGRESS
        }

        return ChessGameState(
            fen = board.getFen(),
            sideToMove = if (board.getSideToMove() == LibrarySide.WHITE) {
                PlayerColor.WHITE
            } else {
                PlayerColor.BLACK
            },
            isCheck = board.isKingAttacked(),
            isCheckmate = checkmate,
            isStalemate = stalemate,
            isDraw = draw,
            result = result
        )
    }

    /**
     * Преобразует нашу клетку в клетку Chesslib.
     */
    private fun toLibrarySquare(square: Square): LibrarySquare {
        require(square.file in 0..7 && square.rank in 0..7)

        val name = "${'a' + square.file}${square.rank + 1}"

        return LibrarySquare.valueOf(name.uppercase())
    }

    /**
     * Преобразует ход Chesslib в наш формат.
     */
    private fun fromLibraryMove(move: LibraryMove): ChessMove {
        val uci = move.toString().lowercase()

        val from = Square(
            file = uci[0] - 'a',
            rank = uci[1] - '1'
        )

        val to = Square(
            file = uci[2] - 'a',
            rank = uci[3] - '1'
        )

        val promotion = if (uci.length > 4) {
            when (uci[4]) {
                'q' -> PieceType.QUEEN
                'r' -> PieceType.ROOK
                'b' -> PieceType.BISHOP
                'n' -> PieceType.KNIGHT
                else -> null
            }
        } else {
            null
        }

        return ChessMove(from, to, promotion)
    }
}
