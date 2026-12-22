package com.shohlabs.langlearn.data.dictionary

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.Looper
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

internal data class DictionaryPackageFileStamp(
    val path: String,
    val device: Long,
    val inode: Long,
    val size: Long,
    val modified: Long,
    val changed: Long,
    val modifiedMillis: Long,
)

/** Only an actual ENOENT proves no sidecar. Even dangling symlinks are present. */
internal fun dictionaryPackageNoSidecars(path: String): Boolean {
    for (suffix in listOf("-wal", "-shm", "-journal")) {
        try {
            Os.lstat(path + suffix)
            return false
        } catch (failure: ErrnoException) {
            if (failure.errno != OsConstants.ENOENT) return false
        } catch (_: Exception) {
            return false
        }
    }
    return true
}

internal fun dictionaryPackageFileStamp(file: File): DictionaryPackageFileStamp? = try {
    val openedPath = file.absolutePath
    val canonical = file.canonicalPath
    val openedStat = Os.lstat(openedPath)
    val canonicalStat = Os.lstat(canonical)
    if (!OsConstants.S_ISREG(openedStat.st_mode) || !OsConstants.S_ISREG(canonicalStat.st_mode) ||
        openedStat.st_dev != canonicalStat.st_dev || openedStat.st_ino != canonicalStat.st_ino ||
        canonicalStat.st_size <= 0L || canonicalStat.st_ino <= 0L ||
        !dictionaryPackageNoSidecars(canonical) ||
        (openedPath != canonical && !dictionaryPackageNoSidecars(openedPath))
    ) null else DictionaryPackageFileStamp(
        canonical, canonicalStat.st_dev, canonicalStat.st_ino, canonicalStat.st_size,
        canonicalStat.st_mtime, canonicalStat.st_ctime, file.lastModified(),
    )
} catch (_: Exception) {
    null
}

private fun dictionaryHashAllowedOnThisThread(): Boolean {
    val main = Looper.getMainLooper() ?: return false
    return main.thread !== Thread.currentThread()
}

/** Stream one actual package once; caller owns the input and closes it. */
internal fun dictionaryPackageSha256(input: InputStream): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val size = input.read(buffer)
        if (size < 0) break
        if (size > 0) {
            digest.update(buffer, 0, size)
        } else {
            val one = input.read()
            if (one < 0) break
            digest.update(one.toByte())
        }
    }
    return dictionaryHex(digest.digest())
}

/**
 * Opens the read-only dictionary that ships in `assets/dictionary.sqlite`.
 *
 * On first launch (and after every app update) the asset is copied into internal storage,
 * because SQLite cannot open files directly from the APK. User data never lives here,
 * so the file can be replaced wholesale on every update.
 */
class DictionaryDatabase(private val context: Context) {

    internal class PackagePin internal constructor(
        val packageSha256: String,
        internal val database: SQLiteDatabase,
    )

    private class Loaded(
        val database: SQLiteDatabase,
        val target: File,
        val stamp: DictionaryPackageFileStamp?,
        val copiedAssetSha256: String?,
    ) {
        // Only the process-wide loader monitor accesses these two fields.
        var proofAttempted = false
        var pin: PackagePin? = null
    }

    @Volatile private var loaded: Loaded? = null

    /** Must be called off the main thread (copies a file on first use). */
    fun get(): SQLiteDatabase =
        loaded?.database ?: synchronized(LOADER_FENCE) {
            loaded?.database ?: open().also { loaded = it }.database
        }

    private fun fileStillPinned(state: Loaded): Boolean = try {
        val stamp = state.stamp
        stamp != null && state.database.isOpen && state.database.isReadOnly &&
            File(state.database.path).canonicalPath == stamp.path && dictionaryPackageFileStamp(state.target) == stamp
    } catch (_: Exception) {
        false
    }

    /**
     * Background-only, lazy proof of the exact cached read-only file, not the
     * builder's weak metadata version. Hash actual bytes once and compare to the
     * APK asset (captured during initial copy when possible). No proof on races,
     * mutable sidecars, unavailable bytes, or replacement. Ordinary dictionary
     * opens/searches do not depend on a successful proof.
     */
    internal fun immutablePackagePin(): PackagePin? {
        // An injected dispatcher or direct caller may be main despite the API
        // contract. Do not acquire the loader fence, open, copy or hash here.
        if (!dictionaryHashAllowedOnThisThread()) return null
        return synchronized(LOADER_FENCE) {
            val state = try {
                loaded ?: open().also { loaded = it }
            } catch (_: Exception) {
                return@synchronized null
            }
            if (state.proofAttempted) {
                if (state.pin != null && !fileStillPinned(state)) state.pin = null
                // Observed replacement is terminal for this loaded generation; no ABA.
                return@synchronized state.pin
            }
            state.proofAttempted = true
            if (!fileStillPinned(state)) return@synchronized null
            try {
                val assetSha = state.copiedAssetSha256 ?: context.assets.open(FILE_NAME).use(::dictionaryPackageSha256)
                val actualSha = state.target.inputStream().buffered().use(::dictionaryPackageSha256)
                if (assetSha != actualSha || !fileStillPinned(state)) return@synchronized null
                PackagePin(actualSha, state.database).also { state.pin = it }
            } catch (_: Exception) {
                null
            }
        }
    }

    /** Background-only metadata/handle check, never a repeated byte hash. */
    internal fun isCurrentPackagePin(expected: PackagePin): Boolean {
        if (!dictionaryHashAllowedOnThisThread()) return false
        return synchronized(LOADER_FENCE) {
            val state = loaded ?: return@synchronized false
            if (state.pin !== expected || state.database !== expected.database) return@synchronized false
            if (!fileStillPinned(state)) {
                state.pin = null
                return@synchronized false
            }
            true
        }
    }

    private fun open(): Loaded {
        val target = context.getDatabasePath(FILE_NAME)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val installStamp = packageUpdateTime()
        var copiedAssetSha: String? = null
        if (!target.exists() || prefs.getLong(KEY_STAMP, -1L) != installStamp) {
            copiedAssetSha = copyAsset(target)
            prefs.edit().putLong(KEY_STAMP, installStamp).apply()
        }
        val before = dictionaryPackageFileStamp(target)
        val database = SQLiteDatabase.openDatabase(
            target.path,
            null,
            SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
        )
        // The app owns this private pathname. Its process-wide loader fence
        // covers copying/opening; the DB handle remains cached and READONLY.
        val provenStamp = before?.takeIf { dictionaryPackageFileStamp(target) == it }
        return Loaded(database, target, provenStamp, copiedAssetSha)
    }

    private fun copyAsset(target: File): String? {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "$FILE_NAME.tmp")
        val backup = File(target.parentFile, "$FILE_NAME.bak")
        // A legacy main-thread get still copies as before; do not add digest
        // work on that thread. The first background qualification hashes later.
        val digest = if (!dictionaryHashAllowedOnThisThread()) null else try {
            MessageDigest.getInstance("SHA-256")
        } catch (_: Exception) {
            null
        }
        context.assets.open(FILE_NAME).use { input ->
            tmp.outputStream().use { output ->
                if (digest == null) input.copyTo(output)
                else DigestInputStream(input, digest).copyTo(output)
            }
        }
        val assetSha = digest?.digest()?.let(::dictionaryHex)
        if (target.exists()) {
            backup.delete()
            if (!target.renameTo(backup)) {
                // If the old file cannot be moved aside, keep it until the new copy is verified.
                if (!tmp.renameTo(target)) {
                    target.delete()
                    check(tmp.renameTo(target)) { "Could not install $FILE_NAME" }
                }
                backup.delete()
                return assetSha
            }
            if (!tmp.renameTo(target)) {
                backup.renameTo(target)
                check(false) { "Could not install $FILE_NAME" }
            }
            backup.delete()
        } else {
            check(tmp.renameTo(target)) { "Could not install $FILE_NAME" }
        }
        return assetSha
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

    private companion object {
        val LOADER_FENCE = Any()
        const val FILE_NAME = "dictionary.sqlite"
        const val PREFS = "dictionary_db"
        const val KEY_STAMP = "installed_for_update_time"
    }
}
