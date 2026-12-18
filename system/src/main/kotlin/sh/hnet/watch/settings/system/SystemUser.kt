package sh.hnet.watch.settings.system

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle

/*
 * Settings runs as the system uid, as AOSP's Settings (owner, 16 Dec 2026). From the system process a context's plain
 * `startActivity`, `sendBroadcast`, `startService` and `bindService` log "Calling a method in the system process without
 * a qualified user" (`ContextImpl.warnIfCallingFromSystemProcess`), so Settings names the user, as AOSP's Settings do.
 * An activity's own `startActivity` doesn't go through that check and needs none.
 */

/** Starts an activity for the user on the watch (`startActivityAsUser`, hidden). */
fun Context.startActivityForUser(intent: Intent, options: Bundle? = null) {
    startActivityAsUser(intent, options, UserHandle.CURRENT)
}

/** Sends a broadcast to every user's apps, as the system's own time broadcasts. */
fun Context.sendBroadcastToAll(intent: Intent) {
    sendBroadcastAsUser(intent, UserHandle.ALL)
}
