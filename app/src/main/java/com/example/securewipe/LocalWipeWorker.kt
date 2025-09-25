package com.example.securewipe

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.Data
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.Date
import java.util.Random

class LocalWipeWorker(appContext: Context, workerParams: WorkerParameters) : Worker(appContext, workerParams) {

    override fun doWork(): Result {
        try {
            val appContext = applicationContext
            val prefs = appContext.getSharedPreferences("app_prefs", Context.MODE_PRIVATE)
            val uriString = prefs.getString("download_uri", null)

            if (uriString != null) {
                // Use SAF to wipe selected tree (for example: Download)
                val treeUri = Uri.parse(uriString)
                log("Starting SAF wipe for $treeUri")
                wipeWithSaf(treeUri)
                val outputPath = buildAndSaveAudit("saf-wipe", treeUri.toString())
                val output = Data.Builder().putString("output_path", outputPath).build()
                return Result.success(output)
            } else {
                // Fallback: custom test folder on external storage (or app external folder)
                val targetDir: File = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    Environment.isExternalStorageManager()) {
                    File(Environment.getExternalStorageDirectory(), "SecureWipeTest")
                } else {
                    appContext.getExternalFilesDir(null) ?: appContext.filesDir
                }

                if (!targetDir.exists()) {
                    val out = buildAndSaveAudit("no-files", targetDir.absolutePath)
                    val output = Data.Builder().putString("output_path", out).build()
                    return Result.success(output)
                }

                overwriteAndDeleteRecursively(targetDir)
                val outputPath = buildAndSaveAudit("local-overwrite", targetDir.absolutePath)
                val output = Data.Builder().putString("output_path", outputPath).build()
                return Result.success(output)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            return Result.failure()
        }
    }

    private fun log(msg: String) {
        Log.d("LocalWipeWorker", msg)
    }

    private fun wipeWithSaf(treeUri: Uri) {
        try {
            val resolver = applicationContext.contentResolver
            val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)

            resolver.query(childrenUri, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
            ), null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val childId = cursor.getString(0)
                    val mime = cursor.getString(1)
                    val name = cursor.getString(2)
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)

                    try {
                        // If child is a directory, recurse
                        if (DocumentsContract.Document.MIME_TYPE_DIR == mime) {
                            // recurse into directory
                            wipeWithSaf(childUri)
                            // attempt to delete dir after its children are cleaned
                            try {
                                DocumentsContract.deleteDocument(resolver, childUri)
                            } catch (ex: Exception) {
                                ex.printStackTrace()
                            }
                        } else {
                            // attempt to delete file
                            try {
                                DocumentsContract.deleteDocument(resolver, childUri)
                            } catch (ex: Exception) {
                                ex.printStackTrace()
                            }
                        }
                    } catch (ex: Exception) {
                        ex.printStackTrace()
                    }
                }
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    private fun overwriteAndDeleteRecursively(file: File) {
        if (file.isDirectory) {
            file.listFiles()?.forEach { overwriteAndDeleteRecursively(it) }
            file.delete()
        } else {
            overwriteFile(file)
            file.delete()
        }
    }

    private fun overwriteFile(f: File) {
        try {
            if (!f.exists()) return
            val size = f.length()
            if (size <= 0) {
                f.writeBytes(ByteArray(0))
                return
            }
            val buffer = ByteArray(8192)
            val random = Random()
            FileOutputStream(f).use { fos ->
                var written: Long = 0
                while (written < size) {
                    random.nextBytes(buffer)
                    val toWrite = if (size - written >= buffer.size) buffer.size else (size - written).toInt()
                    fos.write(buffer, 0, toWrite)
                    written += toWrite
                }
                fos.fd.sync()
            }
        } catch (ex: Exception) {
            ex.printStackTrace()
        }
    }

    private fun buildAndSaveAudit(method: String, detailsPath: String): String {
        val audit = JSONObject()
        audit.put("timestamp", Date().time)
        audit.put("method", method)
        val details = JSONObject()
        details.put("target", detailsPath)
        audit.put("details", details)
        val device = JSONObject()
        device.put("model", android.os.Build.MODEL)
        device.put("manufacturer", android.os.Build.MANUFACTURER)
        device.put("sdk", android.os.Build.VERSION.SDK_INT)
        audit.put("device", device)

        // sign JSON
        val signer = CertificateSigner(applicationContext)
        val signed = signer.signJson(audit.toString())

        // save signed JSON to file
        val outDir = applicationContext.getExternalFilesDir(null) ?: applicationContext.filesDir
        val jsonFile = File(outDir, "wipe_certificate_${Date().time}.json")
        jsonFile.writeText(signed)

        // Save PDF
        val pdfGenerator = PdfGenerator(applicationContext)
        val pdfPath = pdfGenerator.generatePdfFromJson(signed, "wipe_certificate_${Date().time}.pdf")

        return jsonFile.absolutePath + " | PDF: " + pdfPath
    }
}
