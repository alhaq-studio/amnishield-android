package com.alhaq.amnishield.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object ZipUtils {
    // Register this in your activity
    fun registerDirectoryPicker(
        activity: AppCompatActivity,
        onDirectoryPicked: (Uri) -> Unit
    ): ActivityResultLauncher<Intent> {
        return activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            result.data?.data?.let { uri ->
                // Persist permission for future access
                val takeFlags =
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                activity.contentResolver.takePersistableUriPermission(uri, takeFlags)
                onDirectoryPicked(uri)
            }
        }
    }


    // Function to show directory picker
    fun showDirectoryPicker(launcher: ActivityResultLauncher<Intent>) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        launcher.launch(intent)
    }

    // Save zip to user selected location
    fun zipSharedPreferencesToUri(context: Context, outputUri: Uri) {
        try {
            context.contentResolver.openOutputStream(outputUri)?.use { outputStream ->
                ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
                    // Get list of shared preferences files
                    val sharedPrefsDir = File(context.filesDir.parent, "shared_prefs")

                    for (file in sharedPrefsDir.listFiles() ?: emptyArray()) {
                        FileInputStream(file).use { fis ->
                            val entry = ZipEntry(file.name)
                            zos.putNextEntry(entry)
                            fis.copyTo(zos)
                            zos.closeEntry()
                        }
                    }

                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // Load zip from user selected location
    fun unzipSharedPreferencesFromUri(context: Context, inputUri: Uri): Boolean {
        return try {
            var restoredXmlCount = 0
            context.contentResolver.openInputStream(inputUri)?.use { inputStream ->
                ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                    val sharedPrefsDir = File(context.filesDir.parent, "shared_prefs")
                    if (!sharedPrefsDir.exists()) {
                        sharedPrefsDir.mkdirs()
                    }
                    val canonicalBase = sharedPrefsDir.canonicalPath + File.separator

                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val entryName = File(entry.name).name
                            if (entryName.endsWith(".xml")) {
                                val outputFile = File(sharedPrefsDir, entryName)
                                if (outputFile.canonicalPath.startsWith(canonicalBase)) {
                                    if (outputFile.exists()) {
                                        outputFile.delete()
                                    }
                                    FileOutputStream(outputFile).use { outputStream ->
                                        zis.copyTo(outputStream)
                                    }
                                    val prefsName = entryName.removeSuffix(".xml")
                                    val sharedPreferences =
                                        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                                    sharedPreferences.all
                                    restoredXmlCount++
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            restoredXmlCount > 0
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // Utility function to create a zip file name with timestamp
    fun createZipFileName(): String {
        val timestamp = System.currentTimeMillis()
        return "backup_$timestamp.zip"
    }

    fun showRestorePicker(launcher: ActivityResultLauncher<Intent>) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/zip"
        }
        launcher.launch(intent)
    }
}