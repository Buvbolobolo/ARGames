
package com.example.argames.engine

import android.content.Context
import com.example.argames.game.ChessMove
import com.example.argames.game.Difficulty
import com.example.argames.game.PieceType
import com.example.argames.game.Square
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.ArrayDeque
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Управляет локальным процессом Stockfish через протокол UCI.
 *
 * Движок запускается из applicationInfo.nativeLibraryDir.
 * Шахматные правила остаются в ChessGame, а Stockfish
 * отвечает только за поиск подходящего хода.
 */
class StockfishEngine(context: Context) : Closeable {

    private val appContext = context.applicationContext

    private val commandLock = ReentrantLock()

    private var process: Process? = null
    private var writer: BufferedWriter? = null

    private var outputQueue: LinkedBlockingQueue<String>? = null
    private var outputReaderThread: Thread? = null

    private var started = false

    private val recentOutput = ArrayDeque<String>()

    /**
     * Запускает Stockfish и настраивает сложность.
     */
    suspend fun start(
        difficulty: Difficulty = Difficulty.MEDIUM
    ) = withContext(Dispatchers.IO) {

        commandLock.withLock {

            if (
                started &&
                process?.let { isProcessAlive(it) } == true
            ) {
                setDifficultyLocked(difficulty)
                return@withLock
            }

            stopLocked()

            val engineFile = File(
                appContext.applicationInfo.nativeLibraryDir,
                ENGINE_FILE_NAME
            )

            if (!engineFile.isFile) {
                throw IOException(
                    "Файл Stockfish не найден: ${engineFile.absolutePath}"
                )
            }

            if (!engineFile.canExecute()) {
                throw IOException(
                    "Файл Stockfish не имеет права на выполнение: " +
                            engineFile.absolutePath
                )
            }

            val startedProcess = ProcessBuilder(
                engineFile.absolutePath
            )
                .directory(appContext.filesDir)
                .redirectErrorStream(true)
                .start()

            process = startedProcess

            writer = BufferedWriter(
                OutputStreamWriter(
                    startedProcess.outputStream,
                    Charsets.UTF_8
                )
            )

            val queue = LinkedBlockingQueue<String>()
            outputQueue = queue

            startOutputReader(startedProcess, queue)

            try {

                // Начинаем UCI-рукопожатие.
                sendCommandLocked("uci")

                awaitOutputLocked(UCI_TIMEOUT_MS) {
                    it == "uciok"
                }

                // Настраиваем использование ресурсов телефона.
                val threads = Runtime.getRuntime()
                    .availableProcessors()
                    .coerceAtLeast(1)
                    .coerceAtMost(2)

                sendCommandLocked(
                    "setoption name Threads value $threads"
                )

                sendCommandLocked(
                    "setoption name Hash value 32"
                )

                // Используем Skill Level, а не ограничение Elo.
                sendCommandLocked(
                    "setoption name UCI_LimitStrength value false"
                )

                sendCommandLocked(
                    "setoption name Skill Level value ${difficulty.skillLevel}"
                )

                // Ждём подтверждения готовности движка.
                sendCommandLocked("isready")

                awaitOutputLocked(UCI_TIMEOUT_MS) {
                    it == "readyok"
                }

                started = true

            } catch (error: Exception) {

                stopLocked()
                throw error
            }
        }
    }

    /**
     * Изменяет уровень сложности уже запущенного движка.
     */
    suspend fun setDifficulty(
        difficulty: Difficulty
    ) = withContext(Dispatchers.IO) {

        commandLock.withLock {
            checkStartedLocked()
            setDifficultyLocked(difficulty)
        }
    }

    /**
     * Сообщает движку о начале новой партии.
     */
    suspend fun newGame() = withContext(Dispatchers.IO) {

        commandLock.withLock {

            checkStartedLocked()

            sendCommandLocked("ucinewgame")
            sendCommandLocked("isready")

            awaitOutputLocked(UCI_TIMEOUT_MS) {
                it == "readyok"
            }
        }
    }

    /**
     * Передаёт FEN-позицию и получает лучший ход Stockfish.
     *
     * Возвращает ChessMove, который можно передать в ChessGame.makeMove().
     * Возвращает null, если легальных ходов больше нет.
     */
    suspend fun findBestMove(
        fen: String,
        moveTimeMs: Long = DEFAULT_MOVE_TIME_MS
    ): ChessMove? = withContext(Dispatchers.IO) {

        commandLock.withLock {

            checkStartedLocked()

            require(fen.isNotBlank()) {
                "FEN-позиция не должна быть пустой"
            }

            require(moveTimeMs in MIN_MOVE_TIME_MS..MAX_MOVE_TIME_MS) {
                "Время расчёта должно быть от 100 до 60000 мс"
            }

            // Передаём текущую позицию.
            sendCommandLocked("position fen ${fen.trim()}")

            // Запускаем расчёт на заданное время.
            sendCommandLocked("go movetime $moveTimeMs")

            // Ждём строку bestmove.
            val result = awaitOutputLocked(
                moveTimeMs + SEARCH_TIMEOUT_EXTRA_MS
            ) {
                it.startsWith("bestmove ")
            }

            parseBestMove(result)
        }
    }

    /**
     * Читает вывод Stockfish в отдельном потоке.
     * Благодаря этому stdout не блокирует выполнение команд.
     */
    private fun startOutputReader(
        activeProcess: Process,
        queue: LinkedBlockingQueue<String>
    ) {

        outputReaderThread = Thread({

            try {

                BufferedReader(
                    InputStreamReader(
                        activeProcess.inputStream,
                        Charsets.UTF_8
                    )
                ).use { reader ->

                    while (true) {

                        val line = reader.readLine() ?: break

                        queue.offer(line)
                    }
                }

            } catch (error: IOException) {

                queue.offer(
                    READ_ERROR_PREFIX +
                            (error.message ?: "Ошибка чтения вывода")
                )

            } finally {

                queue.offer(END_OF_OUTPUT)
            }

        }, "stockfish-output-reader").apply {

            isDaemon = true
            start()
        }
    }

    /**
     * Отправляет одну UCI-команду процессу.
     */
    private fun sendCommandLocked(command: String) {

        val currentWriter = writer
            ?: throw IOException("Поток команд Stockfish недоступен")

        currentWriter.write(command)
        currentWriter.newLine()
        currentWriter.flush()
    }

    /**
     * Ожидает строку, подходящую под условие.
     * Все промежуточные сообщения сохраняются для диагностики.
     */
    private fun awaitOutputLocked(
        timeoutMs: Long,
        condition: (String) -> Boolean
    ): String {

        val queue = outputQueue
            ?: throw IOException("Поток вывода Stockfish недоступен")

        val deadline = System.nanoTime() +
                TimeUnit.MILLISECONDS.toNanos(timeoutMs)

        while (true) {

            val remaining = deadline - System.nanoTime()

            if (remaining <= 0L) {
                throw TimeoutException(
                    "Stockfish не ответил вовремя.\n${getRecentOutput()}"
                )
            }

            val line = try {

                queue.poll(
                    remaining,
                    TimeUnit.NANOSECONDS
                )

            } catch (error: InterruptedException) {

                Thread.currentThread().interrupt()

                throw IOException(
                    "Ожидание ответа Stockfish прервано",
                    error
                )
            } ?: throw TimeoutException(
                "Истекло время ожидания Stockfish.\n${getRecentOutput()}"
            )

            if (line == END_OF_OUTPUT) {
                throw IOException(
                    "Процесс Stockfish завершился.\n${getRecentOutput()}"
                )
            }

            if (line.startsWith(READ_ERROR_PREFIX)) {
                throw IOException(line.removePrefix(READ_ERROR_PREFIX))
            }

            rememberOutput(line)

            if (condition(line)) {
                return line
            }
        }
    }

    /**
     * Преобразует ответ Stockfish bestmove в ChessMove.
     *
     * Пример: e2e4, e7e8q.
     */
    private fun parseBestMove(line: String): ChessMove? {

        val parts = line.trim().split(Regex("\\s+"))

        val uci = parts.getOrNull(1)?.lowercase()
            ?: throw IOException("Stockfish вернул некорректный bestmove")

        if (uci == "(none)" || uci == "0000") {
            return null
        }

        if (uci.length !in 4..5) {
            throw IOException("Некорректный UCI-ход: $uci")
        }

        if (
            uci[0] !in 'a'..'h' ||
            uci[1] !in '1'..'8' ||
            uci[2] !in 'a'..'h' ||
            uci[3] !in '1'..'8'
        ) {
            throw IOException("Некорректные координаты UCI-хода: $uci")
        }

        val from = Square(
            file = uci[0] - 'a',
            rank = uci[1] - '1'
        )

        val to = Square(
            file = uci[2] - 'a',
            rank = uci[3] - '1'
        )

        val promotion = if (uci.length == 5) {

            when (uci[4]) {
                'q' -> PieceType.QUEEN
                'r' -> PieceType.ROOK
                'b' -> PieceType.BISHOP
                'n' -> PieceType.KNIGHT

                else -> throw IOException(
                    "Неизвестная фигура превращения: $uci"
                )
            }

        } else {
            null
        }

        return ChessMove(
            from = from,
            to = to,
            promotion = promotion
        )
    }

     /**
     * настройка сложности и проверка состояния.
     */

    private fun setDifficultyLocked(difficulty: Difficulty) {

        require(difficulty.skillLevel in 0..20) {
            "Skill Level должен находиться в диапазоне 0–20"
        }

        sendCommandLocked(
            "setoption name Skill Level value ${difficulty.skillLevel}"
        )

        sendCommandLocked("isready")

        awaitOutputLocked(UCI_TIMEOUT_MS) {
            it == "readyok"
        }
    }

    private fun checkStartedLocked() {

        val currentProcess = process

        if (
            !started ||
            currentProcess == null ||
            !isProcessAlive(currentProcess)
        ) {
            throw IllegalStateException(
                "Stockfish не запущен. Сначала вызови start()."
            )
        }
    }

    /**
     * Сохраняет последние сообщения движка для диагностики.
     */
    private fun rememberOutput(line: String) {

        if (recentOutput.size >= MAX_DIAGNOSTIC_LINES) {
            recentOutput.removeFirst()
        }

        recentOutput.addLast(line)
    }

    private fun getRecentOutput(): String {

        return recentOutput.joinToString(
            separator = "\n"
        )
    }

    /**
     * Корректно завершает процесс Stockfish.
     */
    override fun close() {

        commandLock.withLock {
            stopLocked()
        }
    }

    private fun stopLocked() {

        val currentProcess = process

        if (currentProcess != null) {

            if (isProcessAlive(currentProcess)) {

                runCatching {
                    writer?.write("quit")
                    writer?.newLine()
                    writer?.flush()
                }

                waitForExit(currentProcess, PROCESS_STOP_TIMEOUT_MS)

                if (isProcessAlive(currentProcess)) {
                    currentProcess.destroy()
                    waitForExit(currentProcess, PROCESS_DESTROY_TIMEOUT_MS)
                }
            }

            runCatching { currentProcess.outputStream.close() }
            runCatching { currentProcess.inputStream.close() }
            runCatching { currentProcess.errorStream.close() }
        }

        outputReaderThread?.interrupt()

        writer = null
        process = null
        outputQueue = null
        outputReaderThread = null

        started = false
        recentOutput.clear()
    }

    /**
     * Проверяет состояние процесса без Process.isAlive(),
     * чтобы сохранить совместимость с minSdk 24.
     */
    private fun isProcessAlive(target: Process): Boolean {

        return try {
            target.exitValue()
            false
        } catch (_: IllegalThreadStateException) {
            true
        }
    }

    /**
     * Ограниченное ожидание завершения процесса.
     */
    private fun waitForExit(
        target: Process,
        timeoutMs: Long
    ) {

        val deadline = System.nanoTime() +
                TimeUnit.MILLISECONDS.toNanos(timeoutMs)

        while (
            isProcessAlive(target) &&
            System.nanoTime() < deadline
        ) {

            try {
                Thread.sleep(25L)
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
    }

    companion object {

        private const val ENGINE_FILE_NAME = "libstockfish.so"

        private const val DEFAULT_MOVE_TIME_MS = 1200L

        private const val MIN_MOVE_TIME_MS = 100L
        private const val MAX_MOVE_TIME_MS = 60_000L

        private const val UCI_TIMEOUT_MS = 15_000L
        private const val SEARCH_TIMEOUT_EXTRA_MS = 15_000L

        private const val PROCESS_STOP_TIMEOUT_MS = 1500L
        private const val PROCESS_DESTROY_TIMEOUT_MS = 500L

        private const val MAX_DIAGNOSTIC_LINES = 20

        private const val END_OF_OUTPUT = "\u0000STOCKFISH_END"
        private const val READ_ERROR_PREFIX = "\u0000STOCKFISH_ERROR:"
    }
}
