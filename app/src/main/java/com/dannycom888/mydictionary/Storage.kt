package com.dannycom888.mydictionary

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File

/**
 * Where the dictionaries live.
 *
 * Folders: /MyDictionary/Dicts + /MyDictionary/AudioLib at the root of the
 * internal storage, BlueDict-style. They are auto-created two ways:
 *  1. MediaStore insert of a ".keep" placeholder (My Reading v1.0.10's
 *     proven path) — creates the visible folder tree with NO permission.
 *  2. Plain mkdirs once All Files Access is granted.
 *
 * Reading back is the hard part: Android 11+ will not let an app read
 * arbitrary non-media files that a file manager copied in unless the app
 * holds All Files Access (MANAGE_EXTERNAL_STORAGE) or a SAF tree grant.
 * MediaStore can *create* the folders but cannot read back other apps'
 * .mdx files. So: primary backend = direct files under All Files Access;
 * fallback backend = the user picks the MyDictionary folder once in the
 * system picker (SAF), which we persist. Both scan the same folder tree.
 */
object Storage {
    const val ROOT_NAME = "MyDictionary"
    const val DICTS = "Dicts"
    const val AUDIO = "AudioLib"
    private const val KEEP = ".keep"

    fun rootDir(): File = File(Environment.getExternalStorageDirectory(), ROOT_NAME)
    fun dictsDir(): File = File(rootDir(), DICTS)
    fun audioDir(): File = File(rootDir(), AUDIO)

    fun hasAllFilesAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= 30) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    /** Create the folder tree via MediaStore (no permission needed). */
    fun ensureFoldersMediaStore(context: Context) {
        try {
            ensureKeep(context, "$ROOT_NAME/$DICTS/")
            ensureKeep(context, "$ROOT_NAME/$AUDIO/")
        } catch (e: Exception) {
            // best effort — the SAF / direct paths can still create them
        }
    }

    private fun ensureKeep(context: Context, relativePath: String) {
        val resolver = context.contentResolver
        val collection = MediaStore.Files.getContentUri("external")
        val selection =
            "${MediaStore.Files.FileColumns.RELATIVE_PATH} = ? AND " +
                "${MediaStore.Files.FileColumns.DISPLAY_NAME} = ?"
        resolver.query(collection, arrayOf(MediaStore.Files.FileColumns._ID), selection,
            arrayOf(relativePath, KEEP), null)?.use { c ->
            if (c.moveToFirst()) return
        }
        val values = ContentValues().apply {
            put(MediaStore.Files.FileColumns.DISPLAY_NAME, KEEP)
            put(MediaStore.Files.FileColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.Files.FileColumns.MIME_TYPE, "application/octet-stream")
        }
        val uri = resolver.insert(collection, values) ?: return
        resolver.openOutputStream(uri)?.use { it.write(0) }
    }

    /** Create the folder tree directly (needs All Files Access / legacy permission). */
    fun ensureFoldersDirect() {
        try {
            dictsDir().mkdirs()
            audioDir().mkdirs()
        } catch (e: Exception) {
            // ignored — surfaced via scan results
        }
    }

    private val KEEP_DEDUP_NAME = Regex("""^_ \(\d+\)\.keep$""")

    /**
     * True only for this app's own MediaStore placeholder files:
     * named exactly "_.keep" or a system dedup variant "_ (N).keep",
     * and at most 1 byte (the app wrote exactly 1 byte). Pure —
     * unit-tested; folder scoping is the caller's job.
     */
    fun isStrayKeepPlaceholder(name: String, sizeBytes: Long): Boolean =
        sizeBytes <= 1 && (name == "_.keep" || KEEP_DEDUP_NAME.matches(name))

    /**
     * Delete stray _.keep placeholders from the three app folders
     * (MyDictionary/, MyDictionary/Dicts/, MyDictionary/AudioLib/).
     * Direct-file access only — never called on the SAF path.
     * Conservative by construction: only the exact placeholder name
     * pattern at <= 1 byte, only files directly inside those three
     * folders (dictionary subfolders are never entered). Best-effort
     * and silent.
     */
    fun deleteStrayKeepPlaceholders() {
        for (dir in listOf(rootDir(), dictsDir(), audioDir())) {
            try {
                dir.listFiles()?.forEach { f ->
                    try {
                        if (f.isFile && isStrayKeepPlaceholder(f.name, f.length())) {
                            f.delete()
                        }
                    } catch (e: Exception) {
                        // best effort per file
                    }
                }
            } catch (e: Exception) {
                // best effort per folder
            }
        }
    }

    fun scanFileBackend(): Pair<List<DictFileSet>, List<MddSource>> {
        val dicts = FileDictFileSet.scan(dictsDir())
        val audio = ArrayList<MddSource>()
        val dir = audioDir()
        if (dir.isDirectory) {
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".mdd", true) }
                ?.sortedBy { it.name.lowercase() }
                ?.forEach { f ->
                    audio.add(MddSource(f.name) {
                        com.dannycom888.mydictionary.mdict.FileByteSource(f)
                    })
                }
        }
        return dicts to audio
    }

    fun scanSafBackend(context: Context, treeUri: Uri): Pair<List<DictFileSet>, List<MddSource>> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList<DictFileSet>() to emptyList()
        val (dicts, audio) = SafDictFileSet.scanRoot(context, root)
        return dicts.toList() to audio
    }
}
