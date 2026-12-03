package com.drivetest.lte5g.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * Renders the floating RSRP Signal Level legend PNG bundled inside KMZ archives
 * as a Google Earth `<ScreenOverlay>`.
 *
 * Uses native Android [Bitmap]/[Canvas] at 2x resolution on device for sharp typography
 * and falls back to a minimal spec-valid pure-Kotlin PNG encoder in JVM unit tests
 * where Android framework graphics stubs are unmocked.
 */
object KmlLegendRenderer {

    data class LegendSpec(
        val logicalWidth: Int,
        val logicalHeight: Int,
        val pngBytes: ByteArray
    )

    private const val SINGLE_WIDTH = 296
    private const val SINGLE_HEIGHT = 216
    private const val DUAL_WIDTH = 320
    private const val DUAL_HEIGHT = 216
    private const val RENDER_SCALE = 2

    private val RSRP_ARGB = intArrayOf(
        0xFF10B981.toInt(),
        0xFF22C55E.toInt(),
        0xFFEAB308.toInt(),
        0xFFF97316.toInt(),
        0xFFEF4444.toInt()
    )

    val RSRP_TIER_LABELS: List<String> = listOf(
        "≥ -85 dBm (Excellent)",
        "-85 to -95 dBm (Good)",
        "-95 to -105 dBm (Fair)",
        "-105 to -115 dBm (Poor)",
        "< -115 dBm (Bad)"
    )

    fun dimensionsFor(hasSim2: Boolean): Pair<Int, Int> =
        if (hasSim2) DUAL_WIDTH to DUAL_HEIGHT else SINGLE_WIDTH to SINGLE_HEIGHT

    fun render(
        sim1Label: String,
        sim2Label: String?,
        hasSim2: Boolean
    ): LegendSpec {
        val (w, h) = dimensionsFor(hasSim2)
        val png = try {
            renderWithAndroidCanvas(w, h, sim1Label, sim2Label, hasSim2)
        } catch (_: RuntimeException) {
            encodeFallbackPng(w, h)
        } catch (_: LinkageError) {
            encodeFallbackPng(w, h)
        }
        return LegendSpec(logicalWidth = w, logicalHeight = h, pngBytes = png)
    }

    private fun renderWithAndroidCanvas(
        logicalW: Int,
        logicalH: Int,
        sim1Label: String,
        sim2Label: String?,
        hasSim2: Boolean
    ): ByteArray {
        val bitmap = Bitmap.createBitmap(
            logicalW * RENDER_SCALE,
            logicalH * RENDER_SCALE,
            Bitmap.Config.ARGB_8888
        )
        try {
            val canvas = Canvas(bitmap)
            canvas.scale(RENDER_SCALE.toFloat(), RENDER_SCALE.toFloat())

            val cardRect = RectF(1f, 1f, logicalW - 1f, logicalH - 1f)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xEB0F172A.toInt()
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(cardRect, 14f, 14f, bgPaint)

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF334155.toInt()
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            canvas.drawRoundRect(cardRect, 14f, 14f, borderPaint)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF94A3B8.toInt()
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
            }
            canvas.drawText("RSRP SIGNAL LEVEL (dBm)", 18f, 30f, titlePaint)

            val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF1E293B.toInt()
                strokeWidth = 1f
            }

            val swatchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
            }

            val rowTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFF8FAFC.toInt()
                textSize = 13f
                typeface = Typeface.DEFAULT
            }

            val subtitleText = if (hasSim2) {
                "${truncate(sim1Label, 18)}  |  ${truncate(sim2Label ?: "SIM 2", 18)}"
            } else {
                truncate(sim1Label, 32)
            }
            val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFCBD5E1.toInt()
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
            }
            canvas.drawText(subtitleText, 18f, 48f, subtitlePaint)
            canvas.drawLine(18f, 58f, logicalW - 18f, 58f, dividerPaint)

            RSRP_TIER_LABELS.forEachIndexed { idx, label ->
                val rowTop = 68f + idx * 28f
                swatchPaint.color = RSRP_ARGB[idx]
                canvas.drawRoundRect(
                    RectF(18f, rowTop + 3f, 32f, rowTop + 17f),
                    3.5f,
                    3.5f,
                    swatchPaint
                )
                canvas.drawText(label, 44f, rowTop + 15f, rowTextPaint)
            }

            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
            return baos.toByteArray()
        } finally {
            bitmap.recycle()
        }
    }

    private fun truncate(text: String, maxLen: Int): String =
        if (text.length <= maxLen) text else text.take(maxLen - 1) + "…"

    /**
     * Pure-Kotlin fallback PNG encoder (RGBA, 8-bit) used only in non-Android JVM unit tests.
     * Draws the dark card backdrop and standard green -> red RSRP swatch squares at [width]x[height].
     */
    private fun encodeFallbackPng(width: Int, height: Int): ByteArray {
        val raw = ByteArray((1 + width * 4) * height)
        val bgArgb = 0xEB0F172A.toInt()
        val borderArgb = 0xFF334155.toInt()

        for (y in 0 until height) {
            val rowStart = y * (1 + width * 4)
            raw[rowStart] = 0 // PNG filter type None
            for (x in 0 until width) {
                var pixel = if (x == 0 || y == 0 || x == width - 1 || y == height - 1) borderArgb else bgArgb
                for (idx in 0 until 5) {
                    val top = 71 + idx * 28
                    if (y in top until (top + 14) && x in 18 until 32) {
                        pixel = RSRP_ARGB[idx]
                    }
                }
                val off = rowStart + 1 + x * 4
                raw[off] = ((pixel ushr 16) and 0xFF).toByte()     // R
                raw[off + 1] = ((pixel ushr 8) and 0xFF).toByte()  // G
                raw[off + 2] = (pixel and 0xFF).toByte()           // B
                raw[off + 3] = ((pixel ushr 24) and 0xFF).toByte() // A
            }
        }

        val compressed = deflate(raw)
        val out = ByteArrayOutputStream()
        val dos = DataOutputStream(out)
        dos.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

        val ihdr = ByteArrayOutputStream()
        DataOutputStream(ihdr).apply {
            writeInt(width)
            writeInt(height)
            writeByte(8) // bit depth
            writeByte(6) // RGBA
            writeByte(0) // compression
            writeByte(0) // filter
            writeByte(0) // interlace
        }
        writeChunk(dos, "IHDR", ihdr.toByteArray())
        writeChunk(dos, "IDAT", compressed)
        writeChunk(dos, "IEND", ByteArray(0))
        dos.flush()
        return out.toByteArray()
    }

    private fun deflate(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buf)
            if (n > 0) out.write(buf, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun writeChunk(dos: DataOutputStream, type: String, payload: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        dos.writeInt(payload.size)
        dos.write(typeBytes)
        dos.write(payload)
        val crc = CRC32().apply {
            update(typeBytes)
            update(payload)
        }
        dos.writeInt(crc.value.toInt())
    }
}
