package sh.hnet.watch.settings.system

import android.os.RemoteException
import android.util.Log

private const val TAG = "SecondOSSettings"

/** Logs a platform call that failed in a way the caller only reports as "not done". */
internal fun logFailure(what: String, e: Throwable) {
    Log.e(TAG, "$what failed", e)
}

/** A call to a system service's binder: a dead or failing service is logged and gives null (the setting stays as it is). */
internal inline fun <T> remote(what: String, call: () -> T): T? = try {
    call()
} catch (e: RemoteException) {
    logFailure(what, e)
    null
}
