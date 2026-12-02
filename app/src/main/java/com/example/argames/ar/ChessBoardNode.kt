package com.example.argames.ar

import com.example.argames.game.Square
import com.example.argames.game.startingPosition
import com.google.android.filament.Engine
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Size
import io.github.sceneview.node.CubeNode
import io.github.sceneview.node.Node
import com.example.argames.game.ChessMove
import io.github.sceneview.node.CylinderNode

import com.example.argames.game.Piece
import com.example.argames.game.PieceType

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator

import io.github.sceneview.math.Scale

import kotlin.random.Random

import com.example.argames.game.PlayerColor

import io.github.sceneview.loaders.ModelLoader
import kotlinx.coroutines.CoroutineScope

import android.util.Log
import io.github.sceneview.node.ModelNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

import kotlin.math.atan2
import kotlin.math.abs
import kotlin.math.sqrt
/**
 * 3D-доска с фигурами. Локальные оси:
 *  +X: от поля a к полю h, +Z: к игроку (белые стоят на +Z), +Y: вверх.
 */
class ChessBoardNode(
    eng: Engine,
    materialLoader: MaterialLoader,
    private val modelLoader: ModelLoader,
    private val coroutineScope: CoroutineScope,
    flipForBlack: Boolean
) : Node(eng) {

    /** Узлы фигур по клеткам. На следующих этапах будем их двигать. */
    val pieceNodes = mutableMapOf<Square, Node>()

    // Сохраняем движок и материалы.
    // Они понадобятся при создании новой фигуры после превращения пешки.
    private val boardEngine = eng
    private val boardMaterials = BoardMaterials(materialLoader)

    // Загрузка и хранение Blender-модели доски.
    private var boardLoadJob: Job? = null
    private var boardModelNode: ModelNode? = null
    private var isDestroyed = false

    // Зелёные маркеры доступных ходов.
    private val legalMoveMarkers = mutableMapOf<Square, CylinderNode>()

    // Золотистый маркер выбранной фигуры.
    private var selectedSquareMarker: CylinderNode? = null

    // Все запущенные анимации.
    private val runningAnimators = mutableSetOf<ValueAnimator>()

    // Временные объекты: осколки и вспышки.
    private val temporaryNodes = mutableSetOf<Node>()

    // Номер поколения нужен, чтобы отменённые анимации
// не продолжали создавать объекты после сброса доски.
    private var animationGeneration = 0

    // Количество одновременно выполняющихся анимаций.
    private var pendingAnimations = 0

    // Пока выполняется анимация, запрещаем следующий ход.
    var isAnimating: Boolean = false
        private set

    init {
        buildBoard()
        spawnPieces(eng, boardMaterials)

        // Маркеры доступных ходов из предыдущего этапа.
        buildMoveMarkers(eng, boardMaterials)

        // Если игрок за чёрных, поворачиваем всю доску.
        if (flipForBlack) {
            rotation = Rotation(y = 180f)
        }
    }

    private fun buildBoard() {

        boardLoadJob = coroutineScope.launch {

            try {
                val assetPath = "models/board.glb"

                // Загружаем Blender-доску.
                val instance = modelLoader.loadModelInstance(assetPath)
                    ?: throw IllegalStateException(
                        "Не удалось загрузить модель доски: $assetPath"
                    )

                val loadedNode = ModelNode(
                    modelInstance = instance,
                    autoAnimate = false
                )

                // Доска могла быть удалена во время загрузки.
                if (isDestroyed || !isActive) {
                    modelLoader.destroyModel(loadedNode.model)
                    return@launch
                }

                // Получаем реальные размеры и центр модели.
                val center = loadedNode.center
                val extents = loadedNode.extents

                val bottomY = center.y - extents.y / 2f
                val topY = center.y + extents.y / 2f

                // Отдельный корень позволяет масштабировать
                // всю Blender-модель без изменения координат шахматной доски.
                val boardRoot = Node(boardEngine).apply {
                    scale = Scale(0.01f)
                }

                // Центрируем доску по X и Z.
                // Нижнюю точку совмещаем с Y = 0.
                loadedNode.position = Position(
                    -center.x,
                    -bottomY,
                    -center.z
                )

                boardModelNode = loadedNode

                // Сначала добавляем модель к корню.
                boardRoot.addChildNode(loadedNode)

                // Затем подключаем корень к шахматной доске.
                addChildNode(boardRoot)

                Log.i(
                    "GlbChessBoard",
                    """
                Модель доски загружена: $assetPath
                Renderable-узлов: ${loadedNode.renderableNodes.size}
                Размеры модели: $extents
                Центр модели: $center
                Нижняя точка до коррекции: $bottomY
                Верхняя точка до коррекции: $topY
                Высота доски в метрах: ${extents.y * 0.01f}
                Масштаб: ${boardRoot.scale}
                Родитель подключён: ${boardRoot.parent === this@ChessBoardNode}
                """.trimIndent()
                )

            } catch (error: CancellationException) {

                throw error

            } catch (error: Exception) {

                if (!isDestroyed) {
                    Log.e(
                        "GlbChessBoard",
                        "Ошибка загрузки Blender-доски",
                        error
                    )
                }
            }
        }
    }

    private fun spawnPieces(eng: Engine, mats: BoardMaterials) {
        for ((square, piece) in startingPosition()) {
            val node = PieceFactory.create(
                engine = eng,
                piece = piece,
                mats = mats,
                modelLoader = modelLoader,
                coroutineScope = coroutineScope
            )
            val c = squareCenter(square)
            node.position = Position(c.x, SURFACE_Y, c.z)
            // Чёрные смотрят в противоположную сторону (на белых)
            if (piece.color == com.example.argames.game.PlayerColor.BLACK) {
                node.rotation = Rotation(y = 180f)
            }
            addChildNode(node)
            pieceNodes[square] = node
        }
    }

    /**
     * Создаёт невидимые маркеры на всех 64 клетках.
     * Позже мы будем включать видимость нужных маркеров.
     */
    private fun buildMoveMarkers(
        eng: Engine,
        mats: BoardMaterials
    ) {

        for (file in 0..7) {
            for (rank in 0..7) {

                val square = Square(file, rank)
                val center = squareCenter(square)

                val marker = CylinderNode(
                    engine = eng,
                    radius = 0.0185f,
                    height = 0.0012f,
                    center = Position(0f, 0f, 0f),
                    materialInstance = mats.legalMove
                ).apply {

                    position = Position(
                        center.x,
                        SURFACE_Y + 0.0008f,
                        center.z
                    )

                    isVisible = false
                }

                addChildNode(marker)
                legalMoveMarkers[square] = marker
            }
        }

        // Маркер выбранной фигуры.
        val selectedMarker = CylinderNode(
            engine = eng,
            radius = 0.0225f,
            height = 0.0012f,
            center = Position(0f, 0f, 0f),
            materialInstance = mats.selectedSquare
        ).apply {

            position = Position(
                0f,
                SURFACE_Y + 0.0008f,
                0f
            )

            isVisible = false
        }

        addChildNode(selectedMarker)

        selectedSquareMarker = selectedMarker
    }

    /**
     * Показывает выбранную клетку и все доступные клетки для хода.
     */
    fun showLegalMoves(
        selectedSquare: Square?,
        moves: List<ChessMove>
    ) {

        // Сначала скрываем все старые маркеры.
        legalMoveMarkers.values.forEach {
            it.isVisible = false
        }

        selectedSquareMarker?.isVisible = false

        // Если фигура не выбрана, больше ничего не показываем.
        if (selectedSquare == null) {
            return
        }

        // Подсвечиваем выбранную клетку золотистым.
        val selectedCenter = squareCenter(selectedSquare)

        selectedSquareMarker?.apply {
            position = Position(
                selectedCenter.x,
                SURFACE_Y + 0.0008f,
                selectedCenter.z
            )

            isVisible = true
        }

        // Показываем все разрешённые клетки зелёным.
        for (move in moves) {

            legalMoveMarkers[move.to]?.isVisible = true
        }
    }

    /**
     * Убирает всю подсветку.
     */
    fun clearLegalMoveHighlights() {

        showLegalMoves(
            selectedSquare = null,
            moves = emptyList()
        )
    }

    /**
     * Возвращает все 3D-фигуры на исходные позиции.
     * Используется при начале новой партии.
     */
    fun resetPieces() {

        // Прерываем все запущенные анимации.
        cancelAnimations()

        // Убираем подсветку.
        clearLegalMoveHighlights()

        // Удаляем все существующие фигуры.
        pieceNodes.keys.toList().forEach { square ->
            removePieceNode(square)
        }

        // Создаём начальную расстановку заново.
        spawnPieces(
            boardEngine,
            boardMaterials
        )
    }

    /**
     * Выполняет визуальное перемещение фигуры на 3D-доске.
     *
     * move — выполненный шахматный ход.
     * movingPiece — фигура до выполнения хода.
     * resultingPiece — фигура после хода (важно для превращения пешки).
     */
    /**
     * Выполняет шахматный ход с анимацией.
     */
    fun applyMove(
        move: ChessMove,
        movingPiece: Piece,
        resultingPiece: Piece?,
        capturedPiece: Piece?
    ) {

        if (isAnimating) return

        val generation = animationGeneration

        val movingNode = pieceNodes.remove(move.from) ?: return

        // Проверяем взятие на проходе.
        val isEnPassant =
            movingPiece.type == PieceType.PAWN &&
                    move.from.file != move.to.file &&
                    !pieceNodes.containsKey(move.to)

        val capturedSquare = if (isEnPassant) {
            Square(move.to.file, move.from.rank)
        } else {
            move.to
        }

        // Убираем побеждённую фигуру из логической карты,
        // но пока оставляем её видимой на доске.
        val capturedNode = pieceNodes.remove(capturedSquare)

        if (capturedNode != null) {
            // Временно отслеживаем узел, чтобы корректно удалить
            // его при сбросе или отмене анимаций.
            temporaryNodes.add(capturedNode)
        }

        // Обновляем логическое расположение атакующей фигуры.
        pieceNodes[move.to] = movingNode

        // Рокировка: одновременно запускаем перемещение ладьи.
        if (
            movingPiece.type == PieceType.KING &&
            kotlin.math.abs(move.to.file - move.from.file) == 2
        ) {
            moveRookForCastling(
                move = move,
                generation = generation
            )
        }

        val isPromotion =
            movingPiece.type == PieceType.PAWN &&
                    (move.to.rank == 0 || move.to.rank == 7) &&
                    resultingPiece != null &&
                    resultingPiece.type != PieceType.PAWN

        // Конь движется по дуге, остальные фигуры — по прямой.
        val jumpHeight = if (
            movingPiece.type == PieceType.KNIGHT
        ) {
            0.085f
        } else {
            0f
        }

        // Общая логика, выполняемая после окончания перемещения.
        val onMoveFinished: () -> Unit = {

            if (isPromotion && resultingPiece != null) {

                animatePromotion(
                    square = move.to,
                    pawnNode = movingNode,
                    promotedPiece = resultingPiece,
                    generation = generation
                )
            }
        }

        // Если действительно было взятие — запускаем сцену атаки.
        if (capturedNode != null) {

            animateCaptureSequence(
                node = movingNode,
                capturedNode = capturedNode,
                from = move.from,
                to = move.to,
                capturedSquare = capturedSquare,
                movingPiece = movingPiece,
                capturedPiece = capturedPiece,
                jumpHeight = jumpHeight,
                generation = generation,
                onFinished = onMoveFinished
            )

        } else {

            // Обычные ходы оставляем без изменений.
            animateNodeToSquare(
                node = movingNode,
                from = move.from,
                to = move.to,
                jumpHeight = jumpHeight,
                generation = generation,
                onFinished = onMoveFinished
            )
        }
    }

    /**
     * Плавно перемещает 3D-фигуру между двумя клетками.
     */
    private fun animateNodeToSquare(
        node: Node,
        from: Square,
        to: Square,
        jumpHeight: Float,
        generation: Int,
        onFinished: () -> Unit = {}
    ) {

        val start = squareCenter(from)
        val end = squareCenter(to)

        animateNodeToPosition(
            node = node,
            start = Position(start.x, SURFACE_Y, start.z),
            end = Position(end.x, SURFACE_Y, end.z),
            jumpHeight = jumpHeight,
            generation = generation,
            duration = 420L,
            onFinished = onFinished
        )
    }

    /**
     * Перемещает фигуру между произвольными координатами доски.
     */
    private fun animateNodeToPosition(
        node: Node,
        start: Position,
        end: Position,
        jumpHeight: Float,
        generation: Int,
        duration: Long = 420L,
        onFinished: () -> Unit = {}
    ) {

        node.position = start

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {

            this.duration = duration

            interpolator = AccelerateDecelerateInterpolator()

            addUpdateListener {

                val t = it.animatedValue as Float

                val x = start.x + (end.x - start.x) * t
                val z = start.z + (end.z - start.z) * t

                val baseY = start.y + (end.y - start.y) * t

                // Параболическая дуга для прыжка.
                val yOffset = jumpHeight * 4f * t * (1f - t)

                node.position = Position(
                    x,
                    baseY + yOffset,
                    z
                )
            }
        }

        startTrackedAnimation(
            animator = animator,
            generation = generation
        ) {

            node.position = end

            onFinished()
        }
    }

    /**
     * Полная последовательность взятия:
     * поворот -> подход -> Blender-атака -> взятие -> возврат поворота.
     */
    private fun animateCaptureSequence(
        node: Node,
        capturedNode: Node,
        from: Square,
        to: Square,
        capturedSquare: Square,
        movingPiece: Piece,
        capturedPiece: Piece?,
        jumpHeight: Float,
        generation: Int,
        onFinished: () -> Unit
    ) {

        val fromCenter = squareCenter(from)
        val targetCenter = squareCenter(capturedSquare)
        val finalCenter = squareCenter(to)

        // Вектор от атакующей фигуры к цели.
        val dx = targetCenter.x - fromCenter.x
        val dz = targetCenter.z - fromCenter.z

        val distance = sqrt(dx * dx + dz * dz)
            .coerceAtLeast(0.0001f)

        // Останавливаемся за одну клетку до цели.
        val approachDistance = minOf(
            BoardDimensions.CELL,
            distance
        )

        val approachRatio =
            ((distance - approachDistance) / distance)
                .coerceIn(0f, 1f)

        val startPosition = Position(
            fromCenter.x,
            SURFACE_Y,
            fromCenter.z
        )

        val approachPosition = Position(
            fromCenter.x + dx * approachRatio,
            SURFACE_Y,
            fromCenter.z + dz * approachRatio
        )

        val finalPosition = Position(
            finalCenter.x,
            SURFACE_Y,
            finalCenter.z
        )

        // Исходное направление фигур относительно доски:
        // белые смотрят в сторону -Z, чёрные — в сторону +Z.
        val baseYaw = when (movingPiece.color) {
            PlayerColor.WHITE -> 0f
            PlayerColor.BLACK -> 180f
        }

        // Вычисляем направление от атакующей фигуры к противнику.
        val targetYaw = Math.toDegrees(
            atan2(-dx.toDouble(), -dz.toDouble())
        ).toFloat()

        val turnDelta = shortestAngleDelta(
            targetYaw - baseYaw
        )

        val attackYaw = baseYaw + turnDelta

        // Шаг 1. Поворачиваем атакующую фигуру.
        val approach = {

            // Шаг 2. Подходим к противнику.
            animateNodeToPosition(
                node = node,
                start = startPosition,
                end = approachPosition,
                jumpHeight = jumpHeight,
                generation = generation,
                duration = 260L
            ) {

                // Шаг 3. Запускаем Blender-анимацию атаки.
                val attackDuration =
                    (node as? PieceAttackAnimation)
                        ?.playAttackAnimation() ?: 0L

                val afterAttack = {

                    if (generation == animationGeneration) {

                        // Убираем побеждённую фигуру.
                        removeTemporaryNode(capturedNode)

                        val capturedColor = capturedPiece?.color
                            ?: if (movingPiece.color == PlayerColor.WHITE) {
                                PlayerColor.BLACK
                            } else {
                                PlayerColor.WHITE
                            }

                        // Эффект разрушения побеждённой фигуры.
                        animateCaptureFragments(
                            center = targetCenter,
                            color = capturedColor,
                            generation = generation
                        )

                        // Шаг 4. Атакующая фигура занимает клетку противника.
                        animateNodeToPosition(
                            node = node,
                            start = approachPosition,
                            end = finalPosition,
                            jumpHeight = 0f,
                            generation = generation,
                            duration = 240L
                        ) {

                            // Шаг 5. Возвращаем исходное направление.
                            if (abs(turnDelta) > 1f) {

                                animateNodeRotation(
                                    node = node,
                                    fromYaw = attackYaw,
                                    toYaw = baseYaw,
                                    generation = generation,
                                    duration = 180L,
                                    onFinished = onFinished
                                )

                            } else {

                                node.rotation = Rotation(y = baseYaw)
                                onFinished()
                            }
                        }
                    }
                }

                // Удерживаем isAnimating активным на всё время
                // воспроизведения Blender-анимации.
                if (attackDuration > 0L) {

                    val waitAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                        duration = attackDuration
                    }

                    startTrackedAnimation(
                        animator = waitAnimator,
                        generation = generation,
                        onFinished = afterAttack
                    )

                } else {

                    // Если GLB не содержит анимации,
                    // всё равно корректно завершаем взятие.
                    afterAttack()
                }
            }
        }

        if (abs(turnDelta) > 1f) {

            animateNodeRotation(
                node = node,
                fromYaw = baseYaw,
                toYaw = attackYaw,
                generation = generation,
                duration = 180L,
                onFinished = approach
            )

        } else {

            approach()
        }
    }

    /**
     * Плавно поворачивает фигуру вокруг вертикальной оси.
     */
    private fun animateNodeRotation(
        node: Node,
        fromYaw: Float,
        toYaw: Float,
        generation: Int,
        duration: Long = 180L,
        onFinished: () -> Unit = {}
    ) {

        val delta = shortestAngleDelta(toYaw - fromYaw)

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {

            this.duration = duration

            interpolator = AccelerateDecelerateInterpolator()

            addUpdateListener {

                val t = it.animatedValue as Float

                node.rotation = Rotation(
                    y = fromYaw + delta * t
                )
            }
        }

        startTrackedAnimation(
            animator = animator,
            generation = generation
        ) {

            node.rotation = Rotation(y = toYaw)

            onFinished()
        }
    }

    /**
     * Выбирает кратчайший угол поворота.
     */
    private fun shortestAngleDelta(angle: Float): Float {

        var result = angle % 360f

        if (result > 180f) {
            result -= 360f
        }

        if (result < -180f) {
            result += 360f
        }

        return result
    }

    /**
     * Перемещает ладью при рокировке.
     */
    private fun moveRookForCastling(
        move: ChessMove,
        generation: Int
    ) {

        val kingSide = move.to.file > move.from.file

        val rookFrom = Square(
            file = if (kingSide) 7 else 0,
            rank = move.from.rank
        )

        val rookTo = Square(
            file = if (kingSide) 5 else 3,
            rank = move.from.rank
        )

        val rookNode = pieceNodes.remove(rookFrom) ?: return

        pieceNodes[rookTo] = rookNode

        animateNodeToSquare(
            node = rookNode,
            from = rookFrom,
            to = rookTo,
            jumpHeight = 0f,
            generation = generation
        )
    }

    /**
     * Разрушает съеденную фигуру на 20 маленьких осколков.
     */
    private fun animateCaptureFragments(
        center: Position,
        color: PlayerColor,
        generation: Int
    ) {

        val random = Random.Default

        val fragmentMaterial = if (color == PlayerColor.WHITE) {
            boardMaterials.whitePiece
        } else {
            boardMaterials.blackPiece
        }

        data class FragmentMotion(
            val node: Node,
            val vx: Float,
            val vy: Float,
            val vz: Float,
            val rotationX: Float,
            val rotationY: Float,
            val rotationZ: Float,
            val spinX: Float,
            val spinY: Float,
            val spinZ: Float
        )

        val fragments = mutableListOf<FragmentMotion>()

        repeat(20) {

            val dimension = 0.0035f + random.nextFloat() * 0.0035f

            val fragment = CubeNode(
                engine = boardEngine,
                size = Size(
                    dimension,
                    dimension,
                    dimension
                ),
                center = Position(0f, 0f, 0f),
                materialInstance = fragmentMaterial
            ).apply {

                position = Position(
                    center.x,
                    SURFACE_Y + 0.035f,
                    center.z
                )
            }

            addChildNode(fragment)
            temporaryNodes.add(fragment)

            fragments.add(
                FragmentMotion(
                    node = fragment,
                    vx = (random.nextFloat() - 0.5f) * 0.22f,
                    vy = 0.08f + random.nextFloat() * 0.16f,
                    vz = (random.nextFloat() - 0.5f) * 0.22f,
                    rotationX = random.nextFloat() * 360f,
                    rotationY = random.nextFloat() * 360f,
                    rotationZ = random.nextFloat() * 360f,
                    spinX = (random.nextFloat() - 0.5f) * 900f,
                    spinY = (random.nextFloat() - 0.5f) * 900f,
                    spinZ = (random.nextFloat() - 0.5f) * 900f
                )
            )
        }

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {

            duration = 700L

            addUpdateListener {

                val progress = it.animatedValue as Float
                val time = progress * 0.7f

                for (fragment in fragments) {

                    val y = SURFACE_Y + 0.035f +
                            fragment.vy * time -
                            0.5f * 0.55f * time * time

                    fragment.node.position = Position(
                        center.x + fragment.vx * time,
                        y,
                        center.z + fragment.vz * time
                    )

                    fragment.node.rotation = Rotation(
                        x = fragment.rotationX + fragment.spinX * progress,
                        y = fragment.rotationY + fragment.spinY * progress,
                        z = fragment.rotationZ + fragment.spinZ * progress
                    )

                    // Осколки постепенно уменьшаются.
                    val scale = (1f - progress).coerceAtLeast(0.04f)

                    fragment.node.scale = Scale(
                        scale,
                        scale,
                        scale
                    )
                }
            }
        }

        startTrackedAnimation(
            animator = animator,
            generation = generation
        ) {

            fragments.forEach { fragment ->
                removeTemporaryNode(fragment.node)
            }
        }
    }

    /**
     * Превращает пешку в новую фигуру.
     */
    private fun animatePromotion(
        square: Square,
        pawnNode: Node,
        promotedPiece: Piece,
        generation: Int
    ) {

        // Сначала пешка уменьшается до нуля.
        val shrinkAnimator = ValueAnimator.ofFloat(1f, 0.01f).apply {

            duration = 170L

            addUpdateListener {

                val value = it.animatedValue as Float

                pawnNode.scale = Scale(
                    value,
                    value,
                    value
                )
            }
        }

        startTrackedAnimation(
            animator = shrinkAnimator,
            generation = generation
        ) {

            pieceNodes.remove(square)

            removeChildNode(pawnNode)
            destroyNodeTree(pawnNode)

            // Затем появляется короткая золотистая вспышка.
            showPromotionFlash(
                square = square,
                promotedPiece = promotedPiece,
                generation = generation
            )
        }
    }

    /**
     * Создаёт вспышку превращения и затем новую фигуру.
     */
    private fun showPromotionFlash(
        square: Square,
        promotedPiece: Piece,
        generation: Int
    ) {

        val center = squareCenter(square)

        val flash = CylinderNode(
            engine = boardEngine,
            radius = 0.028f,
            height = 0.0015f,
            center = Position(0f, 0f, 0f),
            materialInstance = boardMaterials.selectedSquare
        ).apply {

            position = Position(
                center.x,
                SURFACE_Y + 0.002f,
                center.z
            )

            scale = Scale(0.05f, 0.05f, 0.05f)
        }

        addChildNode(flash)
        temporaryNodes.add(flash)

        val flashAnimator = ValueAnimator.ofFloat(0.05f, 1f).apply {

            duration = 240L

            interpolator = OvershootInterpolator(2f)

            addUpdateListener {

                val value = it.animatedValue as Float

                flash.scale = Scale(
                    value,
                    value,
                    value
                )
            }
        }

        startTrackedAnimation(
            animator = flashAnimator,
            generation = generation
        ) {

            removeTemporaryNode(flash)

            // Создаём новую фигуру из GLB-модели.
            val promotedNode = PieceFactory.create(
                engine = boardEngine,
                piece = promotedPiece,
                mats = boardMaterials,
                modelLoader = modelLoader,
                coroutineScope = coroutineScope
            )

            promotedNode.position = Position(
                center.x,
                SURFACE_Y,
                center.z
            )

            promotedNode.scale = Scale(
                0.05f,
                0.05f,
                0.05f
            )

            if (promotedPiece.color == PlayerColor.BLACK) {
                promotedNode.rotation = Rotation(y = 180f)
            }

            addChildNode(promotedNode)
            pieceNodes[square] = promotedNode

            // Новая фигура увеличивается с лёгким отскоком.
            val growAnimator = ValueAnimator.ofFloat(0.05f, 1f).apply {

                duration = 380L

                interpolator = OvershootInterpolator(2.5f)

                addUpdateListener {

                    val value = it.animatedValue as Float

                    promotedNode.scale = Scale(
                        value,
                        value,
                        value
                    )
                }
            }

            startTrackedAnimation(
                animator = growAnimator,
                generation = generation
            ) {
                promotedNode.scale = Scale(1f, 1f, 1f)
            }
        }
    }

    /**
     * Регистрирует анимацию и отслеживает её завершение.
     */
    private fun startTrackedAnimation(
        animator: ValueAnimator,
        generation: Int,
        onFinished: () -> Unit = {}
    ) {

        runningAnimators.add(animator)

        pendingAnimations++
        isAnimating = true

        animator.addListener(
            object : AnimatorListenerAdapter() {

                private var handled = false

                override fun onAnimationEnd(animation: Animator) {

                    if (handled) return
                    handled = true

                    runningAnimators.remove(animator)

                    try {
                        if (generation == animationGeneration) {
                            onFinished()
                        }
                    } finally {

                        pendingAnimations =
                            (pendingAnimations - 1).coerceAtLeast(0)

                        isAnimating = pendingAnimations > 0
                    }
                }
            }
        )

        animator.start()
    }

    /**
     * Удаляет временный объект сцены.
     */
    private fun removeTemporaryNode(node: Node) {

        temporaryNodes.remove(node)

        removeChildNode(node)

        destroyNodeTree(node)
    }

    /**
     * Отменяет все анимации и удаляет временные объекты.
     */
    fun cancelAnimations() {

        animationGeneration++

        val animations = runningAnimators.toList()

        runningAnimators.clear()

        pendingAnimations = 0
        isAnimating = false

        animations.forEach {
            it.cancel()
        }

        temporaryNodes.toList().forEach {
            removeTemporaryNode(it)
        }
    }

    /**
     * Удаляет фигуру с указанной клетки.
     */
    private fun removePieceNode(square: Square) {

        val node = pieceNodes.remove(square) ?: return

        removeChildNode(node)

        destroyNodeTree(node)
    }

    /**
     * Рекурсивно уничтожает дерево 3D-узлов.
     */
    private fun destroyNodeTree(node: Node) {

        node.childNodes.toList().forEach { child ->

            node.removeChildNode(child)

            destroyNodeTree(child)
        }

        node.destroy()
    }

    override fun destroy() {

        if (isDestroyed) return

        isDestroyed = true

        // Останавливаем незавершённую загрузку доски.
        boardLoadJob?.cancel()
        boardLoadJob = null

        // Уничтожаем дочерние узлы.
        childNodes.toList().forEach { child ->

            removeChildNode(child)

            destroyNodeTree(child)
        }

        // Освобождаем ресурсы GLB-модели.
        boardModelNode?.let { loadedModel ->

            runCatching {
                modelLoader.destroyModel(loadedModel.model)
            }
        }

        boardModelNode = null

        super.destroy()
    }

    companion object {
        const val FRAME_HEIGHT = 0.012f
        const val SQUARE_HEIGHT = 0.003f
        /** Высота верхней поверхности клеток над основанием доски. */
        const val SURFACE_Y = FRAME_HEIGHT + SQUARE_HEIGHT / 2f

        /** Центр клетки в локальных координатах доски (y = 0). */
        fun squareCenter(sq: Square): Position {
            val cell = BoardDimensions.CELL
            val x = (sq.file - 3.5f) * cell
            val z = (3.5f - sq.rank) * cell // rank 1 (индекс 0) ближе к игроку (+Z)
            return Position(x, 0f, z)
        }
    }
}