package com.example.argames.ar

import androidx.compose.ui.graphics.Color
import com.example.argames.game.Piece
import com.example.argames.game.PieceType
import com.example.argames.game.PlayerColor
import com.google.android.filament.Engine
import com.google.android.filament.MaterialInstance
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Size
import io.github.sceneview.math.Scale
import io.github.sceneview.node.CubeNode
import io.github.sceneview.node.CylinderNode
import io.github.sceneview.node.Node
import io.github.sceneview.node.SphereNode

import android.util.Log

import io.github.sceneview.loaders.ModelLoader
import io.github.sceneview.node.ModelNode

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import io.github.sceneview.model.model

interface PieceAttackAnimation {
    fun playAttackAnimation(): Long
}

/** Все цвета (материалы) создаются один раз и используются всеми узлами. */
class BoardMaterials(materialLoader: MaterialLoader) {

    val lightSquare: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFFE8D5B0))

    val darkSquare: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFF8B5A2B))

    val frame: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFF3E2723))

    val whitePiece: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFFF5F5F5))

    val blackPiece: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFF212121))

    // Зелёный цвет доступных ходов.
    val legalMove: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFF00C853))

    // Золотистый цвет выбранной клетки.
    val selectedSquare: MaterialInstance =
        materialLoader.createColorInstance(Color(0xFFFFC107))
}

/**
 * Узел Blender-фигуры, загружаемой из GLB.
 *
 * Сам узел создаётся сразу, а модель добавляется после
 * асинхронной загрузки. Благодаря этому ChessBoardNode
 * может сразу назначить фигуре позицию и поворот.
 */
private class GlbPieceRoot(
    engine: Engine,
    private val modelLoader: ModelLoader,
    private val coroutineScope: CoroutineScope,
    private val piece: Piece,
    private val materials: BoardMaterials
) : Node(engine), PieceAttackAnimation {

    private var modelNode: ModelNode? = null
    private var loadJob: Job? = null
    private var disposed = false

    init {
        // Масштабируем Blender-модели для AR-сцены.
        // Королева сохраняет уже проверенный размер.
        scale = when (piece.type) {
            PieceType.QUEEN -> Scale(0.01f, 0.015f, 0.01f)
            else -> Scale(0.01f)
        }
    }

    fun load(assetPath: String) {
        loadJob = coroutineScope.launch {

            try {
                val instance = modelLoader.loadModelInstance(assetPath)
                    ?: throw IllegalStateException(
                        "Не удалось загрузить GLB: $assetPath"
                    )

                // Доска могла быть удалена, пока модель загружалась.
                if (disposed || !isActive) {
                    modelLoader.destroyModel(instance.model)
                    return@launch
                }

                val loadedNode = ModelNode(
                    modelInstance = instance,
                    autoAnimate = false
                )

// Получаем центр и размеры геометрии GLB.
                val center = loadedNode.center
                val extents = loadedNode.extents

// Находим нижнюю точку модели по оси Y.
                val bottomY = center.y - extents.y / 2f

                loadedNode.rotation = when (piece.color) {
                    PlayerColor.WHITE -> Rotation(y = 0f)
                    PlayerColor.BLACK -> Rotation(y = 180f)
                }

                loadedNode.position = when (piece.color) {
                    PlayerColor.WHITE -> Position(
                        -center.x,
                        -bottomY,
                        -center.z
                    )

                    PlayerColor.BLACK -> Position(
                        center.x,
                        -bottomY,
                        center.z
                    )
                }

                modelNode = loadedNode
                addChildNode(loadedNode)

                Log.i(
                    "GlbPieceRoot",
                    """
                    Модель: $assetPath
                    Анимаций: ${loadedNode.animationCount}
                    Количество renderable-узлов: ${loadedNode.renderableNodes.size}
                    Размер модели (extents): ${loadedNode.extents}
                    Центр модели: ${loadedNode.center}
                    Масштаб модели: ${loadedNode.scale}
                    Видимость модели: ${loadedNode.isVisible}
                    Родитель подключён: ${'$'}{loadedNode.parent === this@GlbPieceRoot}
                    """.trimIndent()
                )

            } catch (error: CancellationException) {

                throw error

            } catch (error: Exception) {

                if (!disposed) {
                    Log.e(
                        "GlbPieceRoot",
                        "Ошибка загрузки $assetPath. " +
                                "Используется старая процедурная модель.",
                        error
                    )

                    // Процедурная модель уже использует метры,
                    // поэтому возвращаем исходный масштаб.
                    scale = Scale(1f)

                    // Если GLB не загрузился, фигура всё равно останется
                    // на доске в прежнем виде.
                    addChildNode(
                        PieceFactory.create(
                            engine = engine,
                            piece = piece,
                            mats = materials
                        )
                    )
                }
            }
        }
    }

    override fun playAttackAnimation(): Long {

        val loadedNode = modelNode ?: return 0L

        // Проверяем, есть ли в модели анимации.
        if (loadedNode.animationCount <= 0) {
            Log.w("GlbPieceRoot", "У модели нет анимации атаки")
            return 0L
        }

        // В наших GLB используется один объединённый NLA-клип.
        val animationIndex = 0

        // Получаем продолжительность анимации в секундах.
        val durationSeconds =
            loadedNode.animator.getAnimationDuration(animationIndex)

        if (durationSeconds <= 0f) return 0L

        // На всякий случай останавливаем предыдущее воспроизведение.
        loadedNode.stopAnimation(animationIndex)

        // Запускаем атаку один раз, без повторения.
        loadedNode.playAnimation(
            animationIndex = animationIndex,
            loop = false
        )

        return (durationSeconds * 1000f)
            .toLong()
            .coerceAtLeast(1L)
    }

    /**
     * Рекурсивное уничтожение дерева ModelNode.
     */
    private fun destroyTree(node: Node) {
        node.childNodes.toList().forEach {
            destroyTree(it)
        }

        runCatching {
            node.destroy()
        }
    }

    override fun destroy() {
        if (disposed) return

        disposed = true

        // Отменяем незавершённую загрузку.
        loadJob?.cancel()
        loadJob = null

        // Сначала уничтожаем дочерние узлы модели.
        childNodes.toList().forEach {
            destroyTree(it)
        }

        // После уничтожения узлов освобождаем ресурсы самой GLB-модели.
        modelNode?.let { loadedModel ->
            runCatching {
                modelLoader.destroyModel(loadedModel.model)
            }
        }

        modelNode = null

        super.destroy()
    }
}

/** Строит фигуру из примитивов. Основание фигуры лежит на y = 0, «вперёд» = -Z. */
object PieceFactory {

    fun create(
        engine: Engine,
        piece: Piece,
        mats: BoardMaterials,
        modelLoader: ModelLoader,
        coroutineScope: CoroutineScope
    ): Node {

        // Выбираем папку в зависимости от цвета фигуры.
        val colorFolder = when (piece.color) {
            PlayerColor.WHITE -> "white"
            PlayerColor.BLACK -> "black"
        }

        // Название GLB-файла соответствует названию типа фигуры.
        val pieceFile = piece.type.name.lowercase() + ".glb"

        val assetPath = "models/$colorFolder/$pieceFile"

        return GlbPieceRoot(
            engine = engine,
            modelLoader = modelLoader,
            coroutineScope = coroutineScope,
            piece = piece,
            materials = mats
        ).apply {
            load(assetPath)
        }
    }
    fun create(engine: Engine, piece: Piece, mats: BoardMaterials): Node {
        val root = Node(engine)
        val m = if (piece.color == PlayerColor.WHITE) mats.whitePiece else mats.blackPiece

        // Цилиндр: радиус, высота, y нижнего края
        fun cyl(r: Float, h: Float, bottom: Float) {
            root.addChildNode(
                CylinderNode(
                    engine = engine,
                    radius = r,
                    height = h,
                    center = Position(0f, 0f, 0f),
                    materialInstance = m
                ).apply { position = Position(0f, bottom + h / 2f, 0f) }
            )
        }
        // Сфера: радиус, y центра
        fun sphere(r: Float, centerY: Float) {
            root.addChildNode(
                SphereNode(
                    engine = engine,
                    radius = r,
                    center = Position(0f, 0f, 0f),
                    materialInstance = m
                ).apply { position = Position(0f, centerY, 0f) }
            )
        }
        // Параллелепипед: размеры, позиция центра, наклон вокруг X
        fun box(w: Float, h: Float, d: Float, pos: Position, tiltX: Float = 0f) {
            root.addChildNode(
                CubeNode(
                    engine = engine,
                    size = Size(w, h, d),
                    center = Position(0f, 0f, 0f),
                    materialInstance = m
                ).apply {
                    position = pos
                    rotation = Rotation(x = tiltX)
                }
            )
        }

        // Общее основание
        cyl(0.017f, 0.005f, 0f)

        when (piece.type) {
            PieceType.PAWN -> {
                cyl(0.0095f, 0.018f, 0.005f)
                sphere(0.0105f, 0.0285f)
            }
            PieceType.ROOK -> {
                cyl(0.014f, 0.030f, 0.005f)
                cyl(0.017f, 0.008f, 0.035f)
            }
            PieceType.KNIGHT -> {
                cyl(0.013f, 0.016f, 0.005f)
                box(0.016f, 0.020f, 0.012f, Position(0f, 0.031f, 0f))
                // голова смотрит вперёд (-Z) и слегка вниз
                box(0.012f, 0.012f, 0.022f, Position(0f, 0.040f, -0.008f), tiltX = -20f)
            }
            PieceType.BISHOP -> {
                cyl(0.0115f, 0.026f, 0.005f)
                sphere(0.012f, 0.040f)
                sphere(0.004f, 0.0565f)
            }
            PieceType.QUEEN -> {
                cyl(0.0125f, 0.036f, 0.005f)
                cyl(0.016f, 0.004f, 0.041f)
                sphere(0.0125f, 0.0555f)
                sphere(0.0045f, 0.0725f)
            }
            PieceType.KING -> {
                cyl(0.0125f, 0.038f, 0.005f)
                cyl(0.016f, 0.004f, 0.043f)
                sphere(0.011f, 0.057f)
                // крест на макушке
                box(0.005f, 0.016f, 0.005f, Position(0f, 0.0775f, 0f))
                box(0.014f, 0.005f, 0.005f, Position(0f, 0.080f, 0f))
            }
        }
        return root
    }
}