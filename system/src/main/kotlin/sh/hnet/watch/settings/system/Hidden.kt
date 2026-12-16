package sh.hnet.watch.settings.system

import android.util.Log

private const val TAG = "SecondOSSettings"

/**
 * Calls a hidden platform method (not even in Android 11's system SDK) by reflection: the few LOGIKA §1 lists, each in one place. Settings is signed with the platform key, which exempts it from the hidden API restrictions, and holds the permissions these calls need. A failure is logged and gives null: the setting stays as it is.
 */
internal fun callHidden(target: Any, name: String, types: Array<Class<*>>, vararg args: Any?): Any? =
    try {
        target.javaClass.getMethod(name, *types).invoke(target, *args)
    } catch (e: ReflectiveOperationException) {
        Log.e(TAG, "Hidden API failed: ${target.javaClass.simpleName}.$name", e)
        null
    }

/** A static hidden method of [className]. */
internal fun callHiddenStatic(className: String, name: String, types: Array<Class<*>>, vararg args: Any?): Any? =
    try {
        Class.forName(className).getMethod(name, *types).invoke(null, *args)
    } catch (e: ReflectiveOperationException) {
        Log.e(TAG, "Hidden API failed: $className.$name", e)
        null
    }

internal val INT: Class<*> = Int::class.javaPrimitiveType!!
internal val LONG: Class<*> = Long::class.javaPrimitiveType!!
internal val BOOLEAN: Class<*> = Boolean::class.javaPrimitiveType!!

/** Logs a platform call that failed in a way the caller only reports as "not done". */
internal fun logFailure(what: String, e: Throwable) {
    Log.e(TAG, "$what failed", e)
}
