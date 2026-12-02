
package com.example.argames.ar

import android.util.Log
import com.google.android.filament.Engine
import io.github.sceneview.loaders.ModelLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Scale
import io.github.sceneview.node.ModelNode
import io.github.sceneview.node.Node
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import io.github.sceneview.math.Rotation

enum class GameOverUiResult {
    VICTORY,
    DEFEAT,
    DRAW
}

enum class GameOverUiAction {
    REPLAY,
    MENU
}

class GameOverUiController(
    private val engine: Engine,
    private val modelLoader: ModelLoader,
    private val coroutineScope: CoroutineScope,
    private val parentNode: Node,
    private val flipForBlack: Boolean = false
) {

    private data class UiPart(
        val node: ModelNode,
        val centerOffset: Position,
        val width: Float,
        val height: Float
    )

    private var loadingJob: Job? = null
    private var uiRoot: Node? = null
    private var generation = 0

    private val ownedModels = mutableListOf<ModelNode>()

    /**
     * Показывает плашку победы или поражения
     * вместе с двумя кнопками.
     */
    fun show(result: GameOverUiResult) {

        clear()

        val currentGeneration = generation

        val panelPath = when (result) {

            GameOverUiResult.VICTORY ->
                "models/ui/victory_panel.glb"

            GameOverUiResult.DEFEAT ->
                "models/ui/defeat_panel.glb"

            GameOverUiResult.DRAW ->
                "models/ui/draw_panel.glb"
        }

        loadingJob = coroutineScope.launch {

            val pendingModels = mutableListOf<ModelNode>()
            var pendingRoot: Node? = null

            try {

                // Загружаем нужную плашку.
                val panel = loadPart(
                    path = panelPath,
                    nodeName = "game_over_panel",
                    touchable = false,
                    pendingModels = pendingModels
                )

                // Загружаем кнопку переигрывания.
                val replay = loadPart(
                    path = "models/ui/replay_button.glb",
                    nodeName = "game_over_replay",
                    touchable = true,
                    pendingModels = pendingModels
                )

                // Загружаем кнопку меню.
                val menu = loadPart(
                    path = "models/ui/menu_button.glb",
                    nodeName = "game_over_menu",
                    touchable = true,
                    pendingModels = pendingModels
                )

                currentCoroutineContext().ensureActive()

                if (currentGeneration != generation) {
                    return@launch
                }

                // Создаём общий корень 3D-интерфейса.
                val root = Node(engine).apply {
                    name = "game_over_ui_root"
                    isTouchable = false

                    // Сохраняем высоту над доской.
                    position = Position(0f, 0.5f, 0f)

                    // Компенсируем поворот доски на 180°,
                    // чтобы лицевая сторона интерфейса смотрела на игрока.
                    rotation = Rotation(
                        y = if (flipForBlack) 180f else 0f
                    )
                }

                pendingRoot = root

                root.addChildNode(panel.node)
                root.addChildNode(replay.node)
                root.addChildNode(menu.node)

                // Расстояние между кнопками.
                val horizontalGap = 0.025f

                // Расстояние между плашкой и рядом кнопок.
                val verticalGap = 0.025f

                // Плашка располагается по центру.
                placePart(panel, 0f, 0f, 0f)

                // Рассчитываем общую ширину двух кнопок.
                val buttonsTotalWidth =
                    replay.width + menu.width + horizontalGap

                // Располагаем ряд кнопок симметрично относительно центра.
                val replayX = -buttonsTotalWidth / 2f + replay.width / 2f
                val menuX = buttonsTotalWidth / 2f - menu.width / 2f

                // Обе кнопки находятся на одной высоте,
                // непосредственно под плашкой.
                val buttonsY = -(
                        panel.height / 2f +
                                verticalGap +
                                maxOf(replay.height, menu.height) / 2f
                        )

                // Устанавливаем положение моделей.
                placePart(replay, replayX, buttonsY, 0f)
                placePart(menu, menuX, buttonsY, 0f)

                currentCoroutineContext().ensureActive()

                if (currentGeneration != generation) {
                    return@launch
                }

                // Подключаем весь интерфейс к шахматной доске.
                parentNode.addChildNode(root)

                uiRoot = root
                ownedModels.addAll(pendingModels)

                pendingModels.clear()
                pendingRoot = null

                Log.i(
                    "GameOverUI",
                    "3D-интерфейс успешно загружен. Результат: $result"
                )

            } catch (error: CancellationException) {

                disposePending(pendingRoot, pendingModels)
                throw error

            } catch (error: Exception) {

                disposePending(pendingRoot, pendingModels)

                Log.e(
                    "GameOverUI",
                    "Не удалось загрузить 3D-интерфейс",
                    error
                )
            }
        }
    }

    /**
     * Загружает отдельную GLB-модель.
     */
    private suspend fun loadPart(
        path: String,
        nodeName: String,
        touchable: Boolean,
        pendingModels: MutableList<ModelNode>
    ): UiPart {

        val instance = modelLoader.loadModelInstance(path)
            ?: throw IllegalStateException(
                "Не удалось загрузить модель: $path"
            )

        val node = ModelNode(
            modelInstance = instance,
            autoAnimate = false
        )

        pendingModels.add(node)

        currentCoroutineContext().ensureActive()

        val center = node.center
        val extents = node.extents

        // Модели созданы в Blender в сантиметровом масштабе.
        node.scale = Scale(0.07f)

        // Компенсируем центр геометрии после масштабирования.
        val centerOffset = Position(
            -center.x * 0.07f,
            -center.y * 0.07f,
            -center.z * 0.07f
        )

        node.position = centerOffset

        node.name = nodeName
        node.isTouchable = touchable

        // Нажатие должно определяться по корню ModelNode,
        // а не по отдельным деталям модели.
        node.nodes.forEach {
            it.isTouchable = false
        }

        Log.i(
            "GameOverUI",
            """
            Модель: $path
            Extents: $extents
            Center: $center
            Width: ${extents.x * 0.07f} м
            Height: ${extents.y * 0.07f} м
            """.trimIndent()
        )

        return UiPart(
            node = node,
            centerOffset = centerOffset,
            width = extents.x * 0.07f,
            height = extents.y * 0.07f
        )
    }

    /**
     * Задаёт положение модели с учётом центрирования.
     */
    private fun placePart(
        part: UiPart,
        x: Float,
        y: Float,
        z: Float
    ) {

        part.node.position = Position(
            part.centerOffset.x + x,
            part.centerOffset.y + y,
            part.centerOffset.z + z
        )
    }

    /**
     * Определяет, какую 3D-кнопку нажал пользователь.
     */
    fun actionFor(node: Node?): GameOverUiAction? {

        var current = node

        while (current != null) {

            when (current.name) {
                "game_over_replay" -> {
                    return GameOverUiAction.REPLAY
                }

                "game_over_menu" -> {
                    return GameOverUiAction.MENU
                }
            }

            current = current.parent
        }

        return null
    }

    /**
     * Удаляет интерфейс и освобождает ресурсы.
     */
    fun clear() {

        generation++

        loadingJob?.cancel()
        loadingJob = null

        val root = uiRoot
        uiRoot = null

        if (root != null) {
            parentNode.removeChildNode(root)
            destroyNodeTree(root)
        }

        ownedModels.forEach { model ->
            runCatching {
                modelLoader.destroyModel(model.model)
            }
        }

        ownedModels.clear()
    }

    /**
     * Освобождает модели, которые ещё не были подключены к сцене.
     */
    private fun disposePending(
        root: Node?,
        models: List<ModelNode>
    ) {

        if (root != null) {
            if (root.parent === parentNode) {
                parentNode.removeChildNode(root)
            }

            destroyNodeTree(root)
        } else {
            models.forEach {
                destroyNodeTree(it)
            }
        }

        models.forEach { model ->
            runCatching {
                modelLoader.destroyModel(model.model)
            }
        }
    }

    /**
     * Рекурсивное уничтожение дерева узлов.
     */
    private fun destroyNodeTree(node: Node) {

        node.childNodes.toList().forEach { child ->

            node.removeChildNode(child)

            destroyNodeTree(child)
        }

        runCatching {
            node.destroy()
        }
    }
}
