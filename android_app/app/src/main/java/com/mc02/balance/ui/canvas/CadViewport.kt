package com.mc02.balance.ui.canvas

import android.content.Context
import android.content.res.AssetManager
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.kinematics.WheelLegKinematics
import com.mc02.balance.protocol.TelemetryFrame
import org.json.JSONObject
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sqrt

private data class RenderFrame(
    val root: FloatArray,
    val angles: FloatArray,
    val az: Float,
    val el: Float,
    val zoom: Float,
    val chassisOnly: Boolean = false,
    val targetX: Float = 0f,
    val targetZ: Float = -0.055f,
    val baseScaleFactor: Float = 2.04f,
    val aspectScaleFactor: Float = 2.25f,
    val showGround: Boolean = false,
    val showFrontArrow: Boolean = false,
    val showPlumb: Boolean = false,
    val showTargetZone: Boolean = false,
    val daylight: Boolean = false,
    val ghostRoot: FloatArray? = null,
    val ghostAngles: FloatArray? = null,
    val liveTintMode: Int = TINT_DEFAULT,
    val withinTolerance: Boolean = false
)

private const val TINT_DEFAULT = 0
private const val TINT_LIVE_GUIDE = 1

private const val WHEEL_RADIUS_M = WheelLegKinematics.WHEEL_RADIUS_M
private const val ROLLER_RADIUS_M = 0.015f

// Belly & lower guide roller centers in base_link frame (from binding.json)
private val GUIDE_ROLLERS_Z = floatArrayOf(-0.178f, -0.178f, -0.15233f, -0.15233f)
private val GUIDE_ROLLERS_X = floatArrayOf(0.06f, -0.06f, 0.20526f, -0.20526f)

internal class CadViewport(context: Context) : GLSurfaceView(context) {
    private val scene = Scene(context.assets)
    private var previous = 0L
    private val wheel = FloatArray(2)
    private var pose = RenderFrame(
        root = FloatArray(16).also { Matrix.setIdentityM(it, 0) },
        angles = FloatArray(16),
        az = 0f,
        el = 0f,
        zoom = 1f
    )

    init {
        setEGLContextClientVersion(2)
        setRenderer(scene)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun submitPreview(row: FloatArray) {
        submitPreview(
            row = row,
            az = 90f,
            el = 8f,
            zoom = 0.96f,
            showGround = true,
            showPlumb = false,
            showTargetZone = false,
            daylight = false
        )
    }

    fun submitPreview(
        row: FloatArray,
        az: Float = 90f,
        el: Float = 8f,
        zoom: Float = 0.96f,
        showGround: Boolean = true,
        showPlumb: Boolean = false,
        showTargetZone: Boolean = false,
        daylight: Boolean = false
    ) {
        require(row.size == 26 && row.all { it.isFinite() })
        val root = quatPosToMatrix(row[4], row[5], row[6], row[7], row[1], row[2], row[3])
        val angles = FloatArray(16)
        row.copyInto(angles, 0, 8, 22)
        val camTargetZ = (row[3] * 0.52f).coerceIn(0.14f, 0.26f)
        val camTargetX = (row[1] * 0.55f).coerceIn(-0.22f, 0.22f)
        scene.frame = RenderFrame(
            root = root,
            angles = angles,
            az = az,
            el = el,
            zoom = zoom,
            chassisOnly = true,
            targetX = camTargetX,
            targetZ = camTargetZ,
            baseScaleFactor = 2.12f,
            aspectScaleFactor = 1.95f,
            showGround = showGround,
            showFrontArrow = showGround,
            showPlumb = showPlumb,
            showTargetZone = showTargetZone,
            daylight = daylight,
            ghostRoot = null,
            ghostAngles = null,
            liveTintMode = TINT_DEFAULT
        )
        requestRender()
    }

    fun submitLiveWithTarget(
        t: TelemetryFrame,
        l: ClosedChainLegPose,
        r: ClosedChainLegPose,
        targetRow: FloatArray?,
        ms: Long,
        az: Float = 90f,
        el: Float = 8f,
        zoom: Float = 0.98f,
        chassisOnly: Boolean = true,
        withinTolerance: Boolean = false,
        daylight: Boolean = false
    ) {
        val norm = sqrt(t.qw * t.qw + t.qx * t.qx + t.qy * t.qy + t.qz * t.qz)
        val ghostRoot: FloatArray?
        val ghostAngles: FloatArray?
        if (targetRow != null && targetRow.size == 26 && targetRow.all { it.isFinite() }) {
            ghostRoot = quatPosToMatrix(
                targetRow[4], targetRow[5], targetRow[6], targetRow[7],
                targetRow[1], targetRow[2], targetRow[3]
            )
            ghostAngles = FloatArray(16)
            targetRow.copyInto(ghostAngles, 0, 8, 22)
        } else {
            ghostRoot = null
            ghostAngles = null
        }

        if (l.valid && r.valid && norm.isFinite() && norm > 1e-5f) {
            updateWheelPhase(t, ms)
            val w = t.qw / norm
            val x = t.qx / norm
            val y = t.qy / norm
            val z = t.qz / norm
            val liveZ = estimateGroundContactZ(w, x, y, z, l, r)
            val root = quatPosToMatrix(w, x, y, z, 0f, 0f, liveZ)
            val angles = fillAnglesFromLegs(l, r, 0f, 0f)
            val camTargetZ = (liveZ * 0.52f).coerceIn(0.14f, 0.26f)
            pose = RenderFrame(
                root = root,
                angles = angles,
                az = az,
                el = el,
                zoom = zoom,
                chassisOnly = chassisOnly,
                targetX = 0f,
                targetZ = camTargetZ,
                baseScaleFactor = 2.12f,
                aspectScaleFactor = 1.95f,
                showGround = true,
                showFrontArrow = true,
                showPlumb = false,
                showTargetZone = true,
                daylight = daylight,
                ghostRoot = ghostRoot,
                ghostAngles = ghostAngles,
                liveTintMode = TINT_LIVE_GUIDE,
                withinTolerance = withinTolerance
            )
        } else {
            previous = 0L
            pose = pose.copy(
                az = az,
                el = el,
                zoom = zoom,
                chassisOnly = chassisOnly,
                showGround = true,
                showFrontArrow = true,
                showTargetZone = true,
                daylight = daylight,
                ghostRoot = ghostRoot,
                ghostAngles = ghostAngles,
                liveTintMode = TINT_LIVE_GUIDE,
                withinTolerance = withinTolerance
            )
        }
        scene.frame = pose
        requestRender()
    }

    fun submit(
        t: TelemetryFrame,
        l: ClosedChainLegPose,
        r: ClosedChainLegPose,
        ms: Long,
        az: Float,
        el: Float,
        zoom: Float,
        gimbalYawRad: Float = 0f,
        gimbalPitchRad: Float = 0f,
        chassisOnly: Boolean = false,
        daylight: Boolean = false
    ) {
        val norm = sqrt(t.qw * t.qw + t.qx * t.qx + t.qy * t.qy + t.qz * t.qz)
        if (l.valid && r.valid && norm.isFinite() && norm > 1e-5f) {
            updateWheelPhase(t, ms)
            val w = t.qw / norm
            val x = t.qx / norm
            val y = t.qy / norm
            val z = t.qz / norm
            val root = quatPosToMatrix(w, x, y, z, 0f, 0f, 0f)
            val angles = fillAnglesFromLegs(l, r, gimbalYawRad, gimbalPitchRad)
            pose = RenderFrame(
                root = root,
                angles = angles,
                az = az,
                el = el,
                zoom = zoom,
                chassisOnly = chassisOnly,
                targetX = 0f,
                targetZ = -0.055f,
                baseScaleFactor = 2.04f,
                aspectScaleFactor = 2.25f,
                showGround = false,
                showFrontArrow = false,
                showPlumb = false,
                showTargetZone = false,
                daylight = daylight,
                ghostRoot = null,
                ghostAngles = null,
                liveTintMode = TINT_DEFAULT
            )
        } else {
            previous = 0L
            pose = pose.copy(az = az, el = el, zoom = zoom, daylight = daylight)
        }
        scene.frame = pose
        requestRender()
    }

    private fun updateWheelPhase(t: TelemetryFrame, ms: Long) {
        val dt = ms - previous
        if (previous > 0 && dt in 1L..150L) {
            for (i in 0..1) {
                val speed = t.dqWheelRadS[i]
                if (speed.isFinite()) wheel[i] = ((wheel[i] + speed * (dt / 1000f)) % (2 * PI)).toFloat()
            }
        }
        previous = ms
    }

    private fun fillAnglesFromLegs(
        l: ClosedChainLegPose,
        r: ClosedChainLegPose,
        gimbalYawRad: Float,
        gimbalPitchRad: Float
    ): FloatArray {
        val angles = FloatArray(16)
        for (side in 0..1) {
            val leg = if (side == 0) l else r
            val i = side * 7
            angles[i] = leg.qRearRad
            angles[i + 1] = leg.kneeRelAngleRad
            angles[i + 2] = wheel[side]
            angles[i + 3] = leg.qFrontRad
            angles[i + 4] = leg.couplerRelAngleRad
            angles[i + 5] = leg.kneeRelAngleRad
            angles[i + 6] = -leg.kneeRelAngleRad
        }
        angles[14] = if (gimbalYawRad.isFinite()) gimbalYawRad else 0f
        angles[15] = if (gimbalPitchRad.isFinite()) gimbalPitchRad else 0f
        return angles
    }

    private fun estimateGroundContactZ(
        qw: Float,
        qx: Float,
        qy: Float,
        qz: Float,
        l: ClosedChainLegPose,
        r: ClosedChainLegPose
    ): Float {
        // World Z component of R * (bx, by, bz) = (2xz - 2wy)*bx + (2yz + 2wx)*by + (1 - 2x^2 - 2y^2)*bz
        val r20 = 2f * (qx * qz - qw * qy)
        val r21 = 2f * (qy * qz + qw * qx)
        val r22 = 1f - 2f * (qx * qx + qy * qy)
        var minBottom = Float.POSITIVE_INFINITY
        val halfTrack = WheelLegKinematics.TRACK_WIDTH_M * 0.5f
        for (i in GUIDE_ROLLERS_X.indices) {
            val pz = r20 * GUIDE_ROLLERS_X[i] + r22 * GUIDE_ROLLERS_Z[i]
            minBottom = min(minBottom, pz - ROLLER_RADIUS_M)
        }
        val lwz = r20 * l.wheelAxleW.fwdM + r21 * halfTrack + r22 * l.wheelAxleW.upM
        val rwz = r20 * r.wheelAxleW.fwdM - r21 * halfTrack + r22 * r.wheelAxleW.upM
        minBottom = min(minBottom, min(lwz, rwz) - WHEEL_RADIUS_M)
        return (-minBottom).coerceIn(0.14f, 0.55f)
    }

    private fun quatPosToMatrix(
        w: Float,
        x: Float,
        y: Float,
        z: Float,
        px: Float,
        py: Float,
        pz: Float
    ): FloatArray = floatArrayOf(
        1 - 2 * (y * y + z * z), 2 * (x * y + w * z), 2 * (x * z - w * y), 0f,
        2 * (x * y - w * z), 1 - 2 * (x * x + z * z), 2 * (y * z + w * x), 0f,
        2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y), 0f,
        px, py, pz, 1f
    )
}

private const val KIND_BASE = 0
private const val KIND_LEG = 1
private const val KIND_WHEEL = 2
private const val KIND_ROLLER = 3
private const val KIND_GIMBAL_YAW = 4
private const val KIND_GIMBAL_PITCH = 5
private const val KIND_MONITOR = 6

private class Scene(private val assets: AssetManager) : GLSurfaceView.Renderer {
    @Volatile var frame: RenderFrame? = null

    private lateinit var models: Array<FloatArray>
    private lateinit var ghostModels: Array<FloatArray>
    private val view = FloatArray(16)
    private val mvp = FloatArray(16)

    private lateinit var buffers: IntArray
    private lateinit var counts: IntArray
    private lateinit var parents: IntArray
    private lateinit var origins: Array<FloatArray>
    private lateinit var axes: Array<FloatArray>
    private lateinit var rpysDeg: Array<FloatArray>
    private lateinit var slots: IntArray
    private lateinit var linkKinds: IntArray

    private var leftShinIdx = -1
    private var rightShinIdx = -1
    private var leftWheelIdx = -1
    private var rightWheelIdx = -1

    // Auxiliary meter-scale VBOs (allocated once in onSurfaceCreated)
    private var gridVbo = 0
    private var gridMinorCount = 0
    private var gridMajorCount = 0
    private var frontArrowVbo = 0
    private var frontArrowCount = 0
    private var targetZoneVbo = 0
    private var targetZoneCount = 0
    private var plumbVbo = 0
    private val plumbVerts = FloatArray(MAX_PLUMB_VERTS * 3)
    private val plumbBuf: FloatBuffer = ByteBuffer
        .allocateDirect(plumbVerts.size * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()

    private var matrixUniform = 0
    private var colorUniform = 0
    private var scaleUniform = 0
    private var aspect = 1f
    private var picoVertices = 0
    private var lastDaylight: Boolean? = null

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val manifest = JSONObject(assets.open("chassis/binding.json").bufferedReader().use { it.readText() })
        val links = manifest.getJSONArray("links")
        picoVertices = manifest.optInt("picoRegionVertices", 0)
        val size = links.length()
        models = Array(size) { FloatArray(16) }
        ghostModels = Array(size) { FloatArray(16) }
        buffers = IntArray(size * 2)
        counts = IntArray(size * 2)
        parents = IntArray(size)
        origins = Array(size) { FloatArray(3) }
        axes = Array(size) { FloatArray(3) }
        rpysDeg = Array(size) { FloatArray(3) }
        slots = IntArray(size) { -1 }
        linkKinds = IntArray(size) { KIND_BASE }

        val index = (0 until links.length()).associateBy { links.getString(it) }
        leftShinIdx = index["left_shin"] ?: -1
        rightShinIdx = index["right_shin"] ?: -1
        leftWheelIdx = index["left_wheel"] ?: -1
        rightWheelIdx = index["right_wheel"] ?: -1

        val roles = listOf(
            "rear_hip", "shin_joint", "wheel", "front_hip",
            "two_hole_coupler_joint", "three_hole_rocker_joint", "upper_tie_joint"
        )
        val joints = manifest.getJSONArray("joints")
        for (i in 0 until joints.length()) {
            val row = joints.getJSONArray(i)
            val childName = row.getString(2)
            val child = index.getValue(childName)
            parents[child] = index.getValue(row.getString(1))
            val name = row.getString(0)
            require(parents[child] < child)
            for (k in 0..2) origins[child][k] = row.getJSONArray(3).getDouble(k).toFloat()
            val axisJson = row.getJSONArray(4)
            for (k in 0..2) axes[child][k] = axisJson.getDouble(k).toFloat()
            val rpyJson = row.optJSONArray(5)
            if (rpyJson != null && rpyJson.length() >= 3) {
                for (k in 0..2) rpysDeg[child][k] = rpyJson.getDouble(k).toFloat() * 57.29578f
            }
            when {
                name == "gimbal_yaw" -> {
                    slots[child] = 14
                    linkKinds[child] = KIND_GIMBAL_YAW
                }
                name == "gimbal_pitch" -> {
                    slots[child] = 15
                    linkKinds[child] = KIND_GIMBAL_PITCH
                }
                name.startsWith("gw_") -> {
                    slots[child] = -1
                    linkKinds[child] = KIND_ROLLER
                }
                axes[child][0] == 0f && axes[child][1] == 0f && axes[child][2] == 0f -> {
                    slots[child] = -1
                    linkKinds[child] = if (childName == "speed_monitor_17mm") KIND_MONITOR else KIND_LEG
                }
                else -> {
                    val role = roles.indexOf(name.substringAfter('_'))
                    require(role >= 0)
                    slots[child] = role + if (name.startsWith("right_")) 7 else 0
                    linkKinds[child] = if (role == 2) KIND_WHEEL else KIND_LEG
                }
            }
        }

        // Each link stores depth triangles followed by the original CAD feature segments.
        glGenBuffers(buffers.size, buffers, 0)
        DataInputStream(assets.open("chassis/cad.mesh").buffered()).use { input ->
            for (i in buffers.indices) {
                val bytes = ByteArray(input.readInt())
                input.readFully(bytes)
                val data = ByteBuffer.allocateDirect(bytes.size).put(bytes)
                data.rewind()
                counts[i] = bytes.size / 6
                glBindBuffer(GL_ARRAY_BUFFER, buffers[i])
                glBufferData(GL_ARRAY_BUFFER, bytes.size, data, GL_STATIC_DRAW)
            }
        }

        createAuxBuffers()

        val program = glCreateProgram()
        fun attach(type: Int, source: String) {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            glAttachShader(program, shader)
            glDeleteShader(shader)
        }
        attach(
            GL_VERTEX_SHADER,
            "attribute vec3 v;uniform mat4 m;uniform float s;void main(){gl_Position=m*vec4(v*s,1.0);}"
        )
        attach(
            GL_FRAGMENT_SHADER,
            "precision mediump float;uniform vec3 c;void main(){gl_FragColor=vec4(c,1.0);}"
        )
        glBindAttribLocation(program, 0, "v")
        glLinkProgram(program)
        glUseProgram(program)
        glEnableVertexAttribArray(0)
        matrixUniform = glGetUniformLocation(program, "m")
        colorUniform = glGetUniformLocation(program, "c")
        scaleUniform = glGetUniformLocation(program, "s")
        lastDaylight = null
        applyClearColor(false)
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LEQUAL)
        glPolygonOffset(1f, 2f)
    }

    private fun createAuxBuffers() {
        val auxIds = IntArray(4)
        glGenBuffers(4, auxIds, 0)
        gridVbo = auxIds[0]
        frontArrowVbo = auxIds[1]
        targetZoneVbo = auxIds[2]
        plumbVbo = auxIds[3]

        // 1) World Z=0 reference grid, 0.10 m step across [-0.50, +0.50] m
        val minor = ArrayList<Float>(128)
        val major = ArrayList<Float>(24)
        for (i in -5..5) {
            val c = i * 0.10f
            val target = if (i == 0) major else minor
            target.add(-0.50f); target.add(c); target.add(0f)
            target.add(+0.50f); target.add(c); target.add(0f)
            target.add(c); target.add(-0.50f); target.add(0f)
            target.add(c); target.add(+0.50f); target.add(0f)
        }
        gridMinorCount = minor.size / 3
        gridMajorCount = major.size / 3
        val gridData = FloatArray(minor.size + major.size)
        for (i in minor.indices) gridData[i] = minor[i]
        for (i in major.indices) gridData[minor.size + i] = major[i]
        uploadStaticFloats(gridVbo, gridData)

        // 2) +X FRONT arrow at Z=0.002 m
        val gz = 0.002f
        val arrow = floatArrayOf(
            // Shaft
            0.27f, 0.0f, gz, 0.49f, 0.0f, gz,
            // Arrowhead wings
            0.42f, +0.055f, gz, 0.49f, 0.0f, gz,
            0.42f, -0.055f, gz, 0.49f, 0.0f, gz,
            // Compact "X" glyph near tip
            0.52f, -0.025f, gz, 0.56f, +0.025f, gz,
            0.52f, +0.025f, gz, 0.56f, -0.025f, gz,
            // Compact "+" glyph left of X
            0.54f, +0.042f, gz, 0.54f, +0.072f, gz,
            0.525f, +0.057f, gz, 0.555f, +0.057f, gz
        )
        frontArrowCount = arrow.size / 3
        uploadStaticFloats(frontArrowVbo, arrow)

        // 3) +15 cm wheel placement target zone at Z=0.003 m around P2 wheel center (~+0.006 m)
        val tz = 0.003f
        val xMin = -0.039f
        val xMax = +0.051f
        val guideStart = -0.163f
        val guideEnd = -0.045f
        val zone = ArrayList<Float>(120)
        fun seg(x0: Float, y0: Float, x1: Float, y1: Float) {
            zone.add(x0); zone.add(y0); zone.add(tz)
            zone.add(x1); zone.add(y1); zone.add(tz)
        }
        for (sign in intArrayOf(-1, 1)) {
            val yc = sign * 0.200f
            val y0 = yc - 0.040f
            val y1 = yc + 0.040f
            // Target box
            seg(xMin, y0, xMax, y0)
            seg(xMax, y0, xMax, y1)
            seg(xMax, y1, xMin, y1)
            seg(xMin, y1, xMin, y0)
            // Center tick at x = +0.006 m
            seg(0.006f, y0 - 0.012f, 0.006f, y1 + 0.012f)
            // Push-forward guide rail from vertical calibrate wheel (-0.163 m) to target box
            seg(guideStart, yc, guideEnd, yc)
            seg(guideEnd - 0.028f, yc + 0.018f, guideEnd, yc)
            seg(guideEnd - 0.028f, yc - 0.018f, guideEnd, yc)
            // Calibration start tick
            seg(guideStart, yc - 0.022f, guideStart, yc + 0.022f)
        }
        // Subtle dashed front/back cross-lane lines connecting left/right target zones
        seg(xMin, -0.160f, xMin, +0.160f)
        seg(xMax, -0.160f, xMax, +0.160f)
        // Outer side-view vertical target brackets at wheel exterior (y = +-0.245 m) for az=90 deg clarity
        for (sign in intArrayOf(-1, 1)) {
            val yo = sign * 0.245f
            zone.add(0.006f); zone.add(yo); zone.add(0.004f)
            zone.add(0.006f); zone.add(yo); zone.add(0.045f)
            zone.add(xMin); zone.add(yo); zone.add(0.004f)
            zone.add(xMax); zone.add(yo); zone.add(0.004f)
            zone.add(xMin); zone.add(yo); zone.add(0.004f)
            zone.add(xMin); zone.add(yo); zone.add(0.022f)
            zone.add(xMax); zone.add(yo); zone.add(0.004f)
            zone.add(xMax); zone.add(yo); zone.add(0.022f)
            // +15 cm guide arrow raised slightly on exterior plane
            zone.add(guideStart); zone.add(yo); zone.add(0.014f)
            zone.add(guideEnd); zone.add(yo); zone.add(0.014f)
            zone.add(guideEnd - 0.026f); zone.add(yo); zone.add(0.028f)
            zone.add(guideEnd); zone.add(yo); zone.add(0.014f)
            zone.add(guideEnd - 0.026f); zone.add(yo); zone.add(0.004f)
            zone.add(guideEnd); zone.add(yo); zone.add(0.014f)
        }
        targetZoneCount = zone.size / 3
        uploadStaticFloats(targetZoneVbo, zone.toFloatArray())

        // 4) Dynamic plumb line VBO (updated in-place via glBufferSubData, zero alloc)
        glBindBuffer(GL_ARRAY_BUFFER, plumbVbo)
        glBufferData(GL_ARRAY_BUFFER, plumbVerts.size * 4, null, GL_DYNAMIC_DRAW)
    }

    private fun uploadStaticFloats(vbo: Int, data: FloatArray) {
        val buf = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buf.put(data).position(0)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glBufferData(GL_ARRAY_BUFFER, data.size * 4, buf, GL_STATIC_DRAW)
    }

    private fun applyClearColor(daylight: Boolean) {
        if (lastDaylight == daylight) return
        lastDaylight = daylight
        if (daylight) {
            glClearColor(0.957f, 0.965f, 0.976f, 1f) // PAPER #F4F6F9
        } else {
            glClearColor(0.039f, 0.047f, 0.063f, 1f) // VOID #0A0C10
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        glViewport(0, 0, width, height)
        aspect = width.toFloat() / height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        val f = frame
        applyClearColor(f?.daylight ?: false)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        if (f == null) return

        val scale = minOf(f.baseScaleFactor, f.aspectScaleFactor * aspect) * f.zoom
        Matrix.setIdentityM(view, 0)
        Matrix.scaleM(view, 0, scale / aspect, scale, -0.5f)
        Matrix.rotateM(view, 0, f.el - 90f, 1f, 0f, 0f)
        Matrix.rotateM(view, 0, f.az - 90f, 0f, 0f, 1f)
        Matrix.translateM(view, 0, -f.targetX, 0f, -f.targetZ)

        // Meter-scale auxiliary geometry
        glUniform1f(scaleUniform, 1.0f)
        glUniformMatrix4fv(matrixUniform, 1, false, view, 0)
        glDisable(GL_POLYGON_OFFSET_FILL)

        if (f.showGround) drawGroundGrid(f.daylight)
        if (f.showFrontArrow) drawFrontArrow(f.daylight)
        if (f.showTargetZone) drawTargetZone(f.daylight)

        // Compute kinematic tree for active robot pose
        computeTree(f.root, f.angles, models)

        // CAD int16 mesh pass
        glUniform1f(scaleUniform, 0.00001f)

        // Optional target ghost wireframe (no depth triangles so it never occludes the real robot)
        val gr = f.ghostRoot
        val ga = f.ghostAngles
        if (gr != null && ga != null) {
            computeTree(gr, ga, ghostModels)
            glDisable(GL_POLYGON_OFFSET_FILL)
            if (f.daylight) {
                glUniform3f(colorUniform, 0.608f, 0.384f, 0.0f) // #9B6200
            } else {
                glUniform3f(colorUniform, 0.898f, 0.635f, 0.220f) // #E5A238
            }
            for (i in ghostModels.indices) {
                if (f.chassisOnly && linkKinds[i] in KIND_GIMBAL_YAW..KIND_MONITOR) continue
                Matrix.multiplyMM(mvp, 0, view, 0, ghostModels[i], 0)
                glUniformMatrix4fv(matrixUniform, 1, false, mvp, 0)
                val b = i * 2 + 1
                glBindBuffer(GL_ARRAY_BUFFER, buffers[b])
                glVertexAttribPointer(0, 3, GL_SHORT, false, 0, 0)
                val highlight = if (i == 0) picoVertices else 0
                glDrawArrays(GL_LINES, 0, counts[b] - highlight)
            }
        }

        // Main robot depth fill + wireframe passes
        for (pass in 0..1) {
            if (pass == 0) glEnable(GL_POLYGON_OFFSET_FILL) else glDisable(GL_POLYGON_OFFSET_FILL)
            for (i in models.indices) {
                if (f.chassisOnly && linkKinds[i] in KIND_GIMBAL_YAW..KIND_MONITOR) continue
                Matrix.multiplyMM(mvp, 0, view, 0, models[i], 0)
                glUniformMatrix4fv(matrixUniform, 1, false, mvp, 0)
                if (pass == 0) {
                    if (f.daylight) {
                        glUniform3f(colorUniform, 0.906f, 0.925f, 0.949f)
                    } else {
                        glUniform3f(colorUniform, 0.055f, 0.067f, 0.090f)
                    }
                } else {
                    applyWireColor(linkKinds[i], f.liveTintMode, f.withinTolerance, f.daylight)
                }
                val b = i * 2 + pass
                glBindBuffer(GL_ARRAY_BUFFER, buffers[b])
                glVertexAttribPointer(0, 3, GL_SHORT, false, 0, 0)
                val highlight = if (i == 0 && pass == 1) picoVertices else 0
                glDrawArrays(if (pass == 0) GL_TRIANGLES else GL_LINES, 0, counts[b] - highlight)
                if (highlight > 0) {
                    if (f.daylight) {
                        glUniform3f(colorUniform, 0.72f, 0.14f, 0.56f)
                    } else {
                        glUniform3f(colorUniform, 1f, 0.32f, 0.85f)
                    }
                    glDrawArrays(GL_LINES, counts[b] - highlight, highlight)
                }
            }
        }

        // Render plumb guides after robot depth pass so outer wheel triangles never occlude them
        if (f.showPlumb && leftShinIdx >= 0 && rightShinIdx >= 0 && leftWheelIdx >= 0 && rightWheelIdx >= 0) {
            glUniform1f(scaleUniform, 1.0f)
            glUniformMatrix4fv(matrixUniform, 1, false, view, 0)
            glDisable(GL_POLYGON_OFFSET_FILL)
            drawPlumbGuides(f.daylight)
        }
    }

    private fun computeTree(root: FloatArray, angles: FloatArray, outModels: Array<FloatArray>) {
        root.copyInto(outModels[0])
        for (i in 1 until outModels.size) {
            val v = origins[i]
            Matrix.translateM(outModels[i], 0, outModels[parents[i]], 0, v[0], v[1], v[2])
            val rpy = rpysDeg[i]
            if (rpy[2] != 0f) Matrix.rotateM(outModels[i], 0, rpy[2], 0f, 0f, 1f)
            if (rpy[1] != 0f) Matrix.rotateM(outModels[i], 0, rpy[1], 0f, 1f, 0f)
            if (rpy[0] != 0f) Matrix.rotateM(outModels[i], 0, rpy[0], 1f, 0f, 0f)
            val slot = slots[i]
            if (slot >= 0) {
                val ax = axes[i]
                if (ax[0] != 0f || ax[1] != 0f || ax[2] != 0f) {
                    Matrix.rotateM(outModels[i], 0, angles[slot] * 57.29578f, ax[0], ax[1], ax[2])
                }
            }
        }
    }

    private fun applyWireColor(kind: Int, tintMode: Int, withinTolerance: Boolean, daylight: Boolean) {
        if (tintMode == TINT_LIVE_GUIDE) {
            when (kind) {
                KIND_BASE -> if (daylight) glUniform3f(colorUniform, 0.118f, 0.145f, 0.188f)
                             else glUniform3f(colorUniform, 0.863f, 0.894f, 0.933f) // #DCE4EE
                KIND_ROLLER -> if (daylight) glUniform3f(colorUniform, 0.608f, 0.384f, 0.0f)
                               else glUniform3f(colorUniform, 0.898f, 0.635f, 0.220f)
                else -> if (withinTolerance) {
                    if (daylight) glUniform3f(colorUniform, 0.0f, 0.494f, 0.290f) // #007E4A
                    else glUniform3f(colorUniform, 0.180f, 0.796f, 0.533f) // #2ECB88
                } else {
                    if (daylight) glUniform3f(colorUniform, 0.118f, 0.306f, 0.847f) // #1E4ED8
                    else glUniform3f(colorUniform, 0.431f, 0.584f, 1.000f) // #6E95FF
                }
            }
            return
        }

        if (daylight) {
            when (kind) {
                KIND_BASE -> glUniform3f(colorUniform, 0.16f, 0.21f, 0.28f)
                KIND_WHEEL -> glUniform3f(colorUniform, 0.08f, 0.11f, 0.16f)
                KIND_GIMBAL_YAW -> glUniform3f(colorUniform, 0.39f, 0.22f, 0.78f)
                KIND_GIMBAL_PITCH -> glUniform3f(colorUniform, 0.12f, 0.31f, 0.85f)
                KIND_MONITOR -> glUniform3f(colorUniform, 0.61f, 0.38f, 0.0f)
                KIND_ROLLER -> glUniform3f(colorUniform, 0.61f, 0.38f, 0.0f)
                else -> glUniform3f(colorUniform, 0.0f, 0.494f, 0.290f)
            }
        } else {
            when (kind) {
                KIND_BASE -> glUniform3f(colorUniform, 0.77f, 0.82f, 0.88f)
                KIND_WHEEL -> glUniform3f(colorUniform, 0.92f, 0.95f, 0.98f)
                KIND_GIMBAL_YAW -> glUniform3f(colorUniform, 0.557f, 0.357f, 0.961f)
                KIND_GIMBAL_PITCH -> glUniform3f(colorUniform, 0.431f, 0.584f, 1.000f)
                KIND_MONITOR -> glUniform3f(colorUniform, 0.898f, 0.635f, 0.220f)
                KIND_ROLLER -> glUniform3f(colorUniform, 0.898f, 0.635f, 0.220f)
                else -> glUniform3f(colorUniform, 0.180f, 0.796f, 0.533f)
            }
        }
    }

    private fun drawGroundGrid(daylight: Boolean) {
        glBindBuffer(GL_ARRAY_BUFFER, gridVbo)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        if (daylight) glUniform3f(colorUniform, 0.78f, 0.82f, 0.88f)
        else glUniform3f(colorUniform, 0.13f, 0.17f, 0.23f)
        glDrawArrays(GL_LINES, 0, gridMinorCount)

        if (daylight) glUniform3f(colorUniform, 0.54f, 0.61f, 0.71f)
        else glUniform3f(colorUniform, 0.26f, 0.33f, 0.44f)
        glDrawArrays(GL_LINES, gridMinorCount, gridMajorCount)
    }

    private fun drawFrontArrow(daylight: Boolean) {
        glBindBuffer(GL_ARRAY_BUFFER, frontArrowVbo)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        glLineWidth(2.2f)
        if (daylight) glUniform3f(colorUniform, 0.82f, 0.18f, 0.22f)
        else glUniform3f(colorUniform, 0.94f, 0.34f, 0.36f)
        glDrawArrays(GL_LINES, 0, frontArrowCount)
        glLineWidth(1.0f)
    }

    private fun drawTargetZone(daylight: Boolean) {
        glBindBuffer(GL_ARRAY_BUFFER, targetZoneVbo)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        glLineWidth(2.2f)
        if (daylight) glUniform3f(colorUniform, 0.608f, 0.384f, 0.0f) // #9B6200
        else glUniform3f(colorUniform, 0.898f, 0.635f, 0.220f) // #E5A238
        glDrawArrays(GL_LINES, 0, targetZoneCount)
        glLineWidth(1.0f)
    }

    private fun drawPlumbGuides(daylight: Boolean) {
        // Build vertical plumb line from knee K to ground Z=0 + right-angle square marker
        var o = 0
        fun put(x: Float, y: Float, z: Float) {
            plumbVerts[o++] = x
            plumbVerts[o++] = y
            plumbVerts[o++] = z
        }
        val sq = 0.036f
        for (side in 0..1) {
            val kMat = if (side == 0) models[leftShinIdx] else models[rightShinIdx]
            val wMat = if (side == 0) models[leftWheelIdx] else models[rightWheelIdx]
            val kx = kMat[12]; val kz = kMat[14]
            val wx = wMat[12]; val wy = wMat[13] + (if (side == 0) +0.032f else -0.032f); val wz = wMat[14]
            val groundZ = 0.004f
            // Dashed vertical plumb line from K down to floor Z=0.004
            val segs = 6
            for (s in 0 until segs) {
                val t0 = s.toFloat() / segs
                val t1 = (s + 0.6f) / segs
                put(kx, wy, kz + (groundZ - kz) * t0)
                put(kx, wy, kz + (groundZ - kz) * t1)
            }
            // Right-angle square marker at plumb foot (pointing forward +X)
            put(kx, wy, groundZ)
            put(kx + sq, wy, groundZ)
            put(kx + sq, wy, groundZ)
            put(kx + sq, wy, groundZ + sq)
            put(kx + sq, wy, groundZ + sq)
            put(kx, wy, groundZ + sq)
            // Horizontal shin alignment residual line from plumb foot to wheel ground projection
            put(kx, wy, groundZ)
            put(wx, wy, groundZ)
            // Short tick at actual wheel axle down to ground
            put(wx, wy, wz)
            put(wx, wy, groundZ)
        }
        val vertCount = o / 3
        plumbBuf.position(0)
        plumbBuf.put(plumbVerts, 0, o)
        plumbBuf.position(0)

        glBindBuffer(GL_ARRAY_BUFFER, plumbVbo)
        glBufferSubData(GL_ARRAY_BUFFER, 0, o * 4, plumbBuf)
        glVertexAttribPointer(0, 3, GL_FLOAT, false, 0, 0)
        // Highlight plumb mint when both shins are within ~0.015 rad (~4 mm) of vertical, else amber
        val lxErr = kotlin.math.abs(models[leftShinIdx][12] - models[leftWheelIdx][12])
        val rxErr = kotlin.math.abs(models[rightShinIdx][12] - models[rightWheelIdx][12])
        val aligned = lxErr < 0.006f && rxErr < 0.006f
        if (aligned) {
            if (daylight) glUniform3f(colorUniform, 0.0f, 0.494f, 0.290f)
            else glUniform3f(colorUniform, 0.180f, 0.796f, 0.533f)
        } else {
            if (daylight) glUniform3f(colorUniform, 0.608f, 0.384f, 0.0f)
            else glUniform3f(colorUniform, 0.898f, 0.635f, 0.220f)
        }
        glLineWidth(2.5f)
        glDrawArrays(GL_LINES, 0, vertCount)
        glLineWidth(1.0f)
    }

    companion object {
        private const val MAX_PLUMB_VERTS = 64
    }
}
