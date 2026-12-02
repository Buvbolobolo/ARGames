package com.example.argames.ui.ar

import android.Manifest
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import android.view.animation.OvershootInterpolator
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.argames.ar.ChessBoardNode
import com.example.argames.ar.GameOverUiController
import com.example.argames.ar.GameOverUiAction
import com.example.argames.ar.GameOverUiResult
import com.example.argames.ar.PlacementController
import com.example.argames.ar.PlacementIndicator
import com.example.argames.ar.PlacementResult
import com.example.argames.ar.PlacementStatus
import com.example.argames.game.Difficulty
import com.example.argames.game.PlayerColor
import com.google.android.filament.LightManager
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Pose
import io.github.sceneview.ar.ARScene
import io.github.sceneview.ar.node.AnchorNode
import io.github.sceneview.math.Scale
import io.github.sceneview.node.LightNode
import io.github.sceneview.node.Node
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberModelLoader
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

import android.view.MotionEvent

import com.example.argames.ar.BoardCoordinateMapper
import com.example.argames.game.Square

import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState

import com.example.argames.game.ChessGame
import com.example.argames.game.ChessMove
import com.example.argames.game.PieceType

import androidx.compose.runtime.rememberCoroutineScope
import com.example.argames.engine.StockfishEngine
import com.example.argames.game.Piece
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.unit.sp

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.text.style.TextAlign

/** Данные, которые читаются из потока AR-кадров и из UI, поэтому хранятся вне состояния Compose. */
private class ArHolder {
    @Volatile var lastResult: PlacementResult? = null

    @Volatile var latestFrame: Frame? = null
    @Volatile var placed: Boolean = false
    @Volatile var disposed: Boolean = false

    val chessGame = ChessGame()

    var boardNode: ChessBoardNode? = null
    var anchor: Anchor? = null
    var anchorNode: AnchorNode? = null
    var animator: ValueAnimator? = null

    // Контроллер трёхмерного интерфейса завершения партии.
    var gameOverUiController: GameOverUiController? = null

}

/** Рекурсивно удаляет узел и всех его детей. Дети удаляются раньше родителя. */
/** Рекурсивно удаляет узел и всех его детей. Дети удаляются раньше родителя. */
private fun destroyNodeTree(node: Node) {
    node.childNodes.toList().forEach { destroyNodeTree(it) }
    runCatching { node.destroy() }
}
@Composable
fun ArGameScreen(
    difficulty: Difficulty,
    playerColor: PlayerColor,
    onExit: () -> Unit
) {
    val context = LocalContext.current

    // --- Разрешение на камеру ---
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                    PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> hasCameraPermission = granted }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (!hasCameraPermission) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Для AR нужен доступ к камере")
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.padding(top = 16.dp)
                ) { Text("Разрешить") }
                Button(
                    onClick = onExit,
                    modifier = Modifier.padding(top = 8.dp)
                ) { Text("В меню") }
            }
        }
        return
    }

    // --- AR-сцена ---
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val materialLoader = rememberMaterialLoader(engine)

    val childNodes = remember { androidx.compose.runtime.mutableStateListOf<Node>() }

    val controller = remember { PlacementController() }
    val indicator = remember(engine, materialLoader) { PlacementIndicator(engine, materialLoader) }

    // Собственное освещение
    val keyLight = remember(engine) {
        LightNode(engine, LightManager.Type.DIRECTIONAL) {
            color(1.0f, 0.98f, 0.95f)
            intensity(80_000f)
            direction(-0.3f, -1.0f, -0.5f)
            castShadows(false)
        }
    }
    val fillLight = remember(engine) {
        LightNode(engine, LightManager.Type.DIRECTIONAL) {
            color(0.9f, 0.95f, 1.0f)
            intensity(35_000f)
            direction(0.6f, -0.4f, 0.7f)
            castShadows(false)
        }
    }

    LaunchedEffect(indicator, keyLight, fillLight) {
        childNodes.add(indicator.rootNode)
        childNodes.add(keyLight)
        childNodes.add(fillLight)
    }

    val holder = remember { ArHolder() }
    val viewSize = remember { intArrayOf(0, 0) }

    // Экземпляр шахматного движка.
    val stockfish = remember(context) {
        StockfishEngine(context)
    }

    // CoroutineScope для асинхронных операций.
    val coroutineScope = rememberCoroutineScope()

    // Готовность Stockfish к работе.
    var stockfishReady by remember {
        mutableStateOf(false)
    }

    // Ошибка запуска движка.
    var stockfishError by remember {
        mutableStateOf<String?>(null)
    }

    // Пока компьютер думает или выполняет свой ход,
    // пользователь не может делать новые ходы.
    var isComputerThinking by remember {
        mutableStateOf(false)
    }

    // Задача, выполняющая ход компьютера.
    var computerJob by remember {
        mutableStateOf<Job?>(null)
    }

    // Идентификатор текущей партии.
    // Защищает от применения устаревших результатов расчёта.
    var gameGeneration by remember {
        mutableStateOf(0)
    }

    // Нужно ли очищать таблицу поиска при следующем ходе компьютера.
    var needsNewEngineGame by remember {
        mutableStateOf(true)
    }

    var status by remember { mutableStateOf(PlacementStatus.NO_SURFACE) }
    var placed by remember { mutableStateOf(false) }

    // Последняя клетка, по которой пользователь коснулся доски.
    var tappedSquare by remember { mutableStateOf<Square?>(null) }

    // Сообщение для пользователя.
    var touchMessage by remember {
        mutableStateOf("Коснитесь клетки доски")
    }

    // Выбранная фигура.
    var selectedSquare by remember {
        mutableStateOf<Square?>(null)
    }

    // Текущий статус партии для верхней панели.
    var gameStatusText by remember {
        mutableStateOf("Ход белых")
    }

    // Если не null — партия завершена.
    // В этой переменной хранится сообщение о результате.
    var gameOverMessage by remember {
        mutableStateOf<String?>(null)
    }

    // Текущий результат завершённой партии.
    var gameOverResult by remember {
        mutableStateOf<GameOverUiResult?>(null)
    }

    // Список легальных ходов выбранной фигуры.
    var selectedLegalMoves by remember {
        mutableStateOf<List<ChessMove>>(emptyList())
    }

    // Флаг безопасного выхода
    var isExiting by remember { mutableStateOf(false) }

    // Запускаем Stockfish в фоновом потоке.
    LaunchedEffect(stockfish) {

        try {

            stockfish.start(difficulty)

            stockfishReady = true
            stockfishError = null

            gameStatusText = "Ход: белых"

        } catch (error: CancellationException) {

            throw error

        } catch (error: Exception) {

            stockfishReady = false

            stockfishError =
                "Не удалось запустить Stockfish: ${error.message}"

            touchMessage = stockfishError!!

            Toast.makeText(
                context,
                stockfishError,
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /**
     * Обновляет состояние партии и определяет её завершение.
     *
     * Возвращает true, если партия закончена.
     */
    fun updateGameStatus(): Boolean {

        val gameState = holder.chessGame.getGameState()

        when {

            // ШАХ И МАТ.
            gameState.isCheckmate -> {

                // При мате ход переходит проигравшей стороне.
                val winnerColor = if (
                    gameState.sideToMove == PlayerColor.WHITE
                ) {
                    PlayerColor.BLACK
                } else {
                    PlayerColor.WHITE
                }

                val winner = if (winnerColor == PlayerColor.WHITE) {
                    "белые"
                } else {
                    "чёрные"
                }

                // Сравниваем победителя с цветом игрока.
                gameOverResult = if (winnerColor == playerColor) {
                    GameOverUiResult.VICTORY
                } else {
                    GameOverUiResult.DEFEAT
                }

                gameOverMessage = "Мат! Победили $winner."
                gameStatusText = "Мат! Победа $winner"
                touchMessage = gameOverMessage!!

                return true
            }

            // ПАТ.
            gameState.isStalemate -> {

                gameOverResult = GameOverUiResult.DRAW

                gameOverMessage =
                    "Пат! Партия закончилась вничью."

                gameStatusText = "Пат — ничья"
                touchMessage = gameOverMessage!!

                return true
            }

            // ДРУГИЕ ВИДЫ НИЧЬЕЙ.
            gameState.isDraw -> {

                gameOverResult = GameOverUiResult.DRAW

                gameOverMessage =
                    "Партия закончилась вничью."

                gameStatusText = "Ничья"
                touchMessage = gameOverMessage!!

                return true
            }

            // ПАРТИЯ ПРОДОЛЖАЕТСЯ.
            else -> {

                gameOverResult = null

                gameStatusText = "Ход: ${gameState.sideToMove.title}"
                touchMessage = gameStatusText

                return false
            }
        }
    }


// Показываем 3D-интерфейс после завершения партии.
    LaunchedEffect(gameOverResult, gameGeneration) {

        val result = gameOverResult ?: return@LaunchedEffect

        val board = holder.boardNode ?: return@LaunchedEffect
        val currentGeneration = gameGeneration

        // Ждём окончания анимации, но не бесконечно.
        var waitTime = 0L
        val maxWaitTime = 2500L

        while (
            board.isAnimating &&
            !holder.disposed &&
            currentGeneration == gameGeneration &&
            holder.boardNode === board &&
            waitTime < maxWaitTime
        ) {
            delay(30L)
            waitTime += 30L
        }

        // Проверяем, что партия всё ещё завершена
        // и доска не была удалена или сброшена.
        if (
            holder.disposed ||
            !holder.placed ||
            currentGeneration != gameGeneration ||
            holder.boardNode !== board ||
            gameOverResult != result
        ) {
            return@LaunchedEffect
        }

        if (board.isAnimating) {
            android.util.Log.w(
                "GameOverUI",
                "Истекло время ожидания анимации. Показываем интерфейс принудительно."
            )
        }

        val uiController = holder.gameOverUiController

        if (uiController == null) {
            android.util.Log.e(
                "GameOverUI",
                "Контроллер интерфейса завершения партии отсутствует!"
            )
            return@LaunchedEffect
        }

        android.util.Log.i(
            "GameOverUI",
            "Партия завершена: $result. Запускаем отображение интерфейса."
        )

        uiController.show(result)
    }


    /**
     * Определяет съеденную фигуру.
     * Учитывает обычное взятие и взятие на проходе.
     */
    fun getCapturedPiece(
        move: ChessMove,
        movingPiece: Piece
    ): Piece? {

        val isEnPassant =
            movingPiece.type == PieceType.PAWN &&
                    move.from.file != move.to.file &&
                    holder.chessGame.getPieceAt(move.to) == null

        val capturedSquare = if (isEnPassant) {

            Square(
                move.to.file,
                move.from.rank
            )

        } else {
            move.to
        }

        return holder.chessGame.getPieceAt(capturedSquare)
    }

    /**
     * Запускает ответный ход компьютера.
     */
    fun startComputerTurn() {

        val gameState = holder.chessGame.getGameState()

        // Компьютер ходит только тогда, когда наступила его очередь.
        if (
            !stockfishReady ||
            holder.disposed ||
            !holder.placed ||
            gameOverMessage != null ||
            gameState.sideToMove == playerColor
        ) {
            return
        }

        val board = holder.boardNode ?: return

        // Запоминаем текущую партию и позицию.
        val currentGeneration = gameGeneration
        val fen = gameState.fen

        computerJob?.cancel()

        isComputerThinking = true
        touchMessage = "Stockfish рассчитывает ход..."

        computerJob = coroutineScope.launch {

            try {

                // При начале новой партии очищаем таблицу поиска Stockfish.
                if (needsNewEngineGame) {

                    stockfish.newGame()

                    if (currentGeneration != gameGeneration) {
                        return@launch
                    }

                    needsNewEngineGame = false
                }

                // Разное время расчёта для уровней сложности.
                val moveTime = when (difficulty) {
                    Difficulty.NOVICE -> 500L
                    Difficulty.EASY -> 800L
                    Difficulty.MEDIUM -> 1200L
                    Difficulty.STRONG -> 1800L
                }

                // Получаем лучший ход из Stockfish.
                val move = stockfish.findBestMove(
                    fen = fen,
                    moveTimeMs = moveTime
                )

                // Проверяем, что партия не была сброшена или закрыта.
                if (
                    currentGeneration != gameGeneration ||
                    holder.disposed ||
                    !holder.placed ||
                    holder.boardNode !== board
                ) {
                    return@launch
                }

                // Если ходов нет, проверяем завершение партии.
                if (move == null) {

                    if (!updateGameStatus()) {
                        throw IllegalStateException(
                            "Stockfish не вернул ход, хотя партия продолжается."
                        )
                    }

                    return@launch
                }

                // Дожидаемся окончания предыдущей анимации.
                while (board.isAnimating) {

                    delay(30L)

                    if (
                        currentGeneration != gameGeneration ||
                        holder.disposed ||
                        holder.boardNode !== board
                    ) {
                        return@launch
                    }
                }

                // Получаем информацию о перемещаемой фигуре.
                val movingPiece =
                    holder.chessGame.getPieceAt(move.from)
                        ?: throw IllegalStateException(
                            "На исходной клетке хода Stockfish нет фигуры."
                        )

                // Определяем съеденную фигуру.
                val capturedPiece = getCapturedPiece(
                    move = move,
                    movingPiece = movingPiece
                )

                // Обязательно проверяем ход через Chesslib.
                if (!holder.chessGame.makeMove(move)) {
                    throw IllegalStateException(
                        "Stockfish вернул недопустимый ход: ${move.toUci()}"
                    )
                }

                // Получаем фигуру после возможного превращения пешки.
                val resultingPiece =
                    holder.chessGame.getPieceAt(move.to)

                // Запускаем существующую 3D-анимацию.
                board.applyMove(
                    move = move,
                    movingPiece = movingPiece,
                    resultingPiece = resultingPiece,
                    capturedPiece = capturedPiece
                )

                // Обновляем шах, мат, пат и ничью.
                updateGameStatus()

            } catch (error: CancellationException) {

                throw error

            } catch (error: Exception) {

                if (
                    currentGeneration == gameGeneration &&
                    !holder.disposed
                ) {

                    touchMessage =
                        "Не удалось выполнить ход компьютера: ${error.message}"

                    Toast.makeText(
                        context,
                        touchMessage,
                        Toast.LENGTH_LONG
                    ).show()
                }

            } finally {

                // Старый расчёт не должен менять состояние новой партии.
                if (currentGeneration == gameGeneration) {
                    isComputerThinking = false
                }
            }
        }
    }

    // Перехватываем системную кнопку "Назад"
    BackHandler(enabled = !isExiting) {
        isExiting = true
    }

    // --- БЕЗОПАСНЫЙ ВЫХОД И ОЧИСТКА РЕСУРСОВ ---
    LaunchedEffect(isExiting) {
        if (isExiting) {
            // 1. Останавливаем активность AR
            holder.disposed = true

            // Отменяем незавершённый расчёт компьютера.
            gameGeneration++

            computerJob?.cancel()
            computerJob = null

            isComputerThinking = false

            // Останавливаем процесс Stockfish в фоновом потоке.
            withContext(Dispatchers.IO) {
                stockfish.close()
            }

            holder.animator?.cancel()
            holder.animator = null

            // Удаляем 3D-интерфейс и освобождаем его модели.
            holder.gameOverUiController?.clear()
            holder.gameOverUiController = null

            // Останавливаем анимации фигур и очищаем осколки.
            holder.boardNode?.cancelAnimations()
            holder.boardNode = null

            // 2. Отсоединяем якорь (сессия ещё жива — это безопасно)
            runCatching { holder.anchor?.detach() }
            holder.anchor = null

            // 3. Удаляем ВСЁ дерево узлов: дети раньше родителей.
            //    Это освобождает renderable'ы ДО того, как MaterialLoader
            //    начнёт уничтожать материалы (иначе Filament делает SIGABRT).
            val all = childNodes.toList()
            childNodes.clear()
            all.forEach { destroyNodeTree(it) }

            // Индикатор мог быть убран из списка при размещении доски
            if (all.none { it === indicator.rootNode }) {
                destroyNodeTree(indicator.rootNode)
            }
            holder.anchorNode = null

            // 4. Кадр на перерисовку пустой сцены
            delay(100.milliseconds)

            // 5. Безопасно выходим
            onExit()
        }
    }

    // Создать якорь и «заспавнить» доску
    fun placeBoard() {
        if (holder.disposed) return
        val result = holder.lastResult ?: return
        val plane = result.plane ?: return
        val pose = result.pose ?: return
        if (!result.status.valid) return

        try {
            val halfYaw = Math.toRadians(result.yawDeg.toDouble()).toFloat() / 2f
            val anchorPose = Pose(
                floatArrayOf(pose.tx(), pose.ty(), pose.tz()),
                floatArrayOf(0f, sin(halfYaw), 0f, cos(halfYaw))
            )
            val anchor = plane.createAnchor(anchorPose)

            val anchorNode = AnchorNode(engine = engine, anchor = anchor)
            val board = ChessBoardNode(
                eng = engine,
                materialLoader = materialLoader,
                modelLoader = modelLoader,
                coroutineScope = coroutineScope,
                flipForBlack = playerColor == PlayerColor.BLACK
            )

            // Создаём контроллер интерфейса завершения партии.
            holder.gameOverUiController?.clear()

            holder.gameOverUiController = GameOverUiController(
                engine = engine,
                modelLoader = modelLoader,
                coroutineScope = coroutineScope,
                parentNode = board,
                flipForBlack = playerColor == PlayerColor.BLACK
            )

            // Начинаем новую шахматную партию.
            holder.chessGame.reset()

            holder.boardNode = board

            selectedSquare = null
            selectedLegalMoves = emptyList()
            tappedSquare = null

            gameOverMessage = null
            gameOverResult = null
            gameStatusText = "Ход: белых"

            touchMessage = "Коснитесь фигуры, чтобы увидеть её легальные ходы"

            board.scale = Scale(0.01f, 0.01f, 0.01f)
            anchorNode.addChildNode(board)

            childNodes.remove(indicator.rootNode)
            childNodes.add(anchorNode)

            holder.anchor = anchor
            holder.anchorNode = anchorNode
            holder.placed = true
            placed = true

            tappedSquare = null
            touchMessage = "Коснитесь клетки, чтобы определить её координаты"

            // Начинается новая партия.
            gameGeneration++

            computerJob?.cancel()
            computerJob = null

            isComputerThinking = false
            needsNewEngineGame = true

            // Если человек выбрал чёрных,
            // первым ходит Stockfish белыми.
            if (playerColor == PlayerColor.BLACK) {
                startComputerTurn()
            }

            // Анимация появления: рост с лёгким «отскоком»
            holder.animator?.cancel()
            holder.animator = ValueAnimator.ofFloat(0.01f, 1f).apply {
                duration = 700
                interpolator = OvershootInterpolator(1.4f)
                addUpdateListener {
                    if (holder.disposed) return@addUpdateListener
                    val v = it.animatedValue as Float
                    board.scale = Scale(v, v, v)
                }
                start()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Не удалось разместить доску: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Начинает новую партию, сохраняя положение AR-доски.
     */
    fun restartGame() {

        if (holder.disposed || !holder.placed) return

        // Удаляем предыдущую плашку и кнопки.
        holder.gameOverUiController?.clear()

        // Отменяем возможный расчёт предыдущей партии.
        gameGeneration++

        computerJob?.cancel()
        computerJob = null

        isComputerThinking = false
        needsNewEngineGame = true

        // Сбрасываем шахматное ядро.
        holder.chessGame.reset()

        // Восстанавливаем исходное расположение 3D-фигур.
        holder.boardNode?.resetPieces()

        // Сбрасываем выбор.
        selectedSquare = null
        selectedLegalMoves = emptyList()
        tappedSquare = null

        // Сбрасываем результат предыдущей партии.
        gameOverMessage = null
        gameOverResult = null
        gameStatusText = "Ход: белых"

        touchMessage = "Новая партия! Ход белых."

        // Если игрок за чёрных, Stockfish сразу начинает игру.
        if (playerColor == PlayerColor.BLACK) {
            startComputerTurn()
        }
    }

    // Убрать доску и вернуться к выбору места
    fun resetBoard() {
        if (holder.disposed) return

        // Прерываем расчёт хода текущей партии.
        gameGeneration++

        computerJob?.cancel()
        computerJob = null

        isComputerThinking = false
        needsNewEngineGame = true

        holder.animator?.cancel()
        holder.animator = null

        // Удаляем интерфейс завершения партии.
        holder.gameOverUiController?.clear()
        holder.gameOverUiController = null

        // Сбрасываем подсветку и состояние шахматной партии.
        holder.boardNode?.cancelAnimations()
        holder.boardNode?.clearLegalMoveHighlights()
        holder.boardNode = null

        holder.chessGame.reset()

        selectedSquare = null
        selectedLegalMoves = emptyList()
        tappedSquare = null

        gameOverMessage = null
        gameOverResult = null
        gameStatusText = "Ход белых"

        touchMessage = "Коснитесь клетки доски"

        // Удаляем 3D-доску.
        holder.anchorNode?.let {
            childNodes.remove(it)
            destroyNodeTree(it)
        }

        // Отсоединяем AR-якорь.
        runCatching { holder.anchor?.detach() }

        holder.anchor = null
        holder.anchorNode = null
        holder.placed = false
        placed = false

        // Возвращаем индикатор поиска поверхности.
        if (!childNodes.contains(indicator.rootNode)) {
            childNodes.add(indicator.rootNode)
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        ARScene(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged {
                    viewSize[0] = it.width
                    viewSize[1] = it.height
                },
            childNodes = childNodes,
            engine = engine,
            modelLoader = modelLoader,
            materialLoader = materialLoader,
            planeRenderer = !placed,
            sessionConfiguration = { _, config ->
                config.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                config.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            },
            onTouchEvent = { event, hitResult ->

                if (!holder.placed || holder.disposed) {

                    false

                } else if (gameOverMessage != null) {

                    // Во время завершённой партии принимаем нажатия
                    // только по 3D-кнопкам.
                    if (event.actionMasked == MotionEvent.ACTION_UP) {

                        val action = holder.gameOverUiController
                            ?.actionFor(hitResult?.node)

                        when (action) {

                            GameOverUiAction.REPLAY -> {

                                // Запускаем новую партию.
                                restartGame()
                            }

                            GameOverUiAction.MENU -> {

                                // Возвращаемся в главное меню.
                                isExiting = true
                            }

                            null -> {
                                // Касание не попало ни в одну кнопку.
                            }
                        }
                    }

                    true

                } else if (
                    isComputerThinking ||
                    holder.boardNode?.isAnimating == true
                ) {
                    // Фигура ещё перемещается или разрушается.
                    // Не принимаем новые ходы до окончания анимации.
                    true
                } else {

                    if (event.action == MotionEvent.ACTION_UP) {

                        val frame = holder.latestFrame
                        val anchor = holder.anchor

                        if (frame == null || anchor == null) {

                            tappedSquare = null
                            touchMessage = "AR-сцена ещё не готова. Попробуйте снова."

                        } else {

                            // Строим луч из камеры через точку касания
                            // и ищем пересечение с горизонтальной плоскостью.
                            val boardHit = runCatching {

                                frame.hitTest(event).firstOrNull { hit ->

                                    val plane = hit.trackable as? Plane

                                    plane != null &&
                                            plane.trackingState == TrackingState.TRACKING &&
                                            plane.isPoseInPolygon(hit.hitPose)
                                }

                            }.getOrNull()

                            if (boardHit == null) {

                                tappedSquare = null
                                touchMessage = "Не удалось определить поверхность под этой точкой"

                            } else {

                                // Переводим мировые координаты точки
                                // в локальные координаты AR-якоря доски.
                                val localPose = anchor.pose
                                    .inverse()
                                    .compose(boardHit.hitPose)

                                // Получаем координаты шахматной клетки.
                                val square = BoardCoordinateMapper.toSquare(
                                    localX = localPose.tx(),
                                    localZ = localPose.tz(),
                                    flipForBlack = playerColor == PlayerColor.BLACK
                                )

                                if (square != null) {

                                    tappedSquare = square

                                    val notation = "${'a' + square.file}${square.rank + 1}"

                                    // Проверяем, является ли нажатая клетка
                                    // одним из легальных пунктов назначения.
                                    val selectedMove = selectedLegalMoves.firstOrNull {
                                        it.to == square
                                    }

                                    if (selectedMove != null) {

                                        // Если пешка достигает последнего ряда,
                                        // выбираем превращение в ферзя.
                                        // Позже добавим отдельное меню выбора фигуры.
                                        val moveToMake = selectedLegalMoves.firstOrNull {
                                            it.to == square &&
                                                    it.promotion == PieceType.QUEEN
                                        } ?: selectedMove

                                        // Получаем исходную клетку и фигуру до хода.
                                        val fromSquare = selectedSquare

                                        val movingPiece = fromSquare?.let {
                                            holder.chessGame.getPieceAt(it)
                                        }

                                        // Определяем, какую фигуру сейчас съедят.
                                        // Учитываем также взятие на проходе.
                                        val capturedPiece = if (
                                            movingPiece != null &&
                                            fromSquare != null
                                        ) {

                                            val isEnPassant =
                                                movingPiece.type == PieceType.PAWN &&
                                                        fromSquare.file != moveToMake.to.file &&
                                                        holder.chessGame.getPieceAt(moveToMake.to) == null

                                            val capturedSquare = if (isEnPassant) {
                                                Square(
                                                    moveToMake.to.file,
                                                    fromSquare.rank
                                                )
                                            } else {
                                                moveToMake.to
                                            }

                                            holder.chessGame.getPieceAt(capturedSquare)

                                        } else {
                                            null
                                        }

                                        val board = holder.boardNode

                                        if (
                                            fromSquare == null ||
                                            movingPiece == null ||
                                            board == null
                                        ) {

                                            touchMessage = "Не удалось выполнить ход. Выберите фигуру ещё раз."

                                        } else {

                                            // Сначала проверяем и выполняем ход в шахматном ядре.
                                            val moveSucceeded = holder.chessGame.makeMove(moveToMake)

                                            if (moveSucceeded) {

                                                // Получаем фигуру уже после выполнения хода.
                                                // Это важно для превращения пешки.
                                                val resultingPiece =
                                                    holder.chessGame.getPieceAt(moveToMake.to)

                                                // Обновляем положение 3D-фигур.
                                                board.applyMove(
                                                    move = moveToMake,
                                                    movingPiece = movingPiece,
                                                    resultingPiece = resultingPiece,
                                                    capturedPiece = capturedPiece
                                                )

                                                // Убираем старую подсветку.
                                                board.clearLegalMoveHighlights()

                                                // Сбрасываем выбор фигуры.
                                                selectedSquare = null
                                                selectedLegalMoves = emptyList()

                                                // Оставляем обозначение последней клетки.
                                                tappedSquare = square

                                                // Получаем актуальное состояние шахматной партии.
                                                val gameState = holder.chessGame.getGameState()

                                                // Обновляем состояние партии после хода человека.
                                                val gameFinished = updateGameStatus()

                                                // Если партия продолжается, запускаем ход компьютера.
                                                if (!gameFinished) {
                                                    startComputerTurn()
                                                }

                                            } else {

                                                touchMessage = "Этот ход не удалось выполнить."
                                            }
                                        }

                                    } else {

                                        val piece = holder.chessGame.getPieceAt(square)
                                        val gameState = holder.chessGame.getGameState()

                                        if (piece == null) {

                                            touchMessage = if (selectedSquare != null) {
                                                "Эта клетка не входит в список легальных ходов."
                                            } else {
                                                "На этой клетке нет фигуры. Выберите фигуру."
                                            }

                                        } else if (piece.color != gameState.sideToMove) {

                                            touchMessage =
                                                "Сейчас ход: ${gameState.sideToMove.title}. Выберите фигуру этого цвета."

                                        } else {

                                            // Пользователь выбрал фигуру, которой сейчас разрешено ходить.
                                            selectedSquare = square

                                            // Получаем все легальные ходы этой фигуры.
                                            val moves = holder.chessGame.getLegalMovesFrom(square)

                                            selectedLegalMoves = moves

                                            // Обновляем подсветку непосредственно на 3D-доске.
                                            holder.boardNode?.showLegalMoves(
                                                selectedSquare = square,
                                                moves = moves
                                            )

                                            val pieceName = when (piece.type) {
                                                PieceType.PAWN -> "пешка"
                                                PieceType.KNIGHT -> "конь"
                                                PieceType.BISHOP -> "слон"
                                                PieceType.ROOK -> "ладья"
                                                PieceType.QUEEN -> "ферзь"
                                                PieceType.KING -> "король"
                                            }

                                            touchMessage =
                                                "Выбрана фигура: $pieceName. Легальных ходов: ${moves.size}"
                                        }
                                    }

                                } else {

                                    tappedSquare = null
                                    touchMessage = "Нажмите внутри границ шахматной доски"
                                }
                            }
                        }
                    }

                    true
                }
            },

            onSessionUpdated = { _, frame ->

                if (!holder.disposed) {

                    // Сохраняем последний кадр для обработки касаний.
                    holder.latestFrame = frame

                    // Пока доска не размещена, продолжаем искать поверхность.
                    if (!holder.placed) {

                        runCatching {
                            val result = controller.update(
                                frame,
                                viewSize[0],
                                viewSize[1]
                            )

                            holder.lastResult = result
                            indicator.update(result)
                            status = result.status
                        }
                    }
                }
            }
        )

        // Перекрестие в центре (только пока выбираем место)
        if (!placed) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(14.dp)
                    .border(2.dp, Color.White, CircleShape)
            )
        }

        if (gameOverMessage == null) {

            // Верхняя панель.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(12.dp)
            ) {
                // Статус всегда закреплён в левом верхнем углу.
                if (placed && gameOverMessage == null) {
                    Text(
                        text = gameStatusText,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .background(
                                Color(0x99000000),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                // Кнопка всегда закреплена справа сверху.
                Button(
                    onClick = { isExiting = true },
                    enabled = !isExiting,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(52.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⌂",
                            fontSize = 24.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
        if (gameOverMessage == null) {

            // Нижняя панель — только необходимые кнопки.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!placed) {
                    Button(
                        onClick = { placeBoard() },
                        enabled = status.valid && stockfishReady
                    ) {
                        Text("Разместить доску")
                    }
                } else {
                    Button(
                        onClick = { resetBoard() }
                    ) {
                        Text("Переставить доску")
                    }
                }
            }
        }
    }
}