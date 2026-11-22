package com.example.argames.ar

import androidx.compose.ui.graphics.Color
import com.google.android.filament.Engine
import io.github.sceneview.loaders.MaterialLoader
import io.github.sceneview.math.Position
import io.github.sceneview.math.Rotation
import io.github.sceneview.math.Size
import io.github.sceneview.node.CubeNode
import io.github.sceneview.node.Node

/** Разлинованный прямоугольник размером с доску. Синий = можно, красный = нельзя. */
class PlacementIndicator(engine: Engine, materialLoader: MaterialLoader) {

    val rootNode = Node(engine)
    private val blueGrid: Node
    private val redGrid: Node

    init {
        blueGrid = buildGrid(engine, materialLoader, Color(0xFF2196F3))
        redGrid = buildGrid(engine, materialLoader, Color(0xFFF44336))
        rootNode.addChildNode(blueGrid)
        rootNode.addChildNode(redGrid)
        hide()
    }

    private fun buildGrid(engine: Engine, materialLoader: MaterialLoader, color: Color): Node {
        val grid = Node(engine)
        val material = materialLoader.createColorInstance(color)

        val size = BoardDimensions.BOARD_SIZE
        val cell = BoardDimensions.CELL
        val half = size / 2f
        val height = 0.003f // толщина линий, 3 мм

        for (i in 0..8) {
            val offset = -half + i * cell
            val thickness = if (i == 0 || i == 8) 0.008f else 0.003f // рамка толще

            // линия вдоль X
            grid.addChildNode(
                CubeNode(
                    engine = engine,
                    size = Size(size + thickness, height, thickness),
                    center = Position(0f, 0f, 0f),
                    materialInstance = material
                ).apply { position = Position(0f, height / 2f + 0.001f, offset) }
            )
            // линия вдоль Z
            grid.addChildNode(
                CubeNode(
                    engine = engine,
                    size = Size(thickness, height, size + thickness),
                    center = Position(0f, 0f, 0f),
                    materialInstance = material
                ).apply { position = Position(offset, height / 2f + 0.001f, 0f) }
            )
        }
        return grid
    }

    fun update(result: PlacementResult) {
        val pose = result.pose
        if (pose == null) {
            hide()
            return
        }
        rootNode.isVisible = true
        rootNode.position = Position(pose.tx(), pose.ty(), pose.tz())
        rootNode.rotation = Rotation(y = result.yawDeg)
        blueGrid.isVisible = result.status.valid
        redGrid.isVisible = !result.status.valid
    }

    private fun hide() {
        rootNode.isVisible = false
        blueGrid.isVisible = false
        redGrid.isVisible = false
    }
}