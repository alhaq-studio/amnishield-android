package com.alhaq.amnishield.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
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

/**
 * Storage Access Framework helper for archiving and restoring AmniShield XML preferences.
 */
object ZipUtils {

    private const val TAG = "ZipUtils"
    private const val SHARED_PREFS_FOLDER = "shared_prefs"
    private const val XML_EXTENSION = ".xml"
    private const val ZIP_MIME_TYPE = "application/zip"

    fun registerDirectoryPicker(
        activity: AppCompatActivity,
        onDirectoryPicked: (Uri) -> Unit,
    ): ActivityResultLauncher<Intent> =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val pickedUri = result.data?.data ?: return@registerForActivityResult
            val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            activity.contentResolver.takePersistableUriPermission(pickedUri, rwFlags)
            onDirectoryPicked(pickedUri)
        }

    fun showDirectoryPicker(launcher: ActivityResultLauncher<Intent>) {
        launcher.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
    }

    fun showRestorePicker(launcher: ActivityResultLauncher<Intent>) {
        val openDoc = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = ZIP_MIME_TYPE
        }
        launcher.launch(openDoc)
    }

    fun createZipFileName(): String = "backup_${System.currentTimeMillis()}.zip"

    fun zipSharedPreferencesToUri(context: Context, outputUri: Uri) {
        val prefsDir = sharedPrefsDir(context)
        val xmlFiles = prefsDir.listFiles()?.filter { it.isFile }.orEmpty()
        runCatching {
            val stream = context.contentResolver.openOutputStream(outputUri) ?: return
            stream.use { rawOut ->
                ZipOutputStream(BufferedOutputStream(rawOut)).use { archive ->
                    for (candidate in xmlFiles) {
                        writeFileToZip(archive, candidate)
                    }
                }
            }
        }.onFailure { err ->
            Log.e(TAG, "Failed writing preferences archive", err)
        }
    }

    fun unzipSharedPreferencesFromUri(context: Context, inputUri: Uri): Boolean {
        val prefsDir = sharedPrefsDir(context).apply { if (!exists()) mkdirs() }
        val canonicalRoot = prefsDir.canonicalPath + File.separator

        return runCatching {
            var importedCount = 0
            val stream = context.contentResolver.openInputStream(inputUri) ?: return false
            stream.use { rawIn ->
                ZipInputStream(BufferedInputStream(rawIn)).use { archive ->
                    while (true) {
                        val zipEntry = archive.nextEntry ?: break
                        try {
                            if (!zipEntry.isDirectory && restoreEntryIfSafe(context, archive, zipEntry, prefsDir, canonicalRoot)) {
                                importedCount++
                            }
                        } finally {
                            archive.closeEntry()
                        }
                    }
                }
            }
            importedCount > 0
        }.getOrElse { err ->
            Log.e(TAG, "Failed restoring preferences archive", err)
            false
        }
    }

    private fun sharedPrefsDir(context: Context): File =
        File(context.filesDir.parent, SHARED_PREFS_FOLDER)

    private fun writeFileToZip(archive: ZipOutputStream, source: File) {
        archive.putNextEntry(ZipEntry(source.name))
        try {
            FileInputStream(source).use { input -> input.copyTo(archive) }
        } finally {
            archive.closeEntry()
        }
    }

    private fun restoreEntryIfSafe(
        context: Context,
        archive: ZipInputStream,
        entry: ZipEntry,
        targetDir: File,
        canonicalRoot: String,
    ): Boolean {
        val leafName = File(entry.name).name
        if (!leafName.endsWith(XML_EXTENSION)) return false

        val destination = File(targetDir, leafName)
        if (!destination.canonicalPath.startsWith(canonicalRoot)) {
            Log.w(TAG, "Blocked unsafe archive entry path: ${entry.name}")
            return false
        }

        if (destination.exists()) {
            destination.delete()
        }
        FileOutputStream(destination).use { output -> archive.copyTo(output) }

        val storeName = leafName.removeSuffix(XML_EXTENSION)
        context.getSharedPreferences(storeName, Context.MODE_PRIVATE).all
        return true
    }
}
