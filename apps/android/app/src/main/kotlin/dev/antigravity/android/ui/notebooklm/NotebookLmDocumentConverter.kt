package dev.antigravity.android.ui.notebooklm

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import dev.antigravity.android.core.ui.components.ArtifactPreviewFileProvider
import dev.antigravity.shared.model.NotebookLmNoteBlockKind
import dev.antigravity.shared.model.NotebookLmNoteDocument
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * On-device document converters for Sync to NotebookLM (`v2-ds-notebooklm-notes`):
 * - Note + embedded pictures -> vector PDF (`PdfDocument`, preserving text & images together)
 * - HTML artifacts -> rendered PDF via offscreen WebView (expands `<details>`, preserves charts & text)
 * - SVG drawings -> 2,048px PNG
 * - `Share as PDF instead` / Reading Share via scoped [ArtifactPreviewFileProvider]
 */
object NotebookLmDocumentConverter {
    private const val PAGE_WIDTH = 595 // A4 @ 72dpi
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 48
    private const val MARGIN_TOP = 54
    private const val MARGIN_BOTTOM = 54
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN_X * 2
    private const val SVG_TARGET_PX = 2048

    fun renderNoteToPdf(
        document: NotebookLmNoteDocument,
        imageBytesByPath: Map<String, ByteArray> = emptyMap(),
    ): ByteArray = runCatching {
        renderNoteToPdfNative(document, imageBytesByPath)
    }.getOrElse {
        buildMinimalTextPdf(document)
    }

    private fun renderNoteToPdfNative(
        document: NotebookLmNoteDocument,
        imageBytesByPath: Map<String, ByteArray> = emptyMap(),
    ): ByteArray {
        val pdf = PdfDocument()
        var pageNum = 1
        var pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create()
        var page = pdf.startPage(pageInfo)
        var canvas = page.canvas
        var cursorY = MARGIN_TOP.toFloat()

        fun newPage() {
            pdf.finishPage(page)
            pageNum++
            pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create()
            page = pdf.startPage(pageInfo)
            canvas = page.canvas
            cursorY = MARGIN_TOP.toFloat()
        }

        fun ensureSpace(neededHeight: Float) {
            if (cursorY + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
                newPage()
            }
        }

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0C0D10")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0C0D10")
            textSize = 13.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A2C31")
            textSize = 11f
            typeface = Typeface.SANS_SERIF
        }
        val captionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#55585F")
            textSize = 9.5f
            typeface = Typeface.SANS_SERIF
        }
        val codePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D1E20")
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
        }
        val codeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F4F5F7")
            style = Paint.Style.FILL
        }

        fun drawWrapped(text: String, paint: TextPaint, indent: Int = 0, spaceAfter: Float = 10f) {
            val clean = stripInlineBoldMarkers(text)
            val width = (CONTENT_WIDTH - indent).coerceAtLeast(100)
            val layout = StaticLayout.Builder.obtain(clean, 0, clean.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(3f, 1.15f)
                .build()
            ensureSpace(layout.height.toFloat() + spaceAfter)
            canvas.save()
            canvas.translate((MARGIN_X + indent).toFloat(), cursorY)
            layout.draw(canvas)
            canvas.restore()
            cursorY += layout.height + spaceAfter
        }

        if (document.title.isNotBlank()) {
            drawWrapped(document.title, titlePaint, spaceAfter = 18f)
        }

        var numbered = 1
        for (block in document.blocks) {
            if (block.kind != NotebookLmNoteBlockKind.NUMBERED_LIST) numbered = 1
            when (block.kind) {
                NotebookLmNoteBlockKind.HEADING -> {
                    cursorY += 8f
                    drawWrapped(block.text, headingPaint, spaceAfter = 6f)
                }

                NotebookLmNoteBlockKind.TEXT -> {
                    drawWrapped(block.text, bodyPaint, spaceAfter = 10f)
                }

                NotebookLmNoteBlockKind.BULLETED_LIST -> {
                    drawWrapped("•  ${block.text}", bodyPaint, indent = 10, spaceAfter = 5f)
                }

                NotebookLmNoteBlockKind.NUMBERED_LIST -> {
                    drawWrapped("${numbered++}.  ${block.text}", bodyPaint, indent = 10, spaceAfter = 5f)
                }

                NotebookLmNoteBlockKind.CHECKLIST -> {
                    val mark = if (block.checked) "☑" else "☐"
                    drawWrapped("$mark  ${block.text}", bodyPaint, indent = 10, spaceAfter = 5f)
                }

                NotebookLmNoteBlockKind.CODE_BLOCK -> {
                    val codeText = block.text.ifBlank { " " }
                    val layout = StaticLayout.Builder.obtain(codeText, 0, codeText.length, codePaint, CONTENT_WIDTH - 20)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                        .setLineSpacing(2f, 1.1f)
                        .build()
                    val boxH = layout.height + 16f
                    ensureSpace(boxH + 10f)
                    canvas.drawRoundRect(
                        MARGIN_X.toFloat(),
                        cursorY,
                        (PAGE_WIDTH - MARGIN_X).toFloat(),
                        cursorY + boxH,
                        6f,
                        6f,
                        codeBgPaint,
                    )
                    canvas.save()
                    canvas.translate(MARGIN_X + 10f, cursorY + 8f)
                    layout.draw(canvas)
                    canvas.restore()
                    cursorY += boxH + 10f
                }

                NotebookLmNoteBlockKind.FIGURE -> {
                    val imgBytes = block.imagePath?.let { p ->
                        imageBytesByPath[p] ?: imageBytesByPath[p.substringAfterLast('/')]
                    }
                    val bitmap = imgBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    if (bitmap != null && bitmap.width > 0 && bitmap.height > 0) {
                        val scale = minOf(
                            CONTENT_WIDTH.toFloat() / bitmap.width.toFloat(),
                            280f / bitmap.height.toFloat(),
                        )
                        val drawW = (bitmap.width * scale).toInt().coerceAtLeast(1)
                        val drawH = (bitmap.height * scale).toInt().coerceAtLeast(1)
                        ensureSpace(drawH + 28f)
                        val dst = Rect(MARGIN_X, cursorY.toInt(), MARGIN_X + drawW, cursorY.toInt() + drawH)
                        canvas.drawBitmap(bitmap, null, dst, null)
                        bitmap.recycle()
                        cursorY += drawH + 6f
                    }
                    val caption = block.text.ifBlank { block.imageLabel.orEmpty() }
                    if (caption.isNotBlank()) {
                        drawWrapped(caption, captionPaint, spaceAfter = 14f)
                    }
                }
            }
        }

        pdf.finishPage(page)
        return ByteArrayOutputStream().use { out ->
            pdf.writeTo(out)
            pdf.close()
            out.toByteArray()
        }
    }

    /** Renders an HTML artifact in an offscreen WebView (expanding `<details>`) into a multi-page PDF. */
    suspend fun renderHtmlToPdf(context: Context, html: String): ByteArray? = withContext(Dispatchers.Main) {
        runCatching {
            val webView = WebView(context.applicationContext).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
            }
            val preparedHtml = injectPrintHelpers(html)
            val loaded = suspendCancellableCoroutine { cont ->
                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (cont.isActive) cont.resume(true)
                    }
                }
                webView.loadDataWithBaseURL("https://pocketion.local/", preparedHtml, "text/html", "UTF-8", null)
            }
            if (!loaded) {
                webView.destroy()
                return@runCatching null
            }
            delay(300L)
            val widthPx = PAGE_WIDTH * 2
            val widthSpec = View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            webView.measure(widthSpec, heightSpec)
            val totalHeight = webView.measuredHeight.coerceIn(PAGE_HEIGHT * 2, PAGE_HEIGHT * 16)
            webView.layout(0, 0, widthPx, totalHeight)

            val pdf = PdfDocument()
            val pageHeightPx = PAGE_HEIGHT * 2
            val numPages = ((totalHeight + pageHeightPx - 1) / pageHeightPx).coerceAtLeast(1)
            for (p in 0 until numPages) {
                val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, p + 1).create()
                val page = pdf.startPage(info)
                page.canvas.save()
                page.canvas.scale(0.5f, 0.5f)
                page.canvas.translate(0f, -(p * pageHeightPx).toFloat())
                webView.draw(page.canvas)
                page.canvas.restore()
                pdf.finishPage(page)
            }
            webView.destroy()
            ByteArrayOutputStream().use { out ->
                pdf.writeTo(out)
                pdf.close()
                out.toByteArray()
            }
        }.getOrNull()
    }

    /** Renders an SVG drawing into a 2,048px-wide PNG (`v2-ds-notebooklm-notes`). */
    suspend fun renderSvgToPng(context: Context, svgContent: String): ByteArray? = withContext(Dispatchers.Main) {
        runCatching {
            val wrapped = """
                <!doctype html><html><head><meta charset="utf-8"><style>
                html,body{margin:0;padding:0;background:#ffffff;display:flex;align-items:center;justify-content:center;}
                svg{width:${SVG_TARGET_PX}px;height:auto;display:block;}
                </style></head><body>$svgContent</body></html>
            """.trimIndent()
            val webView = WebView(context.applicationContext).apply {
                settings.javaScriptEnabled = false
                settings.allowFileAccess = false
                settings.allowContentAccess = false
            }
            suspendCancellableCoroutine { cont ->
                webView.webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (cont.isActive) cont.resume(true)
                    }
                }
                webView.loadDataWithBaseURL("https://pocketion.local/", wrapped, "text/html", "UTF-8", null)
            }
            delay(150L)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(SVG_TARGET_PX, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            webView.measure(widthSpec, heightSpec)
            val h = webView.measuredHeight.coerceIn(512, SVG_TARGET_PX)
            webView.layout(0, 0, SVG_TARGET_PX, h)
            val bitmap = Bitmap.createBitmap(SVG_TARGET_PX, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.WHITE)
            webView.draw(canvas)
            webView.destroy()
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
                bitmap.recycle()
                out.toByteArray()
            }
        }.getOrNull()
    }

    fun sharePdfBytes(context: Context, title: String, pdfBytes: ByteArray): Boolean = runCatching {
        val safeName = title.replace(Regex("[^A-Za-z0-9._\\-\\u4E00-\\u9FFF ]"), "_")
            .trim()
            .take(80)
            .ifEmpty { "pocketion-note" } + ".pdf"
        val file = ArtifactPreviewFileProvider.writeShareableFile(context, safeName, pdfBytes)
        val uri = FileProvider.getUriForFile(context, ArtifactPreviewFileProvider.authority(context), file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        true
    }.getOrDefault(false)

    private fun injectPrintHelpers(html: String): String {
        val helper = """
            <style>
            * { break-inside: avoid; }
            button, [role="tablist"], .no-print { display: none !important; }
            </style>
            <script>
            document.addEventListener('DOMContentLoaded', function() {
              document.querySelectorAll('details').forEach(function(d){ d.open = true; });
            });
            </script>
        """.trimIndent()
        return if (html.contains("</head>", ignoreCase = true)) {
            html.replace("</head>", "$helper</head>", ignoreCase = true)
        } else {
            helper + html
        }
    }

    private fun stripInlineBoldMarkers(text: String): String =
        text.replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")

    /**
     * Pure-Kotlin minimal PDF 1.4 generator used only as a fallback when Android's native
     * Skia [PdfDocument] backend is unavailable (for example, under JVM/Robolectric tests).
     */
    private fun buildMinimalTextPdf(document: NotebookLmNoteDocument): ByteArray {
        val lines = buildList {
            if (document.title.isNotBlank()) add(document.title)
            document.blocks.forEach { block ->
                val clean = stripInlineBoldMarkers(block.text).trim()
                if (clean.isNotEmpty()) add(clean)
            }
            if (isEmpty()) add("PocketIon Note")
        }.take(45)

        fun escapePdf(s: String): String = buildString {
            for (ch in s) {
                val safe = if (ch.code in 32..126) ch else '?'
                when (safe) {
                    '\\' -> append("\\\\")
                    '(' -> append("\\(")
                    ')' -> append("\\)")
                    else -> append(safe)
                }
            }
        }

        val streamBody = buildString {
            append("BT\n/F1 11 Tf\n48 790 Td\n15 TL\n")
            lines.forEachIndexed { idx, line ->
                val clipped = escapePdf(line.take(90))
                if (idx == 0) append("($clipped) Tj\n") else append("T* ($clipped) Tj\n")
            }
            append("ET\n")
        }.toByteArray(Charsets.US_ASCII)

        val objects = listOf(
            "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
            "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PAGE_WIDTH $PAGE_HEIGHT] " +
                "/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
            "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n",
            "5 0 obj\n<< /Length ${streamBody.size} >>\nstream\n${streamBody.decodeToString()}endstream\nendobj\n",
        )

        val out = ByteArrayOutputStream()
        fun writeAscii(text: String) = out.write(text.toByteArray(Charsets.US_ASCII))
        writeAscii("%PDF-1.4\n")
        val offsets = mutableListOf<Int>()
        for (obj in objects) {
            offsets += out.size()
            writeAscii(obj)
        }
        val xrefOffset = out.size()
        writeAscii("xref\n0 ${objects.size + 1}\n")
        writeAscii("0000000000 65535 f \n")
        for (offset in offsets) {
            writeAscii(String.format(java.util.Locale.US, "%010d 00000 n \n", offset))
        }
        writeAscii("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xrefOffset\n%%EOF\n")
        return out.toByteArray()
    }
}
