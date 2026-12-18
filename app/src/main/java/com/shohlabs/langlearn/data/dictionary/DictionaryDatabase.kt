package com.shohlabs.langlearn.data.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import java.io.File

/**
 * Opens the read-only dictionary that ships in `assets/dictionary.sqlite`.
 *
 * On first launch (and after every app update) the asset is copied into internal storage,
 * because SQLite cannot open files directly from the APK. User data never lives here,
 * so the file can be replaced wholesale on every update.
 */
internal sealed interface StagedDictionaryWitness {
    val database: SQLiteDatabase
    val sha256: String
}

class DictionaryDatabase private constructor(
    private val context: Context,
    internal val stagedWitness: StagedDictionaryWitness?,
) {
    constructor(context: Context) : this(context, null)

    @Volatile private var database: SQLiteDatabase? = null

    /** Must be called off the main thread (copies a file on first use). */
    fun get(): SQLiteDatabase =
        stagedWitness?.database ?: database ?: synchronized(this) {
            database ?: open().also { database = it }
        }

    private fun open(): SQLiteDatabase {
        val target = context.getDatabasePath(FILE_NAME)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val installStamp = packageUpdateTime()
        if (!target.exists() || prefs.getLong(KEY_STAMP, -1L) != installStamp) {
            copyAsset(target)
            prefs.edit().putLong(KEY_STAMP, installStamp).apply()
        }
        return SQLiteDatabase.openDatabase(
            target.path,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        )
    }

    private fun copyAsset(target: File) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$FILE_NAME.tmp")
        val backup = File(target.parentFile, "$FILE_NAME.bak")
        context.assets.open(FILE_NAME).use { input ->
            tmp.outputStream().use { output -> input.copyTo(output) }
        }
        if (target.exists()) {
            backup.delete()
            if (!target.renameTo(backup)) {
                // If the old file cannot be moved aside, keep it until the new copy is verified.
                if (!tmp.renameTo(target)) {
                    target.delete()
                    check(tmp.renameTo(target)) { "Could not install $FILE_NAME" }
                }
                backup.delete()
                return
            }
            if (!tmp.renameTo(target)) {
                backup.renameTo(target)
                check(false) { "Could not install $FILE_NAME" }
            }
            backup.delete()
        } else {
            check(tmp.renameTo(target)) { "Could not install $FILE_NAME" }
        }
    }

    private fun packageUpdateTime(): Long {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        return info.lastUpdateTime
    }

    companion object {
        private const val FILE_NAME = "dictionary.sqlite"
        private const val PREFS = "dictionary_db"
        private const val KEY_STAMP = "installed_for_update_time"

        internal fun forStagedWitness(context: Context, witness: StagedDictionaryWitness): DictionaryDatabase {
            check(com.shohlabs.langlearn.BuildConfig.DEBUG)
            return DictionaryDatabase(context, witness)
        }
    }
}
