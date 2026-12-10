package com.dpis.module.root

import android.database.sqlite.SQLiteDatabase
import android.os.Process
import androidx.annotation.Keep
import kotlin.system.exitProcess

/** Read-only app_process entry for LSPosed's user-qualified scope. */
@Keep
internal object LsposedScopeReader {
    const val DATABASE = "/data/adb/lspd/config/modules_config.db"
    const val PACKAGE_PREFIX = "DPIS_SCOPE:"

    @JvmStatic
    fun main(args: Array<String>) {
        check(Process.myUid() == 0)
        val (module, user) = args
        val userId = user.toInt().also { require(it >= 0) }
        try {
            SQLiteDatabase.openDatabase(DATABASE, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS).use { db ->
                db.rawQuery(
                    """
                        SELECT scope.app_pkg_name
                        FROM scope JOIN modules ON scope.mid = modules.mid
                        WHERE modules.module_pkg_name = ? AND modules.enabled = 1 AND scope.user_id = ?
                        ORDER BY scope.app_pkg_name
                    """.trimIndent(),
                    arrayOf(module, userId.toString()),
                ).use { cursor ->
                    while (cursor.moveToNext()) println(PACKAGE_PREFIX + cursor.getString(0))
                }
            }
        } catch (e: Exception) {
            System.err.println(e.localizedMessage ?: e.javaClass.simpleName)
            exitProcess(1)
        }
    }
}
