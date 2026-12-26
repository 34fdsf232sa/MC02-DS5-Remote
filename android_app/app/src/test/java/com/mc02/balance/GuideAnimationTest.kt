package com.mc02.balance

import com.mc02.balance.kinematics.GuideAnimation
import com.mc02.balance.viewmodel.StandupGuideChecks
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import kotlin.math.abs

class GuideAnimationTest {

    private fun loadGuideJson(): String {
        val candidates = listOf(
            File("src/main/assets/chassis/p2_guide.json"),
            File("app/src/main/assets/chassis/p2_guide.json"),
            File("android_app/app/src/main/assets/chassis/p2_guide.json")
        )
        val file = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate p2_guide.json from ${File(".").absolutePath}")
        return file.readText(Charsets.UTF_8)
    }

    private fun upZFromQuat(row: FloatArray): Float {
        val qx = row[5]
        val qy = row[6]
        return 1f - 2f * (qx * qx + qy * qy)
    }

    @Test
    fun loadsAllFourClipsWithExpectedMetaAndPhases() {
        val json = loadGuideJson()
        val anim = GuideAnimation(json)

        val clipIds = anim.availableClips.map { it.id }
        assertEquals(listOf("calibrate", "manual", "stand", "stand_p5"), clipIds)
        assertEquals(
            listOf("垂直标定", "手动摆放", "仿真起身", "P5 交接"),
            anim.availableClips.map { it.label }
        )
        assertTrue(anim.availableClips.all { it.badge.isNotBlank() && it.durationMs > 1000f })

        for (id in clipIds) {
            val dur = anim.duration(id)
            assertTrue("$id duration should be positive", dur > 0f)
            val marks = anim.phases(id)
            assertTrue("$id phases should be non-empty", marks.isNotEmpty())
            assertEquals(0f, marks.first().timeMs, 1e-3f)
            assertTrue(marks.zipWithNext().all { (a, b) -> a.timeMs < b.timeMs })
            assertNotNull(anim.phaseAt(id, 0f))
            assertEquals(marks.last().label, anim.phaseAt(id, dur)?.label)
            assertEquals(marks.first().label, anim.phaseAt(id, -100f)?.label)
        }
    }

    @Test
    fun allSampledRowsAreFiniteWithUnitQuaternions() {
        val anim = GuideAnimation(loadGuideJson())
        for (meta in anim.availableClips) {
            val dur = anim.duration(meta.id)
            var t = 0f
            while (t <= dur + 0.01f) {
                val row = anim.sample(meta.id, t)
                assertEquals(26, row.size)
                assertTrue("${meta.id}@$t non-finite", row.all { it.isFinite() })
                val qNorm2 = (4..7).sumOf { row[it].toDouble() * row[it] }
                assertTrue("${meta.id}@$t bad quat norm^2=$qNorm2", qNorm2 in 0.99..1.01)
                t += 50f
            }
        }
    }

    @Test
    fun calibrateEndsVerticalAndConnectsSeamlesslyToManual() {
        val anim = GuideAnimation(loadGuideJson())
        val calEnd = anim.sample("calibrate", anim.duration("calibrate"))
        val manStart = anim.sample("manual", 0f)

        // joint_order: [8]=LR, [11]=LF, [15]=RR, [18]=RF
        assertEquals(0.7239f, calEnd[11], 0.002f)
        assertEquals(0.7239f, calEnd[18], 0.002f)
        assertEquals(1.1876f, calEnd[8], 0.002f)
        assertEquals(1.1887f, calEnd[15], 0.002f)

        for (idx in listOf(8, 11, 15, 18)) {
            assertEquals("seam mismatch at col $idx", calEnd[idx], manStart[idx], 1e-4f)
        }
    }

    @Test
    fun manualEndPassesStandupGuideGeometryAndMatchesTargetReference() {
        val anim = GuideAnimation(loadGuideJson())
        val target = anim.targetReferenceRow()
        val manEnd = anim.sample("manual", anim.duration("manual"))
        assertEquals(26, target.size)
        assertTrue(target.all { it.isFinite() })
        for (i in 0 until 26) {
            assertEquals(manEnd[i], target[i], 1e-6f)
        }

        val qHips = floatArrayOf(target[11], target[8], target[18], target[15]) // LF, LR, RF, RR
        val upZ = upZFromQuat(target)
        val checks = StandupGuideChecks.geometry(qHips, upZ)
        assertTrue("manual end failed geometry: $checks", checks.all { it.passed == true })

        for (i in 0..3) {
            assertEquals(
                "hip[$i] differs from referenceHips",
                StandupGuideChecks.referenceHips[i],
                qHips[i],
                0.001f
            )
        }

        // Mutating returned array must not corrupt internal state
        val saved = target[3]
        target[3] = 99f
        assertEquals(saved, anim.targetReferenceRow()[3], 1e-6f)

        // Manual start should differ from end by ~15 cm forward wheel shift in body frame
        val manStart = anim.sample("manual", 0f)
        val pushM = target[22] - manStart[22]
        assertTrue("Expected ~0.15 m wheel push, got $pushM", pushM in 0.13f..0.17f)
    }

    @Test
    fun standAndStandP5LiftAboveStandingThreshold() {
        val anim = GuideAnimation(loadGuideJson())
        for (clip in listOf("stand", "stand_p5")) {
            val dur = anim.duration(clip)
            var maxZ = Float.NEGATIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var t = 0f
            while (t <= dur) {
                val z = anim.sample(clip, t)[3]
                if (z > maxZ) maxZ = z
                if (z < minZ) minZ = z
                t += 20f
            }
            assertTrue("$clip max base_z should exceed 0.35 m, got $maxZ", maxZ > 0.35f)
            assertTrue("$clip min base_z should stay grounded above 0.18 m, got $minZ", minZ >= 0.18f)
            val endZ = anim.sample(clip, dur)[3]
            assertTrue("$clip end base_z should stand above 0.38 m, got $endZ", endZ > 0.38f)
        }

        // Stand seam stays close to manual target pose
        val target = anim.targetReferenceRow()
        val standStart = anim.sample("stand", 0f)
        for (idx in listOf(8, 11, 15, 18)) {
            assertTrue(
                "stand start mismatch at col $idx: ${abs(target[idx] - standStart[idx])}",
                abs(target[idx] - standStart[idx]) < 0.01f
            )
        }
    }

    @Test
    fun rejectsNonVisualOnlyJson() {
        val tampered = loadGuideJson().replace("\"visual_only\":true", "\"visual_only\":false")
        assertThrows(IllegalArgumentException::class.java) {
            GuideAnimation(tampered)
        }
    }
}
