package com.mc02.balance.ui.canvas

import android.content.Context
import android.content.res.AssetManager
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.mc02.balance.kinematics.ClosedChainLegPose
import com.mc02.balance.protocol.TelemetryFrame
import org.json.JSONObject
import java.io.DataInputStream
import java.nio.ByteBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.sqrt

private data class Frame(val root: FloatArray, val angles: FloatArray, val az: Float, val el: Float, val zoom: Float, val chassisOnly: Boolean = false)

internal class CadViewport(context: Context) : GLSurfaceView(context) {
    private val scene = Scene(context.assets)
    private var previous = 0L
    private val wheel = FloatArray(2)
    private var pose = Frame(FloatArray(16).also { Matrix.setIdentityM(it, 0) }, FloatArray(16), 0f, 0f, 1f)

    init {
        setEGLContextClientVersion(2)
        setRenderer(scene)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    fun submitPreview(row: FloatArray) {
        require(row.size == 26 && row.all { it.isFinite() })
        val w = row[4]; val x = row[5]; val y = row[6]; val z = row[7]
        val root = floatArrayOf(
            1-2*(y*y+z*z), 2*(x*y+w*z), 2*(x*z-w*y), 0f,
            2*(x*y-w*z), 1-2*(x*x+z*z), 2*(y*z+w*x), 0f,
            2*(x*z+w*y), 2*(y*z-w*x), 1-2*(x*x+y*y), 0f,
            row[1], row[2], row[3]-.16f, 1f
        )
        val angles = FloatArray(16)
        row.copyInto(angles, 0, 8, 22)
        scene.frame = Frame(root, angles, 90f, 0f, 1.25f, chassisOnly = true)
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
        chassisOnly: Boolean = false
    ) {
        val norm = sqrt(t.qw*t.qw + t.qx*t.qx + t.qy*t.qy + t.qz*t.qz)
        if (l.valid && r.valid && norm.isFinite() && norm > 1e-5f) {
            val dt = ms - previous
            if (previous > 0 && dt in 1L..150L) {
                for (i in 0..1) {
                    val speed = t.dqWheelRadS[i]
                    if (speed.isFinite()) wheel[i] = ((wheel[i] + speed * (dt / 1000f)) % (2*PI)).toFloat()
                }
            }
            previous = ms
            val w = t.qw/norm; val x = t.qx/norm; val y = t.qy/norm; val z = t.qz/norm
            val root = floatArrayOf(
                1-2*(y*y+z*z), 2*(x*y+w*z), 2*(x*z-w*y), 0f,
                2*(x*y-w*z), 1-2*(x*x+z*z), 2*(y*z+w*x), 0f,
                2*(x*z+w*y), 2*(y*z-w*x), 1-2*(x*x+y*y), 0f,
                0f, 0f, 0f, 1f
            )
            val angles = FloatArray(16)
            for (side in 0..1) {
                val leg = if (side == 0) l else r
                val i = side * 7
                angles[i] = leg.qRearRad
                angles[i+1] = leg.kneeRelAngleRad
                angles[i+2] = wheel[side]
                angles[i+3] = leg.qFrontRad
                angles[i+4] = leg.couplerRelAngleRad
                angles[i+5] = leg.kneeRelAngleRad
                angles[i+6] = -leg.kneeRelAngleRad
            }
            angles[14] = if (gimbalYawRad.isFinite()) gimbalYawRad else 0f
            angles[15] = if (gimbalPitchRad.isFinite()) gimbalPitchRad else 0f
            pose = Frame(root, angles, az, el, zoom, chassisOnly)
        } else {
            previous = 0L
            pose = pose.copy(az = az, el = el, zoom = zoom)
        }
        scene.frame = pose
        requestRender()
    }
}

private const val KIND_BASE = 0
private const val KIND_LEG = 1
private const val KIND_WHEEL = 2
private const val KIND_ROLLER = 3
private const val KIND_GIMBAL_YAW = 4
private const val KIND_GIMBAL_PITCH = 5
private const val KIND_MONITOR = 6

private class Scene(private val assets: AssetManager) : GLSurfaceView.Renderer {
    @Volatile var frame: Frame? = null
    private lateinit var models: Array<FloatArray>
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
    private var matrix = 0
    private var color = 0
    private var aspect = 1f
    private var picoVertices = 0

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        val manifest = JSONObject(assets.open("chassis/binding.json").bufferedReader().use { it.readText() })
        val links = manifest.getJSONArray("links")
        picoVertices = manifest.optInt("picoRegionVertices", 0)
        val size = links.length()
        models = Array(size) { FloatArray(16) }
        buffers = IntArray(size * 2)
        counts = IntArray(size * 2)
        parents = IntArray(size)
        origins = Array(size) { FloatArray(3) }
        axes = Array(size) { FloatArray(3) }
        rpysDeg = Array(size) { FloatArray(3) }
        slots = IntArray(size) { -1 }
        linkKinds = IntArray(size) { KIND_BASE }
        val index = (0 until links.length()).associateBy { links.getString(it) }
        val roles = listOf("rear_hip", "shin_joint", "wheel", "front_hip", "two_hole_coupler_joint",
            "three_hole_rocker_joint", "upper_tie_joint")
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
        val program = glCreateProgram()
        fun attach(type: Int, source: String) {
            val shader = glCreateShader(type)
            glShaderSource(shader, source)
            glCompileShader(shader)
            glAttachShader(program, shader)
            glDeleteShader(shader)
        }
        attach(GL_VERTEX_SHADER, "attribute vec3 v;uniform mat4 m;void main(){gl_Position=m*vec4(v*0.00001,1.0);}")
        attach(GL_FRAGMENT_SHADER, "precision mediump float;uniform vec3 c;void main(){gl_FragColor=vec4(c,1.0);}")
        glBindAttribLocation(program, 0, "v")
        glLinkProgram(program)
        glUseProgram(program)
        glEnableVertexAttribArray(0)
        matrix = glGetUniformLocation(program, "m")
        color = glGetUniformLocation(program, "c")
        glClearColor(0.039f, 0.047f, 0.063f, 1f)
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LEQUAL)
        glPolygonOffset(1f, 2f)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        glViewport(0,0,width,height)
        aspect = width.toFloat()/height.coerceAtLeast(1)
    }

    override fun onDrawFrame(gl: GL10?) {
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val f = frame ?: return
        val scale = minOf(2.04f, 2.25f*aspect)*f.zoom
        Matrix.setIdentityM(view,0)
        Matrix.scaleM(view,0,scale/aspect,scale,-1f)
        Matrix.rotateM(view,0,f.el-90f,1f,0f,0f)
        Matrix.rotateM(view,0,f.az-90f,0f,0f,1f)
        Matrix.translateM(view,0,0f,0f,.055f)
        f.root.copyInto(models[0])
        for (i in 1 until models.size) {
            val v = origins[i]
            Matrix.translateM(models[i],0,models[parents[i]],0,v[0],v[1],v[2])
            val rpy = rpysDeg[i]
            if (rpy[2] != 0f) Matrix.rotateM(models[i], 0, rpy[2], 0f, 0f, 1f)
            if (rpy[1] != 0f) Matrix.rotateM(models[i], 0, rpy[1], 0f, 1f, 0f)
            if (rpy[0] != 0f) Matrix.rotateM(models[i], 0, rpy[0], 1f, 0f, 0f)
            val slot = slots[i]
            if (slot >= 0) {
                val ax = axes[i]
                if (ax[0] != 0f || ax[1] != 0f || ax[2] != 0f) {
                    Matrix.rotateM(models[i], 0, f.angles[slot] * 57.29578f, ax[0], ax[1], ax[2])
                }
            }
        }
        for (pass in 0..1) {
            if (pass == 0) glEnable(GL_POLYGON_OFFSET_FILL) else glDisable(GL_POLYGON_OFFSET_FILL)
            for (i in models.indices) {
                if (f.chassisOnly && linkKinds[i] in KIND_GIMBAL_YAW..KIND_MONITOR) continue
                Matrix.multiplyMM(mvp,0,view,0,models[i],0)
                glUniformMatrix4fv(matrix,1,false,mvp,0)
                if (pass == 0) {
                    glUniform3f(color, 0.055f, 0.067f, 0.090f)
                } else {
                    when (linkKinds[i]) {
                        KIND_BASE -> glUniform3f(color, 0.77f, 0.82f, 0.88f)
                        KIND_WHEEL -> glUniform3f(color, 0.92f, 0.95f, 0.98f)
                        KIND_GIMBAL_YAW -> glUniform3f(color, 0.557f, 0.357f, 0.961f)
                        KIND_GIMBAL_PITCH -> glUniform3f(color, 0.431f, 0.584f, 1.000f)
                        KIND_MONITOR -> glUniform3f(color, 0.898f, 0.635f, 0.220f)
                        KIND_ROLLER -> glUniform3f(color, 0.898f, 0.635f, 0.220f)
                        else -> glUniform3f(color, 0.180f, 0.796f, 0.533f)
                    }
                }
                val b = i*2 + pass
                glBindBuffer(GL_ARRAY_BUFFER,buffers[b])
                glVertexAttribPointer(0,3,GL_SHORT,false,0,0)
                val highlight = if (i == 0 && pass == 1) picoVertices else 0
                glDrawArrays(if (pass == 0) GL_TRIANGLES else GL_LINES,0,counts[b]-highlight)
                if (highlight > 0) {
                    glUniform3f(color,1f,.32f,.85f)
                    glDrawArrays(GL_LINES,counts[b]-highlight,highlight)
                }
            }
        }
    }
}
