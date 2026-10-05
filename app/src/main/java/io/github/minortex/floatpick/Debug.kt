package io.github.minortex.floatpick

import android.util.Log

/**
 * Debug-only logging.
 *
 * [BuildConfig.DEBUG] is a compile-time constant, so release builds fold these
 * calls to a no-op and never emit the log lines.
 */
object Debug {
    fun d(tag: String, msg: String): Int =
        if (BuildConfig.DEBUG) Log.d(tag, msg) else 0
}
