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
import io.github.sceneview.node.CubeNode
import io.github.sceneview.node.CylinderNode
import io.github.sceneview.node.Node
import io.github.sceneview.node.SphereNode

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

/** Строит фигуру из примитивов. Основание фигуры лежит на y = 0, «вперёд» = -Z. */
object PieceFactory {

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