package com.example.securewipe

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager

class MainActivity : AppCompatActivity() {
    private lateinit var statusText: TextView
    private lateinit var grantAccessButton: Button
    private lateinit var wipeButton: Button

    // New UI elements
    private lateinit var aboutToggle: TextView
    private lateinit var aboutText: TextView
    private lateinit var howToggle: TextView
    private lateinit var howScroll: ScrollView
    private lateinit var progressContainer: View
    private lateinit var progressText: TextView

    private val uiHandler = Handler(Looper.getMainLooper())

    // Activity Result API for SAF (folder picker)
    private val openDocumentTreeLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
            if (uri != null) {
                try {
                    // Persist permission so background worker can use it later
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                    getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit()
                        .putString("download_uri", uri.toString())
                        .apply()
                    Toast.makeText(this, "Folder access saved.", Toast.LENGTH_LONG).show()
                    typeStatus("> Status: Download access granted")
                } catch (ex: Exception) {
                    ex.printStackTrace()
                    Toast.makeText(
                        this,
                        "Failed to take permission: ${ex.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                Toast.makeText(this, "No folder selected.", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Existing UI
        statusText = findViewById(R.id.statusText)
        grantAccessButton = findViewById(R.id.grantAccessButton)
        wipeButton = findViewById(R.id.wipeButton)

        // New UI
        aboutToggle = findViewById(R.id.aboutToggle)
        aboutText = findViewById(R.id.aboutText)
        howToggle = findViewById(R.id.howToggle)
        howScroll = findViewById(R.id.howScroll)
        progressContainer = findViewById(R.id.progressContainer)
        progressText = findViewById(R.id.progressText)

        // SAF button
        grantAccessButton.setOnClickListener {
            typeStatus("> Requesting SAF permission...\n> Please select folder in picker.")
            openDocumentTreeLauncher.launch(null)
        }

        // Wipe button
        wipeButton.setOnClickListener {
            if (requiresManageAllFilesPermission() && !hasManageAllFilesPermission()) {
                Toast.makeText(
                    this,
                    "Please grant ‘All files access’ on the next screen (optional).",
                    Toast.LENGTH_LONG
                ).show()
                requestManageAllFilesPermission()
            } else {
                startWipe()
            }
        }

        // Toggles
        aboutToggle.setOnClickListener { toggleView(aboutToggle, aboutText) }
        howToggle.setOnClickListener { toggleView(howToggle, howScroll) }
    }

    private fun startWipe() {
        typeStatus("> Wipe queued...")
        progressContainer.visibility = View.VISIBLE
        progressText.text = "Wiping... performing crypto-erase"

        val work = OneTimeWorkRequestBuilder<LocalWipeWorker>().build()
        WorkManager.getInstance(applicationContext).enqueue(work)

        WorkManager.getInstance(applicationContext)
            .getWorkInfoByIdLiveData(work.id)
            .observe(this) { info ->
                if (info != null) {
                    typeStatus("> Status: ${info.state}")
                    if (info.state.isFinished) {
                        progressContainer.visibility = View.GONE
                        val output = info.outputData.getString("output_path") ?: "No output path"
                        Toast.makeText(
                            this,
                            "Wipe finished. Certificate: $output",
                            Toast.LENGTH_LONG
                        ).show()
                        typeStatus("> DONE: Keyslot destroyed.\n> Ciphertext remains but is undecryptable.")
                    }
                }
            }
    }

    private fun requiresManageAllFilesPermission() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    private fun hasManageAllFilesPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            android.os.Environment.isExternalStorageManager()
        } else true
    }

    private fun requestManageAllFilesPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
            intent.data = Uri.parse("package:$packageName")
            startActivity(intent)
        }
    }

    // --- Helpers for typing + toggles ---

    private fun toggleView(toggle: TextView, target: View) {
        if (target.visibility == View.VISIBLE) {
            target.animate().alpha(0f).setDuration(160).withEndAction {
                target.visibility = View.GONE
                val label = toggle.text.toString().substringAfter(" ")
                toggle.text = "▶ $label"
            }
        } else {
            target.alpha = 0f
            target.visibility = View.VISIBLE
            target.animate().alpha(1f).setDuration(160)
            val label = toggle.text.toString().substringAfter(" ")
            toggle.text = "▼ $label"
        }
    }

    private fun typeStatus(message: String, delayMs: Long = 15) {
        statusText.text = ""
        var i = 0
        val runnable = object : Runnable {
            override fun run() {
                if (i <= message.length) {
                    statusText.text = message.substring(0, i)
                    findViewById<ScrollView>(R.id.statusScroll).post {
                        findViewById<ScrollView>(R.id.statusScroll).fullScroll(View.FOCUS_DOWN)
                    }
                    i++
                    uiHandler.postDelayed(this, delayMs)
                }
            }
        }
        uiHandler.post(runnable)
    }
}
