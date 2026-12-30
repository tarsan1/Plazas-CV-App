package com.example.ai

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.example.data.holidays.MadridTime
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.Normalizer
import java.util.Locale

data class DocMetric(
    val label: String,
    val value: String
)

data class DocSection(
    val heading: String,
    val body: String,
    val bullets: List<String> = emptyList()
)

data class GeneratedDocumentSpec(
    val title: String,
    val subtitle: String,
    val summary: String,
    val keyMetrics: List<DocMetric> = emptyList(),
    val sections: List<DocSection> = emptyList(),
    val tableTitle: String = "",
    val tableHeaders: List<String> = emptyList(),
    val tableRows: List<List<String>> = emptyList(),
    val footnote: String = ""
)

data class RenderedAiDocument(
    val spec: GeneratedDocumentSpec,
    val pdfFile: File,
    val csvFile: File?,
    val pageCount: Int
)

object AiDocumentGenerator {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 36f
    private const val MARGIN_BOTTOM = 44f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2f

    private val COLOR_PRIMARY = Color.parseColor("#0F6B78")
    private val COLOR_SECONDARY = Color.parseColor("#1D8D8B")
    private val COLOR_TINT_BG = Color.parseColor("#EDF6F7")
    private val COLOR_ROW_ALT = Color.parseColor("#F5F9FA")
    private val COLOR_BORDER = Color.parseColor("#D0DFE2")
    private val COLOR_TEXT_DARK = Color.parseColor("#162B30")
    private val COLOR_TEXT_MUTED = Color.parseColor("#4F6970")

    fun renderAll(
        context: Context,
        spec: GeneratedDocumentSpec,
        timestampMillis: Long = System.currentTimeMillis()
    ): RenderedAiDocument {
        val dir = File(context.filesDir, "ai_docs").apply { mkdirs() }
        pruneOldDocs(dir, maxKeep = 25)
        val slug = safeFileSlug(spec.title).take(44).ifBlank { "informe_plazas" }
        val baseName = "${slug}_$timestampMillis"
        val pdfFile = File(dir, "$baseName.pdf")
        val pageCount = renderPdfToFile(spec, pdfFile, timestampMillis)
        val csvFile = if (spec.tableHeaders.isNotEmpty() && spec.tableRows.isNotEmpty()) {
            File(dir, "$baseName.csv").also { file ->
                file.writeText(buildCsv(spec), Charsets.UTF_8)
            }
        } else {
            null
        }
        return RenderedAiDocument(
            spec = spec,
            pdfFile = pdfFile,
            csvFile = csvFile,
            pageCount = pageCount
        )
    }

    internal fun renderPdfToFile(
        spec: GeneratedDocumentSpec,
        outputFile: File,
        timestampMillis: Long = System.currentTimeMillis()
    ): Int {
        val pdf = PdfDocument()
        val pageNumbers = mutableListOf<PdfDocument.PageInfo>()

        var pageIndex = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex).create())
        pageNumbers.add(page.info)
        var canvas = page.canvas
        var y = 0f

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 18.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(230, 255, 255, 255)
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_DARK
            textSize = 9.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val bulletPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_DARK
            textSize = 9.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_MUTED
            textSize = 8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val kpiValuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_PRIMARY
            textSize = 14.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val kpiLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_MUTED
            textSize = 7.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val thPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val tdPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_DARK
            textSize = 7.9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        fun finishPageAndStartNext(): Canvas {
            drawFooter(canvas, pageIndex, mutedPaint, spec.footnote)
            pdf.finishPage(page)
            pageIndex++
            page = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageIndex).create())
            pageNumbers.add(page.info)
            canvas = page.canvas
            y = 38f
            return canvas
        }

        fun ensureSpace(neededHeight: Float) {
            if (y + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                finishPageAndStartNext()
            }
        }

        // --- Header Banner ---
        val titleLayout = buildLayout(spec.title.ifBlank { "Informe de Plazas Docentes CV" }, titlePaint, CONTENT_WIDTH.toInt())
        val metaLine = buildString {
            if (spec.subtitle.isNotBlank()) {
                append(spec.subtitle)
                append(" · ")
            }
            append("Generado el ${MadridTime.formatDateTime(timestampMillis)}")
        }
        val subtitleLayout = buildLayout(metaLine, subtitlePaint, CONTENT_WIDTH.toInt())
        val bannerHeight = (28f + titleLayout.height + 6f + subtitleLayout.height + 22f).coerceAtLeast(92f)
        bgPaint.shader = LinearGradient(
            0f, 0f, PAGE_WIDTH.toFloat(), bannerHeight,
            COLOR_PRIMARY, COLOR_SECONDARY, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), bannerHeight, bgPaint)
        bgPaint.shader = null

        val eyebrowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(215, 255, 255, 255)
            textSize = 7.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("PLAZAS DOCENTES CV · INFORME IA", MARGIN_X, 20f, eyebrowPaint)
        drawLayout(canvas, titleLayout, MARGIN_X, 28f)
        drawLayout(canvas, subtitleLayout, MARGIN_X, 28f + titleLayout.height + 6f)
        y = bannerHeight + 16f

        // --- Key Metrics Grid (up to 4 per row) ---
        val metrics = spec.keyMetrics.filter { it.label.isNotBlank() && it.value.isNotBlank() }.take(8)
        if (metrics.isNotEmpty()) {
            val cols = metrics.size.coerceAtMost(4)
            val gap = 8f
            val cardWidth = (CONTENT_WIDTH - gap * (cols - 1)) / cols
            metrics.chunked(cols).forEach { rowMetrics ->
                ensureSpace(58f)
                val rowHeight = 48f
                rowMetrics.forEachIndexed { idx, metric ->
                    val left = MARGIN_X + idx * (cardWidth + gap)
                    val rect = RectF(left, y, left + cardWidth, y + rowHeight)
                    bgPaint.color = COLOR_TINT_BG
                    canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
                    canvas.drawRoundRect(rect, 8f, 8f, strokePaint)
                    val valLayout = buildLayout(metric.value, kpiValuePaint, (cardWidth - 14f).toInt().coerceAtLeast(24))
                    val lblLayout = buildLayout(metric.label.uppercase(Locale.forLanguageTag("es-ES")), kpiLabelPaint, (cardWidth - 14f).toInt().coerceAtLeast(24))
                    drawLayout(canvas, valLayout, left + 8f, y + 8f)
                    drawLayout(canvas, lblLayout, left + 8f, y + 29f)
                }
                y += rowHeight + 10f
            }
            y += 4f
        }

        // --- Executive Summary ---
        if (spec.summary.isNotBlank()) {
            val summaryLayout = buildLayout(spec.summary, bodyPaint, (CONTENT_WIDTH - 24f).toInt())
            val boxH = summaryLayout.height + 30f
            ensureSpace(boxH)
            val rect = RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + boxH)
            bgPaint.color = COLOR_ROW_ALT
            canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
            bgPaint.color = COLOR_PRIMARY
            canvas.drawRoundRect(RectF(MARGIN_X, y, MARGIN_X + 3.5f, y + boxH), 2f, 2f, bgPaint)
            canvas.drawText("RESUMEN", MARGIN_X + 12f, y + 15f, TextPaint(headingPaint).apply { textSize = 8.5f })
            drawLayout(canvas, summaryLayout, MARGIN_X + 12f, y + 21f)
            y += boxH + 14f
        }

        // --- Sections ---
        spec.sections.forEach { section ->
            if (section.heading.isBlank() && section.body.isBlank() && section.bullets.isEmpty()) return@forEach
            val headingLayout = if (section.heading.isNotBlank()) {
                buildLayout(section.heading, headingPaint, CONTENT_WIDTH.toInt())
            } else null
            val bodyLayout = if (section.body.isNotBlank()) {
                buildLayout(section.body, bodyPaint, CONTENT_WIDTH.toInt())
            } else null
            val minNeeded = (headingLayout?.height ?: 0) + 28f
            ensureSpace(minNeeded)
            if (headingLayout != null) {
                drawLayout(canvas, headingLayout, MARGIN_X, y)
                y += headingLayout.height + 4f
            }
            if (bodyLayout != null) {
                if (y + bodyLayout.height > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    finishPageAndStartNext()
                }
                drawLayout(canvas, bodyLayout, MARGIN_X, y)
                y += bodyLayout.height + 6f
            }
            section.bullets.filter { it.isNotBlank() }.forEach { bullet ->
                val bLayout = buildLayout("• $bullet", bulletPaint, (CONTENT_WIDTH - 10f).toInt())
                ensureSpace(bLayout.height + 4f)
                drawLayout(canvas, bLayout, MARGIN_X + 6f, y)
                y += bLayout.height + 3f
            }
            y += 10f
        }

        // --- Structured Table ---
        val headers = spec.tableHeaders.filter { it.isNotBlank() }
        if (headers.isNotEmpty() && spec.tableRows.isNotEmpty()) {
            val colWeights = computeColumnWeights(headers, spec.tableRows)
            val colWidths = colWeights.map { it * CONTENT_WIDTH }

            fun drawTableHeader() {
                val hLayouts = headers.mapIndexed { i, h ->
                    buildLayout(h, thPaint, (colWidths[i] - 8f).toInt().coerceAtLeast(18))
                }
                val hHeight = (hLayouts.maxOfOrNull { it.height } ?: 12) + 12f
                ensureSpace(hHeight + 24f)
                bgPaint.color = COLOR_PRIMARY
                canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + hHeight, bgPaint)
                var cx = MARGIN_X
                hLayouts.forEachIndexed { i, layout ->
                    drawLayout(canvas, layout, cx + 4f, y + 6f)
                    cx += colWidths[i]
                }
                y += hHeight
            }

            if (spec.tableTitle.isNotBlank()) {
                val tTitleLayout = buildLayout(spec.tableTitle, headingPaint, CONTENT_WIDTH.toInt())
                ensureSpace(tTitleLayout.height + 44f)
                drawLayout(canvas, tTitleLayout, MARGIN_X, y)
                y += tTitleLayout.height + 6f
            } else {
                ensureSpace(44f)
            }

            drawTableHeader()

            spec.tableRows.forEachIndexed { rowIdx, rawCells ->
                val cells = headers.indices.map { i -> rawCells.getOrNull(i).orEmpty() }
                val cLayouts = cells.mapIndexed { i, text ->
                    buildLayout(text, tdPaint, (colWidths[i] - 8f).toInt().coerceAtLeast(18))
                }
                val rowHeight = (cLayouts.maxOfOrNull { it.height } ?: 10) + 9f
                if (y + rowHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                    finishPageAndStartNext()
                    drawTableHeader()
                }
                if (rowIdx % 2 == 1) {
                    bgPaint.color = COLOR_ROW_ALT
                    canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, bgPaint)
                }
                canvas.drawLine(MARGIN_X, y + rowHeight, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)
                var cx = MARGIN_X
                cLayouts.forEachIndexed { i, layout ->
                    drawLayout(canvas, layout, cx + 4f, y + 4.5f)
                    cx += colWidths[i]
                }
                y += rowHeight
            }
        }

        drawFooter(canvas, pageIndex, mutedPaint, spec.footnote)
        pdf.finishPage(page)

        FileOutputStream(outputFile).use { out ->
            pdf.writeTo(out)
        }
        pdf.close()
        return pageIndex
    }

    private fun drawFooter(
        canvas: Canvas,
        pageIndex: Int,
        paint: TextPaint,
        footnote: String
    ) {
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_BORDER
            strokeWidth = 0.6f
        }
        val fy = PAGE_HEIGHT - 28f
        canvas.drawLine(MARGIN_X, fy - 6f, MARGIN_X + CONTENT_WIDTH, fy - 6f, linePaint)
        val note = footnote.ifBlank { "Datos locales de Plazas Docentes CV (fuente oficial GVA)." }.take(95)
        canvas.drawText(note, MARGIN_X, fy + 5f, paint)
        val pageLabel = "Pág. $pageIndex"
        val labelW = paint.measureText(pageLabel)
        canvas.drawText(pageLabel, MARGIN_X + CONTENT_WIDTH - labelW, fy + 5f, paint)
    }

    private fun buildLayout(text: String, paint: TextPaint, widthPx: Int): StaticLayout {
        val safeWidth = widthPx.coerceAtLeast(16)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(1.5f, 1.1f)
            .setIncludePad(false)
            .build()
    }

    private fun drawLayout(canvas: Canvas, layout: StaticLayout, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun computeColumnWeights(headers: List<String>, rows: List<List<String>>): List<Float> {
        val raw = headers.indices.map { i ->
            val hLow = headers[i].lowercase(Locale.ROOT)
            val avgLen = rows.take(20).map { it.getOrNull(i)?.length ?: 0 }.average().takeIf { !it.isNaN() } ?: 4.0
            when {
                hLow in setOf("#", "pos", "pos.", "nº", "n") -> 0.55f
                avgLen <= 5.0 && hLow.length <= 8 -> 0.78f
                hLow.contains("colegio") || hLow.contains("centro") || hLow.contains("nombre") -> 2.35f
                hLow.contains("observ") || hLow.contains("detalle") || hLow.contains("nota") -> 2.15f
                hLow.contains("barrio") || hLow.contains("localidad") || hLow.contains("municipio") -> 1.45f
                else -> (0.85f + (avgLen.toFloat() / 18f)).coerceIn(0.85f, 1.85f)
            }
        }
        val sum = raw.sum().coerceAtLeast(1f)
        return raw.map { it / sum }
    }

    fun buildCsv(spec: GeneratedDocumentSpec): String {
        val sb = StringBuilder("\uFEFF")
        fun escapeCsv(value: String): String {
            val clean = value.replace("\r\n", " ").replace("\n", " ").trim()
            return if (clean.contains(';') || clean.contains('"')) {
                "\"" + clean.replace("\"", "\"\"") + "\""
            } else clean
        }
        if (spec.tableHeaders.isNotEmpty()) {
            sb.appendLine(spec.tableHeaders.joinToString(";") { escapeCsv(it) })
            spec.tableRows.forEach { row ->
                val padded = spec.tableHeaders.indices.map { idx -> escapeCsv(row.getOrNull(idx).orEmpty()) }
                sb.appendLine(padded.joinToString(";"))
            }
        }
        return sb.toString()
    }

    fun safeFileSlug(title: String): String {
        val nfd = Normalizer.normalize(title.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        return nfd
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
    }

    private fun pruneOldDocs(dir: File, maxKeep: Int) {
        val groups = dir.listFiles().orEmpty()
            .groupBy { it.nameWithoutExtension }
            .entries
            .sortedByDescending { entry -> entry.value.maxOfOrNull { it.lastModified() } ?: 0L }
        groups.drop(maxKeep).forEach { entry ->
            entry.value.forEach { it.delete() }
        }
    }

    internal fun parseDocumentSpecJson(jsonString: String): GeneratedDocumentSpec {
        val obj = JSONObject(jsonString)
        val title = obj.optString("title", "Informe de Plazas Docentes CV").trim()
            .ifBlank { "Informe de Plazas Docentes CV" }
        val subtitle = obj.optString("subtitle", "").trim()
        val summary = obj.optString("summary", "").trim()
        val footnote = obj.optString("footnote", "").trim()
        val tableTitle = obj.optString("tableTitle", "").trim()

        val metricsArr = obj.optJSONArray("keyMetrics")
        val metrics = buildList {
            if (metricsArr != null) {
                for (i in 0 until metricsArr.length()) {
                    val m = metricsArr.optJSONObject(i) ?: continue
                    val label = m.optString("label", "").trim()
                    val value = m.optString("value", "").trim()
                    if (label.isNotBlank() && value.isNotBlank()) add(DocMetric(label, value))
                }
            }
        }

        val sectionsArr = obj.optJSONArray("sections")
        val sections = buildList {
            if (sectionsArr != null) {
                for (i in 0 until sectionsArr.length()) {
                    val s = sectionsArr.optJSONObject(i) ?: continue
                    val heading = s.optString("heading", "").trim()
                    val body = s.optString("body", "").trim()
                    val bulletsArr = s.optJSONArray("bullets")
                    val bullets = buildList {
                        if (bulletsArr != null) {
                            for (j in 0 until bulletsArr.length()) {
                                val b = bulletsArr.optString(j, "").trim()
                                if (b.isNotBlank()) add(b)
                            }
                        }
                    }
                    if (heading.isNotBlank() || body.isNotBlank() || bullets.isNotEmpty()) {
                        add(DocSection(heading, body, bullets))
                    }
                }
            }
        }

        val headersArr = obj.optJSONArray("tableHeaders")
        val headers = buildList {
            if (headersArr != null) {
                for (i in 0 until headersArr.length()) {
                    val h = headersArr.optString(i, "").trim()
                    if (h.isNotBlank()) add(h)
                }
            }
        }

        val rowsArr = obj.optJSONArray("tableRows")
        val rows = buildList {
            if (rowsArr != null) {
                for (i in 0 until rowsArr.length()) {
                    val rowObj = rowsArr.optJSONObject(i)
                    val cellsArr = rowObj?.optJSONArray("cells") ?: rowsArr.optJSONArray(i) ?: continue
                    val cells = (0 until cellsArr.length()).map { j -> cellsArr.optString(j, "").trim() }
                    if (cells.any { it.isNotBlank() }) add(cells)
                }
            }
        }

        return GeneratedDocumentSpec(
            title = title,
            subtitle = subtitle,
            summary = summary,
            keyMetrics = metrics,
            sections = sections,
            tableTitle = tableTitle,
            tableHeaders = headers,
            tableRows = rows,
            footnote = footnote
        )
    }
}
