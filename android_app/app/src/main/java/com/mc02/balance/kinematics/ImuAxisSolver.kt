package com.mc02.balance.kinematics

import kotlin.math.abs
import kotlin.math.sqrt

data class ImuAxisConfig(
    val code: Int,
    val axis: IntArray, // permutation of {0, 1, 2}
    val sign: IntArray  // each +1 or -1
) {
    fun determinant(): Int {
        // Permutation parity * product of signs
        var inversions = 0
        if (axis[0] > axis[1]) inversions++
        if (axis[0] > axis[2]) inversions++
        if (axis[1] > axis[2]) inversions++
        val permSign = if (inversions % 2 == 0) 1 else -1
        return permSign * sign[0] * sign[1] * sign[2]
    }

    fun mapSensorToBody(sensor: FloatArray): FloatArray = floatArrayOf(
        sign[0] * sensor[axis[0]],
        sign[1] * sensor[axis[1]],
        sign[2] * sensor[axis[2]]
    )

    fun unmapBodyToSensor(body: FloatArray): FloatArray {
        val sensor = FloatArray(3)
        for (i in 0..2) {
            sensor[axis[i]] = sign[i] * body[i]
        }
        return sensor
    }

    fun formatLabel(): String {
        val names = arrayOf("X", "Y", "Z")
        val parts = (0..2).map { i ->
            val s = if (sign[i] >= 0) "+" else "-"
            "$s${names[axis[i]]}"
        }
        val rh = if (determinant() > 0) "右手系" else "镜像系"
        return "#%02d [%s, %s, %s] (%s)".format(code, parts[0], parts[1], parts[2], rh)
    }
}

data class TwoPoseSolveResult(
    val ok: Boolean,
    val message: String,
    val config: ImuAxisConfig? = null,
    val confidence: Float = 0f
)

/**
 * Packs/unpacks 48 orthogonal IMU axis mappings (`ds5_pack_imu_axis_code`) and automatically solves
 * the 3D PCB mounting rotation from two static accelerometer poses:
 *  - Pose 1: Chassis standing level upright -> proper reaction force aligns with `+Z_body`.
 *  - Pose 2: Chassis nose pitched down ~25°..55° -> proper reaction force shifts toward `-X_body`
 *            (`UpInBody().x = -sin(pitch) < 0`, matching `control::MahonyAhrs`).
 */
object ImuAxisSolver {
    private val PERMS = arrayOf(
        intArrayOf(0, 1, 2),
        intArrayOf(0, 2, 1),
        intArrayOf(1, 0, 2),
        intArrayOf(1, 2, 0),
        intArrayOf(2, 0, 1),
        intArrayOf(2, 1, 0)
    )

    fun unpack(code: Int): ImuAxisConfig? {
        if (code !in 0..47) return null
        val permIdx = code shr 3
        val axis = PERMS[permIdx].copyOf()
        val sign = IntArray(3) { i -> if ((code and (1 shl i)) != 0) -1 else 1 }
        return ImuAxisConfig(code = code, axis = axis, sign = sign)
    }

    fun pack(axis: IntArray, sign: IntArray): Int? {
        if (axis.size != 3 || sign.size != 3) return null
        val permIdx = PERMS.indexOfFirst { p ->
            p[0] == axis[0] && p[1] == axis[1] && p[2] == axis[2]
        }
        if (permIdx < 0) return null
        var smask = 0
        for (i in 0..2) {
            if (sign[i] != 1 && sign[i] != -1) return null
            if (sign[i] < 0) smask = smask or (1 shl i)
        }
        return (permIdx shl 3) or smask
    }

    fun allProperRightHandedConfigs(): List<ImuAxisConfig> =
        (0..47).mapNotNull { unpack(it) }.filter { it.determinant() == 1 }

    fun all48Configs(): List<ImuAxisConfig> =
        (0..47).mapNotNull { unpack(it) }

    fun unmapBodyAccToSensor(accBody: FloatArray, currentCode: Int): FloatArray {
        val cfg = unpack(currentCode) ?: return accBody.copyOf()
        return cfg.unmapBodyToSensor(accBody)
    }

    fun solveFromTwoPoses(
        levelSensorAcc: FloatArray,
        noseDownSensorAcc: FloatArray
    ): TwoPoseSolveResult {
        if (levelSensorAcc.size < 3 || noseDownSensorAcc.size < 3) {
            return TwoPoseSolveResult(false, "加速度采样维度不足")
        }
        val n1 = norm3(levelSensorAcc)
        val n2 = norm3(noseDownSensorAcc)
        if (n1 !in 6.5f..13.5f || n2 !in 6.5f..13.5f) {
            return TwoPoseSolveResult(
                false,
                "重力模长异常 (|a1|=%.2f, |a2|=%.2f m/s²)，请在静止状态下采样".format(n1, n2)
            )
        }

        val u1 = FloatArray(3) { levelSensorAcc[it] / n1 }
        val u2 = FloatArray(3) { noseDownSensorAcc[it] / n2 }

        // 1) Identify body +Z from level pose (dominant sensor axis)
        val zIdx = (0..2).maxByOrNull { abs(u1[it]) } ?: 2
        val zDominance = abs(u1[zIdx])
        if (zDominance < 0.80f) {
            return TwoPoseSolveResult(
                false,
                "姿态 1 未处于近似水平正交安装面 (主轴占比 %.0f%% < 80%%)".format(zDominance * 100f)
            )
        }
        val zSign = if (u1[zIdx] >= 0f) 1 else -1

        // 2) Nose pitched down -> body +X points toward ground, so proper acceleration delta (u2 - u1)
        //    points along -X_body; therefore -delta points along +X_body on the remaining two axes.
        val negDelta = FloatArray(3) { -(u2[it] - u1[it]) }
        negDelta[zIdx] = 0f
        val horizShift = norm3(negDelta)
        if (horizShift < 0.22f) {
            return TwoPoseSolveResult(
                false,
                "姿态 2 低头幅度过小 (变化量 %.2fg < 0.22g)，请将车头向下倾斜约 25°~45°".format(horizShift)
            )
        }

        val remAxes = (0..2).filter { it != zIdx }
        val xIdx = remAxes.maxByOrNull { abs(negDelta[it]) } ?: remAxes[0]
        val otherIdx = remAxes.first { it != xIdx }
        if (abs(negDelta[xIdx]) < 1.6f * abs(negDelta[otherIdx])) {
            return TwoPoseSolveResult(
                false,
                "低头时检测到明显侧倾混合，请尽量沿纯车头正前方低头重试"
            )
        }
        val xSign = if (negDelta[xIdx] >= 0f) 1 else -1

        // 3) BMI088 is a right-handed 3-axis chip; rigid mounting rotation satisfies det(M) = +1.
        val yIdx = otherIdx
        val candidatePos = ImuAxisConfig(
            code = pack(intArrayOf(xIdx, yIdx, zIdx), intArrayOf(xSign, 1, zSign)) ?: 0,
            axis = intArrayOf(xIdx, yIdx, zIdx),
            sign = intArrayOf(xSign, 1, zSign)
        )
        val ySign = if (candidatePos.determinant() == 1) 1 else -1
        val finalCode = pack(intArrayOf(xIdx, yIdx, zIdx), intArrayOf(xSign, ySign, zSign))
            ?: return TwoPoseSolveResult(false, "正交轴向打包失败")
        val solved = unpack(finalCode)!!
        val conf = (zDominance * (abs(negDelta[xIdx]) / horizShift)).coerceIn(0f, 1f)

        return TwoPoseSolveResult(
            ok = true,
            message = "自动识别成功：${solved.formatLabel()}",
            config = solved,
            confidence = conf
        )
    }

    private fun norm3(v: FloatArray): Float =
        sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
}
