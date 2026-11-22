
package com.example.argames.engine

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.argames.game.ChessGame
import com.example.argames.game.Difficulty
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StockfishEngineInstrumentedTest {

    @Test
    fun stockfishStartsAndReturnsLegalMove() = runBlocking {

        val context = InstrumentationRegistry
            .getInstrumentation()
            .targetContext

        val engine = StockfishEngine(context)

        val game = ChessGame()

        try {

            // Запускаем движок на максимальном уровне сложности.
            engine.start(Difficulty.STRONG)

            // Получаем FEN текущей позиции.
            val fen = game.getGameState().fen

            // Просим Stockfish найти ход.
            val move = engine.findBestMove(
                fen = fen,
                moveTimeMs = 1200L
            )

            // Движок должен вернуть ход.
            assertNotNull(
                "Stockfish не вернул ход",
                move
            )

            // Проверяем, что этот ход разрешён шахматными правилами.
            assertTrue(
                "Stockfish вернул недопустимый ход",
                game.makeMove(move!!)
            )

        } finally {

            // Обязательно останавливаем движок.
            engine.close()
        }
    }
}
