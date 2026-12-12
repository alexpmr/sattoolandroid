package com.pt2vhf.sattool.core.sstv

enum class Channel { Y0, Y1, CR, CB, R, G, B }

enum class ColorSpace { YCRCB, RGB }

/** One timed part of a scan line. [channel] null means sync/porch/separator. */
data class Segment(val durationMs: Double, val channel: Channel? = null, val isSync: Boolean = false)

/**
 * An SSTV transmission mode. A "line" here is the repeating unit, which for PD and Robot 36 carries two image rows.
 */
data class SstvMode(
    val name: String,
    val vis: Int,
    val width: Int,
    val height: Int,
    val rowsPerLine: Int,
    val colorSpace: ColorSpace,
    val segments: List<Segment>,
    /** Extra time between the end of the VIS code and the first line (Scottie's leading sync). */
    val startOffsetMs: Double = 0.0,
) {
    val lineMs: Double = segments.sumOf { it.durationMs }
    val lines: Int get() = height / rowsPerLine
    val syncOffsetMs: Double = run {
        var t = 0.0
        for (s in segments) { if (s.isSync) return@run t; t += s.durationMs }
        0.0
    }
    val syncMs: Double = segments.firstOrNull { it.isSync }?.durationMs ?: 0.0
    val totalSeconds: Double get() = (startOffsetMs + lineMs * lines) / 1000.0

    companion object {
        private fun pd(name: String, vis: Int, w: Int, h: Int, pixelMs: Double): SstvMode {
            val c = w * pixelMs
            return SstvMode(
                name, vis, w, h, 2, ColorSpace.YCRCB,
                listOf(
                    Segment(20.0, isSync = true), Segment(2.08),
                    Segment(c, Channel.Y0), Segment(c, Channel.CR), Segment(c, Channel.CB), Segment(c, Channel.Y1),
                ),
            )
        }

        private fun martin(name: String, vis: Int, scanMs: Double) = SstvMode(
            name, vis, 320, 256, 1, ColorSpace.RGB,
            listOf(
                Segment(4.862, isSync = true), Segment(0.572),
                Segment(scanMs, Channel.G), Segment(0.572),
                Segment(scanMs, Channel.B), Segment(0.572),
                Segment(scanMs, Channel.R), Segment(0.572),
            ),
        )

        private fun scottie(name: String, vis: Int, scanMs: Double) = SstvMode(
            name, vis, 320, 256, 1, ColorSpace.RGB,
            listOf(
                Segment(1.5), Segment(scanMs, Channel.G),
                Segment(1.5), Segment(scanMs, Channel.B),
                Segment(9.0, isSync = true), Segment(1.5),
                Segment(scanMs, Channel.R),
            ),
            startOffsetMs = 9.0,
        )

        val ROBOT36 = SstvMode(
            "Robot 36", 8, 320, 240, 2, ColorSpace.YCRCB,
            listOf(
                Segment(9.0, isSync = true), Segment(3.0), Segment(88.0, Channel.Y0),
                Segment(4.5), Segment(1.5), Segment(44.0, Channel.CR),
                Segment(9.0), Segment(3.0), Segment(88.0, Channel.Y1),
                Segment(4.5), Segment(1.5), Segment(44.0, Channel.CB),
            ),
        )

        val ALL: List<SstvMode> = listOf(
            pd("PD50", 93, 320, 256, 0.286),
            pd("PD90", 99, 320, 256, 0.532),
            pd("PD120", 95, 640, 496, 0.19),
            pd("PD160", 98, 512, 400, 0.382),
            pd("PD180", 96, 640, 496, 0.286),
            pd("PD240", 97, 640, 496, 0.382),
            ROBOT36,
            martin("Martin 1", 44, 146.432),
            martin("Martin 2", 40, 73.216),
            scottie("Scottie 1", 60, 138.24),
            scottie("Scottie 2", 56, 88.064),
            scottie("Scottie DX", 76, 345.6),
        )

        fun byVis(code: Int): SstvMode? = ALL.firstOrNull { it.vis == code }
        fun byName(name: String): SstvMode? = ALL.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}
