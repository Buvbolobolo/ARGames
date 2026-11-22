package com.example.argames.ar

import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.TrackingState
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Реальные размеры доски в метрах. */
object BoardDimensions {
    const val CELL = 0.05f          // клетка 5 см
    const val BOARD_SIZE = CELL * 8 // доска 40 см
}

/** Результат проверки места: можно ли ставить и почему нет. */
enum class PlacementStatus(val message: String, val valid: Boolean) {
    TRACKING_LOST("Трекинг потерян, медленно двигайте телефон", false),
    NO_SURFACE("Наведите центр экрана на стол или пол", false),
    NOT_HORIZONTAL("Нужна горизонтальная поверхность (стол, пол)", false),
    TOO_CLOSE("Слишком близко, отодвиньте телефон", false),
    TOO_FAR("Слишком далеко, подойдите ближе", false),
    NOT_ENOUGH_SPACE("Мало места: доска не помещается на поверхности", false),
    HOLD_STEADY("Держите телефон ровно...", false),
    OK("Можно размещать доску", true)
}

class PlacementResult(
    val status: PlacementStatus,
    val pose: Pose? = null,   // точка на поверхности, куда попал луч
    val yawDeg: Float = 0f,   // поворот доски вокруг вертикали (лицом к игроку)
    val plane: Plane? = null  // плоскость, на которую попал луч
)

class PlacementController(
    private val boardSize: Float = BoardDimensions.BOARD_SIZE,
    private val minDistance: Float = 0.4f,          // м, ближе нельзя
    private val maxDistance: Float = 2.5f,          // м, дальше нельзя
    private val stableTimeNs: Long = 300_000_000L   // 0.3 со стабильности
) {
    private var validSinceNs = -1L
    private var lastYaw = 0f

    fun update(frame: Frame, viewWidth: Int, viewHeight: Int): PlacementResult {
        val camera = frame.camera

        // 1. Трекинг должен работать
        if (camera.trackingState != TrackingState.TRACKING) {
            validSinceNs = -1L
            return PlacementResult(PlacementStatus.TRACKING_LOST)
        }
        if (viewWidth == 0 || viewHeight == 0) {
            return PlacementResult(PlacementStatus.NO_SURFACE)
        }

        // 2. Луч из центра экрана: берём первое попадание в плоскость
        val hit = frame.hitTest(viewWidth / 2f, viewHeight / 2f).firstOrNull { h ->
            val t = h.trackable
            t is Plane &&
                    t.trackingState == TrackingState.TRACKING &&
                    t.isPoseInPolygon(h.hitPose)
        }
        if (hit == null) {
            validSinceNs = -1L
            return PlacementResult(PlacementStatus.NO_SURFACE)
        }

        val plane = hit.trackable as Plane
        val pose = hit.hitPose

        // Куда «смотрит» доска: её дальний край направлен туда же, куда смотрит камера
        val camZ = camera.pose.zAxis
        if (camZ[0] * camZ[0] + camZ[2] * camZ[2] > 1e-4f) {
            lastYaw = atan2(camZ[0], camZ[2])
        }
        val yaw = lastYaw
        val yawDeg = Math.toDegrees(yaw.toDouble()).toFloat()

        fun fail(status: PlacementStatus): PlacementResult {
            validSinceNs = -1L
            return PlacementResult(status, pose, yawDeg, plane)
        }

        // 3. Только горизонтальная плоскость, смотрящая вверх
        if (plane.type != Plane.Type.HORIZONTAL_UPWARD_FACING) {
            return fail(PlacementStatus.NOT_HORIZONTAL)
        }

        // 4. Расстояние от камеры
        val dx = camera.pose.tx() - pose.tx()
        val dy = camera.pose.ty() - pose.ty()
        val dz = camera.pose.tz() - pose.tz()
        val distance = sqrt(dx * dx + dy * dy + dz * dz)
        if (distance < minDistance) return fail(PlacementStatus.TOO_CLOSE)
        if (distance > maxDistance) return fail(PlacementStatus.TOO_FAR)

        // 5. Все 4 угла доски должны лежать внутри многоугольника плоскости
        val half = boardSize / 2f
        val c = cos(yaw)
        val s = sin(yaw)
        val corners = listOf(-half to -half, half to -half, half to half, -half to half)
        val fits = corners.all { (lx, lz) ->
            val wx = pose.tx() + lx * c + lz * s
            val wz = pose.tz() - lx * s + lz * c
            plane.isPoseInPolygon(Pose.makeTranslation(wx, pose.ty(), wz))
        }
        if (!fits) return fail(PlacementStatus.NOT_ENOUGH_SPACE)

        // 6. Всё хорошо, но ждём 0.3 с подряд, чтобы цвет не мигал
        val now = frame.timestamp
        if (validSinceNs < 0) validSinceNs = now
        return if (now - validSinceNs < stableTimeNs) {
            PlacementResult(PlacementStatus.HOLD_STEADY, pose, yawDeg, plane)
        } else {
            PlacementResult(PlacementStatus.OK, pose, yawDeg, plane)
        }
    }
}