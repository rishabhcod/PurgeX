package com.example.securewipe

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import java.io.File
import java.io.FileOutputStream

class PdfGenerator(private val context: Context) {

    fun generatePdfFromJson(signedJson: String, filename: String): String {
        val outDir = context.getExternalFilesDir(null) ?: context.filesDir
        val file = File(outDir, filename)

        val document = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(595, 842, 1).create() // A4-ish
        val page = document.startPage(pageInfo)
        val canvas = page.canvas
        val paint = Paint()
        paint.textSize = 10f

        // write title
        paint.textSize = 14f
        canvas.drawText("Wipe Certificate", 20f, 30f, paint)

        paint.textSize = 10f
        val lines = signedJson.lines()
        var y = 60f
        for (line in lines) {
            canvas.drawText(line, 20f, y, paint)
            y += 14f
            // very simple single-page guard (does not paginate)
            if (y > pageInfo.pageHeight - 20) break
        }

        document.finishPage(page)
        FileOutputStream(file).use { fos ->
            document.writeTo(fos)
        }
        document.close()
        return file.absolutePath
    }
}


