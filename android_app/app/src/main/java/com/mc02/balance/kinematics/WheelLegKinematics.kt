package com.mc02.balance.kinematics

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 2D sagittal-plane point in chassis hip-centered ROS frame (`fwdM` = +X forward, `upM` = +Z up).
 */
data class Vec2M(val fwdM: Float, val upM: Float)

/**
 * Exact closed-chain multi-bar wheel-leg pose computed directly from the team's CAD shaft geometry
 * (`34fdsf232sa/MC02-Infantry-RL` `leg_drive.py` & `leg_drive.json`).
 *
 * Points in sagittal plane (relative to coaxial hip O = (0, 0)):
 *  - [hipO]: Coaxial front/rear hip drive shaft
 *  - [frontPinA]: Front crank / two-hole coupler pin
 *  - [rockerPinC]: Two-hole coupler / three-hole rocker pin
 *  - [thighPinE]: Thigh / three-hole rocker pivot pin
 *  - [kneeBearingK]: Thigh / shin main knee bearing (`|OK| ≈ 0.215 m`)
 *  - [rockerTiePinF]: Three-hole rocker / short upper tie rod pin
 *  - [shinTiePinQ]: Short upper tie rod / shin pin
 *  - [wheelAxleW]: 6-inch wheel axle (`|KW| ≈ 0.258 m`, tire radius `0.075 m`)
 */
data class ClosedChainLegPose(
    val valid: Boolean,
    val qFrontRad: Float,
    val qRearRad: Float,
    val hipO: Vec2M,
    val frontPinA: Vec2M,
    val rockerPinC: Vec2M,
    val thighPinE: Vec2M,
    val kneeBearingK: Vec2M,
    val rockerTiePinF: Vec2M,
    val shinTiePinQ: Vec2M,
    val wheelAxleW: Vec2M,
    val virtualLengthM: Float,
    val virtualPitchRad: Float,
    val thighAngleRad: Float,
    val kneeRelAngleRad: Float,
    val couplerRelAngleRad: Float = 0f
)

object WheelLegKinematics {
    const val WHEEL_RADIUS_M = 0.075f
    const val TRACK_WIDTH_M = 0.40078f
    const val CHASSIS_LENGTH_M = 0.36f
    const val CHASSIS_WIDTH_M = 0.32f
    const val CHASSIS_HEIGHT_M = 0.11f

    // CAD shaft locations [CAD_Y (ROS +Z Up), CAD_Z (ROS +X Forward)] in meters from leg_drive.json
    private data class CadPoints(
        val o: DoubleArray,
        val a: DoubleArray,
        val c: DoubleArray,
        val e: DoubleArray,
        val k: DoubleArray,
        val f: DoubleArray,
        val q: DoubleArray,
        val w: DoubleArray
    )

    private val LEFT_CAD = CadPoints(
        o = doubleArrayOf(0.1466992241219943, -0.0027712883819660775),
        a = doubleArrayOf(0.10351062824884173, 0.08519884950476854),
        c = doubleArrayOf(0.02396228360145257, -0.0014142023131542701),
        e = doubleArrayOf(0.10157607720433416, -0.08976497547814292),
        k = doubleArrayOf(0.04770456506794399, -0.19362478573571507),
        f = doubleArrayOf(0.15648405342127306, -0.12638620088044114),
        q = doubleArrayOf(0.10261254128488079, -0.23024601144646442),
        w = doubleArrayOf(-0.1225705943669494, 0.00020599219984460422)
    )

    private val RIGHT_CAD = CadPoints(
        o = doubleArrayOf(0.14669922412198272, -0.00277128694692747),
        a = doubleArrayOf(0.10351205418732945, 0.08519955113609388),
        c = doubleArrayOf(0.02388880401150002, -0.001344645846897111),
        e = doubleArrayOf(0.10148013790089731, -0.08971514378180756),
        k = doubleArrayOf(0.047494085983886075, -0.19351546265614344),
        f = doubleArrayOf(0.15637880387528724, -0.12635032460891418),
        q = doubleArrayOf(0.10239275195827806, -0.23015064348321268),
        w = doubleArrayOf(-0.12273179958979147, 0.00035858893575462284)
    )

    fun solveLeft(qFrontRad: Float, qRearRad: Float): ClosedChainLegPose =
        solveSide(LEFT_CAD, qFrontRad, qRearRad)

    fun solveRight(qFrontRad: Float, qRearRad: Float): ClosedChainLegPose =
        solveSide(RIGHT_CAD, qFrontRad, qRearRad)

    private fun solveSide(cad: CadPoints, qFrontRad: Float, qRearRad: Float): ClosedChainLegPose {
        if (!qFrontRad.isFinite() || !qRearRad.isFinite()) {
            return fallbackNominal(cad, qFrontRad, qRearRad)
        }
        val beta = qFrontRad.toDouble()
        val h = qRearRad.toDouble()

        val pA = add(cad.o, rot(sub(cad.a, cad.o), beta))
        val pE = add(cad.o, rot(sub(cad.e, cad.o), h))
        val r1 = norm(sub(cad.c, cad.e))
        val r2 = norm(sub(cad.c, cad.a))
        val branch = if (cross(sub(cad.a, cad.e), sub(cad.c, cad.e)) >= 0.0) 1.0 else -1.0

        val pC = intersectCircles(pE, r1, pA, r2, branch)
            ?: return fallbackNominal(cad, qFrontRad, qRearRad)

        val g = angleBetween(sub(cad.c, cad.e), sub(pC, pE))
        val pK = add(cad.o, rot(sub(cad.k, cad.o), h))
        val pF = add(pE, rot(sub(cad.f, cad.e), g))
        val pQ = add(pK, rot(sub(cad.q, cad.k), g))
        val pW = add(pK, rot(sub(cad.w, cad.k), g))

        fun toSagittal(pt: DoubleArray): Vec2M = Vec2M(
            fwdM = (pt[1] - cad.o[1]).toFloat(),
            upM = (pt[0] - cad.o[0]).toFloat()
        )

        val wRel = toSagittal(pW)
        val l0 = hypot(wRel.fwdM.toDouble(), wRel.upM.toDouble()).toFloat()
        // Pitch of virtual leg from straight-down (-Z): positive when wheel swings forward (+X)
        val virtPitch = atan2(wRel.fwdM.toDouble(), (-wRel.upM).toDouble()).toFloat()
        val kneeRel = atan2(sin(g - h), cos(g - h)).toFloat()

        return ClosedChainLegPose(
            valid = true,
            qFrontRad = qFrontRad,
            qRearRad = qRearRad,
            hipO = Vec2M(0f, 0f),
            frontPinA = toSagittal(pA),
            rockerPinC = toSagittal(pC),
            thighPinE = toSagittal(pE),
            kneeBearingK = toSagittal(pK),
            rockerTiePinF = toSagittal(pF),
            shinTiePinQ = toSagittal(pQ),
            wheelAxleW = wRel,
            virtualLengthM = l0,
            virtualPitchRad = virtPitch,
            thighAngleRad = qRearRad,
            kneeRelAngleRad = kneeRel,
            couplerRelAngleRad = (angleBetween(sub(cad.c, cad.a), sub(pC, pA)) - beta).toFloat()
        )
    }

    private fun fallbackNominal(cad: CadPoints, qf: Float, qr: Float): ClosedChainLegPose =
        solveSide(cad, 0.425f, -0.225f).copy(valid = false, qFrontRad = qf, qRearRad = qr)

    private fun sub(a: DoubleArray, b: DoubleArray): DoubleArray =
        doubleArrayOf(a[0] - b[0], a[1] - b[1])

    private fun add(a: DoubleArray, b: DoubleArray): DoubleArray =
        doubleArrayOf(a[0] + b[0], a[1] + b[1])

    private fun rot(v: DoubleArray, angle: Double): DoubleArray {
        val c = cos(angle)
        val s = sin(angle)
        return doubleArrayOf(c * v[0] - s * v[1], s * v[0] + c * v[1])
    }

    private fun perp(v: DoubleArray): DoubleArray = doubleArrayOf(-v[1], v[0])

    private fun cross(u: DoubleArray, v: DoubleArray): Double = u[0] * v[1] - u[1] * v[0]

    private fun dot(u: DoubleArray, v: DoubleArray): Double = u[0] * v[0] + u[1] * v[1]

    private fun norm(v: DoubleArray): Double = hypot(v[0], v[1])

    private fun angleBetween(ref: DoubleArray, cur: DoubleArray): Double =
        atan2(cross(ref, cur), dot(ref, cur))

    private fun intersectCircles(
        p1: DoubleArray,
        r1: Double,
        p2: DoubleArray,
        r2: Double,
        branch: Double
    ): DoubleArray? {
        val d = sub(p2, p1)
        val dist = norm(d)
        if (dist < 1e-9) return null
        val dir = doubleArrayOf(d[0] / dist, d[1] / dist)
        val a = (r1 * r1 - r2 * r2 + dist * dist) / (2.0 * dist)
        val h2 = r1 * r1 - a * a
        if (h2 < -1e-7) return null
        val h = sqrt(max(h2, 0.0))
        val n = perp(dir)
        return doubleArrayOf(
            p1[0] + a * dir[0] + branch * h * n[0],
            p1[1] + a * dir[1] + branch * h * n[1]
        )
    }
}
