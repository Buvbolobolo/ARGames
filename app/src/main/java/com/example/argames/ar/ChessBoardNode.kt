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
/**
 * 3D-доска с фигурами. Локальные оси:
 *  +X: от поля a к полю h, +Z: к игроку (белые стоят на +Z), +Y: вверх.
 */
class ChessBoardNode(
    eng: Engine,
    materialLoader: MaterialLoader,
    flipForBlack: Boolean
) : Node(eng) {

    /** Узлы фигур по клеткам. На следующих этапах будем их двигать. */
    val pieceNodes = mutableMapOf<Square, Node>()

    // Сохраняем движок и материалы.
    // Они понадобятся при создании новой фигуры после превращения пешки.
    private val boardEngine = eng
    private val boardMaterials = BoardMaterials(materialLoader)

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
        buildBoard(eng, boardMaterials)
        spawnPieces(eng, boardMaterials)

        // Маркеры доступных ходов из предыдущего этапа.
        buildMoveMarkers(eng, boardMaterials)

        // Если игрок за чёрных, поворачиваем всю доску.
        if (flipForBlack) {
            rotation = Rotation(y = 180f)
        }
    }

    private fun buildBoard(eng: Engine, mats: BoardMaterials) {
        val cell = BoardDimensions.CELL

        // Деревянное основание и рамка
        addChildNode(
            CubeNode(
                engine = eng,
                size = Size(BoardDimensions.BOARD_SIZE + 0.04f, FRAME_HEIGHT, BoardDimensions.BOARD_SIZE + 0.04f),
                center = Position(0f, 0f, 0f),
                materialInstance = mats.frame
            ).apply { position = Position(0f, FRAME_HEIGHT / 2f, 0f) }
        )

        // 64 клетки. Клетка a1 тёмная.
        for (file in 0..7) {
            for (rank in 0..7) {
                val material = if ((file + rank) % 2 == 0) mats.darkSquare else mats.lightSquare
                val c = squareCenter(Square(file, rank))
                addChildNode(
                    CubeNode(
                        engine = eng,
                        size = Size(cell, SQUARE_HEIGHT, cell),
                        center = Position(0f, 0f, 0f),
                        materialInstance = material
                    ).apply { position = Position(c.x, FRAME_HEIGHT, c.z) }
                )
            }
        }
    }

    private fun spawnPieces(eng: Engine, mats: BoardMaterials) {
        for ((square, piece) in startingPosition()) {
            val node = PieceFactory.create(eng, piece, mats)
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

        // Удаляем съеденную фигуру и создаём эффект осколков.
        val capturedNode = pieceNodes.remove(capturedSquare)

        if (capturedNode != null) {

            val capturedColor = capturedPiece?.color
                ?: if (movingPiece.color == PlayerColor.WHITE) {
                    PlayerColor.BLACK
                } else {
                    PlayerColor.WHITE
                }

            val capturedCenter = squareCenter(capturedSquare)

            removeChildNode(capturedNode)
            destroyNodeTree(capturedNode)

            animateCaptureFragments(
                center = capturedCenter,
                color = capturedColor,
                generation = generation
            )
        }

        // Сразу обновляем логическое расположение 3D-узла.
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

        animateNodeToSquare(
            node = movingNode,
            from = move.from,
            to = move.to,
            jumpHeight = jumpHeight,
            generation = generation
        ) {

            // Превращение запускается после завершения движения пешки.
            if (isPromotion && resultingPiece != null) {

                animatePromotion(
                    square = move.to,
                    pawnNode = movingNode,
                    promotedPiece = resultingPiece,
                    generation = generation
                )
            }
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

        node.position = Position(
            start.x,
            SURFACE_Y,
            start.z
        )

        val animator = ValueAnimator.ofFloat(0f, 1f).apply {

            duration = 420L

            interpolator = AccelerateDecelerateInterpolator()

            addUpdateListener {

                val t = it.animatedValue as Float

                val x = start.x + (end.x - start.x) * t
                val z = start.z + (end.z - start.z) * t

                // Параболическая дуга для прыжка коня.
                val yOffset = jumpHeight * 4f * t * (1f - t)

                node.position = Position(
                    x,
                    SURFACE_Y + yOffset,
                    z
                )
            }
        }

        startTrackedAnimation(
            animator = animator,
            generation = generation
        ) {

            node.position = Position(
                end.x,
                SURFACE_Y,
                end.z
            )

            onFinished()
        }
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

            // Создаём новую фигуру.
            val promotedNode = PieceFactory.create(
                boardEngine,
                promotedPiece,
                boardMaterials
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