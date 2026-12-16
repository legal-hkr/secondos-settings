package sh.hnet.watch.settings.system

import android.Manifest
import android.app.ActivityManager
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.UserHandle

/** A permission group's state for one app, as Android 11's permission page shows it (`AppPermissionViewModel`); [ONCE]: granted "only this time" from a request, until the app goes. */
enum class Grant { ALWAYS, WHILE_IN_USE, ALLOWED, ONCE, ASK, DENIED }

/** A platform permission group: its name (`android.permission-group.LOCATION`), label and icon, as Android declares them. */
data class PermissionGroup(val name: String, val label: String)

/**
 * One app's permission group (SPEC §3.5): its state, the choices its page offers in Android 11's order, and whether the system or a policy fixed it (the page is then inactive). [askFirst]: taking it away should ask (a grant by default, or an app older than Android 6), as Android's page does.
 */
data class AppGroup(val group: String, val grant: Grant, val choices: List<Grant>, val fixed: Boolean, val askFirst: Boolean, val legacy: Boolean, val revocable: Boolean)

/**
 * Runtime permissions as Android 11's PermissionController handles them (LOGIKA-3 §4), for Settings' own pages: the same groups, choices and writes, from its source (`permission/utils/Utils.java`, `ui/model/AppPermissionViewModel.kt`, `utils/KotlinUtils.kt`). Settings is the system uid, so every call passes; nothing here may ever claim `android.intent.action.MANAGE_PERMISSIONS` (Android allows exactly one permission manager). Call off the main thread.
 */
class PermissionControl(private val context: Context) {
    private val packages: PackageManager get() = context.packageManager
    private val ops = context.getSystemService(AppOpsManager::class.java)
    private val activities = context.getSystemService(ActivityManager::class.java)
    private val user: UserHandle get() = context.user

    /** The platform groups (labels and icons from Android's own declarations), in [GROUPS]' order. */
    fun groups(): List<PermissionGroup> = GROUPS.mapNotNull { name ->
        val info = try {
            packages.getPermissionGroupInfo(name, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return@mapNotNull null
        }
        PermissionGroup(name, info.loadLabel(packages).toString())
    }

    fun groupIcon(group: String): Drawable? = try {
        packages.getPermissionGroupInfo(group, 0).loadIcon(packages)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    /** The platform groups [packageName] asks for, with their state; empty for an unknown app. */
    fun appGroups(packageName: String): List<AppGroup> {
        val info = packageInfo(packageName) ?: return emptyList()
        return GROUPS.mapNotNull { appGroup(info, it) }
    }

    /** [packageName]'s state of [group], or null when it doesn't ask for it. */
    fun appGroup(packageName: String, group: String): AppGroup? = packageInfo(packageName)?.let { appGroup(it, group) }

    /** Whether [packageName] asks for any permission of [group] (it then appears under it). */
    fun requests(packageName: String, group: String): Boolean = packageInfo(packageName)?.let { requested(it, group).isNotEmpty() } == true

    /**
     * Sets [packageName]'s [group] to [grant], writing what Android 11's page writes (`KotlinUtils.grantForegroundRuntimePermissions`, `revokeForegroundRuntimePermissions` and their background twins): the permissions, their app ops, and the flags – a user's choice is `USER_SET`; "Ask every time" is a revoke marked `ONE_TIME` without `USER_SET`; none is `USER_FIXED`, so the app may ask again. An app older than Android 6 keeps its permissions granted and is switched by `REVOKED_COMPAT` and the app op, then stopped.
     */
    fun set(packageName: String, group: String, grant: Grant) {
        val info = packageInfo(packageName) ?: return
        val current = appGroup(info, group) ?: return
        if (current.fixed) return
        val permissions = requested(info, group)
        val foreground = permissions.filter { it != BACKGROUND_LOCATION }
        val background = permissions.filter { it == BACKGROUND_LOCATION }
        val uid = info.applicationInfo.uid
        when (grant) {
            Grant.ALLOWED, Grant.WHILE_IN_USE -> {
                foreground.forEach { grantPermission(info, it, backgroundGranted = false) }
                background.forEach { revokePermission(info, it, oneTime = false) }
            }
            Grant.ALWAYS -> {
                background.forEach { grantPermission(info, it, backgroundGranted = true) }
                foreground.forEach { grantPermission(info, it, backgroundGranted = true) }
            }
            // Already granted for this time; choosing it again changes nothing
            Grant.ONCE -> Unit
            Grant.ASK, Grant.DENIED -> (background + foreground).forEach { revokePermission(info, it, oneTime = grant == Grant.ASK) }
        }
        if (current.legacy) activities.killUid(uid, "Permission related app op changed")
    }

    /**
     * Whether Android may take the app's permissions away after months unused (Android 11's auto-revoke, the app op `OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED`, as `AppPermissionGroupsViewModel`): ignored means exempt; for apps made for Android 10 or older it applies only when allowed.
     */
    fun autoRevoke(packageName: String): Boolean {
        val info = packageInfo(packageName) ?: return false
        val mode = ops.unsafeCheckOpRaw(AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED, info.applicationInfo.uid, packageName)
        return if (info.applicationInfo.targetSdkVersion > Build.VERSION_CODES.Q) mode != AppOpsManager.MODE_IGNORED else mode == AppOpsManager.MODE_ALLOWED
    }

    fun setAutoRevoke(packageName: String, on: Boolean) {
        val info = packageInfo(packageName) ?: return
        ops.setUidMode(AppOpsManager.OPSTR_AUTO_REVOKE_PERMISSIONS_IF_UNUSED, info.applicationInfo.uid, if (on) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_IGNORED)
    }

    /** Apps (of [packageNames]) allowed something in [group]. */
    fun allowedCount(group: String, packageNames: List<String>): Int = packageNames.count { name ->
        appGroup(name, group)?.grant.let { it != null && it != Grant.ASK && it != Grant.DENIED }
    }

    private fun appGroup(info: PackageInfo, group: String): AppGroup? {
        val permissions = requested(info, group)
        if (permissions.isEmpty()) return null
        val legacy = info.applicationInfo.targetSdkVersion < Build.VERSION_CODES.M
        val foreground = permissions.filter { it != BACKGROUND_LOCATION }
        if (foreground.isEmpty()) return null
        val flags = permissions.associateWith { flags(it, info.packageName) }
        val fgGranted = foreground.any { granted(info, it, flags.getValue(it)) }
        val bgGranted = permissions.contains(BACKGROUND_LOCATION) && granted(info, BACKGROUND_LOCATION, flags.getValue(BACKGROUND_LOCATION))
        val oneTime = foreground.any { flags.getValue(it) and PackageManager.FLAG_PERMISSION_ONE_TIME != 0 }
        val foregroundGroup = group == LOCATION || group == CAMERA || group == MICROPHONE
        val ask = !legacy && group in ONE_TIME_GROUPS
        // A one-time grant shows as Android's checked "only this time" (`ASK_ONCE`), from which any other choice can be made
        val once = fgGranted && oneTime && ask
        val choices = buildList {
            if (group == LOCATION && permissions.contains(BACKGROUND_LOCATION)) add(Grant.ALWAYS)
            add(if (foregroundGroup) Grant.WHILE_IN_USE else Grant.ALLOWED)
            if (once) add(Grant.ONCE)
            if (ask) add(Grant.ASK)
            add(Grant.DENIED)
        }
        val grant = when {
            once -> Grant.ONCE
            bgGranted && fgGranted && Grant.ALWAYS in choices -> Grant.ALWAYS
            fgGranted -> if (foregroundGroup) Grant.WHILE_IN_USE else Grant.ALLOWED
            oneTime && ask -> Grant.ASK
            else -> Grant.DENIED
        }
        val fixedMask = PackageManager.FLAG_PERMISSION_SYSTEM_FIXED or PackageManager.FLAG_PERMISSION_POLICY_FIXED
        val fixed = flags.values.any { it and fixedMask != 0 }
        val askFirst = legacy || flags.values.any { it and PackageManager.FLAG_PERMISSION_GRANTED_BY_DEFAULT != 0 }
        // What auto-revoke may take away (`AutoRevokeStateLiveData`): not granted by default or by a role, not exempt (activity recognition)
        val granter = PackageManager.FLAG_PERMISSION_GRANTED_BY_DEFAULT or PackageManager.FLAG_PERMISSION_GRANTED_BY_ROLE
        val revocable = group != ACTIVITY_RECOGNITION && flags.values.any { it and granter == 0 }
        return AppGroup(group, grant, choices, fixed, askFirst, legacy, revocable)
    }

    /** The app's requested permissions of [group], without hard-restricted ones it isn't exempt from (Android hides those, `LightAppPermGroup`). */
    private fun requested(info: PackageInfo, group: String): List<String> = info.requestedPermissions.orEmpty().filter { permission ->
        PLATFORM_PERMISSIONS[permission] == group && !restricted(permission, info.packageName)
    }

    private fun restricted(permission: String, packageName: String): Boolean {
        val info = try {
            packages.getPermissionInfo(permission, 0)
        } catch (_: PackageManager.NameNotFoundException) {
            return true
        }
        if (info.flags and PermissionInfo.FLAG_HARD_RESTRICTED == 0) return false
        return flags(permission, packageName) and PackageManager.FLAGS_PERMISSION_RESTRICTION_ANY_EXEMPT == 0
    }

    /** Granted as Android 11 counts it: requested and granted, and for an old app not `REVOKED_COMPAT`. */
    private fun granted(info: PackageInfo, permission: String, flags: Int): Boolean =
        packages.checkPermission(permission, info.packageName) == PackageManager.PERMISSION_GRANTED && flags and PackageManager.FLAG_PERMISSION_REVOKED_COMPAT == 0

    private fun grantPermission(info: PackageInfo, permission: String, backgroundGranted: Boolean) {
        val flags = flags(permission, info.packageName)
        if (flags and (PackageManager.FLAG_PERMISSION_SYSTEM_FIXED or PackageManager.FLAG_PERMISSION_POLICY_FIXED) != 0) return
        val legacy = info.applicationInfo.targetSdkVersion < Build.VERSION_CODES.M
        if (legacy) {
            updateFlags(permission, info.packageName, PackageManager.FLAG_PERMISSION_REVOKED_COMPAT, 0)
        } else if (packages.checkPermission(permission, info.packageName) != PackageManager.PERMISSION_GRANTED) {
            packages.grantRuntimePermission(info.packageName, permission, user)
        }
        setOp(info, permission, if (permission == BACKGROUND_LOCATION || backgroundGranted || !hasBackground(permission)) AppOpsManager.MODE_ALLOWED else AppOpsManager.MODE_FOREGROUND)
        if (permission == BACKGROUND_LOCATION) {
            // A granted background permission lets its foreground ones run in the background too
            requested(info, LOCATION).filter { it != BACKGROUND_LOCATION && granted(info, it, flags(it, info.packageName)) }.forEach { setOp(info, it, AppOpsManager.MODE_ALLOWED) }
        }
        updateFlags(
            permission,
            info.packageName,
            PackageManager.FLAG_PERMISSION_REVIEW_REQUIRED or PackageManager.FLAG_PERMISSION_USER_FIXED or PackageManager.FLAG_PERMISSION_ONE_TIME or PackageManager.FLAG_PERMISSION_AUTO_REVOKED or PackageManager.FLAG_PERMISSION_USER_SET,
            PackageManager.FLAG_PERMISSION_USER_SET,
        )
    }

    private fun revokePermission(info: PackageInfo, permission: String, oneTime: Boolean) {
        val flags = flags(permission, info.packageName)
        if (flags and (PackageManager.FLAG_PERMISSION_SYSTEM_FIXED or PackageManager.FLAG_PERMISSION_POLICY_FIXED) != 0) return
        val legacy = info.applicationInfo.targetSdkVersion < Build.VERSION_CODES.M
        if (legacy) {
            updateFlags(permission, info.packageName, PackageManager.FLAG_PERMISSION_REVOKED_COMPAT, PackageManager.FLAG_PERMISSION_REVOKED_COMPAT)
        } else if (packages.checkPermission(permission, info.packageName) == PackageManager.PERMISSION_GRANTED) {
            packages.revokeRuntimePermission(info.packageName, permission, user)
        }
        if (permission == BACKGROUND_LOCATION) {
            // Without the background permission the foreground ones run only in the foreground
            requested(info, LOCATION).filter { it != BACKGROUND_LOCATION && granted(info, it, flags(it, info.packageName)) }.forEach { setOp(info, it, AppOpsManager.MODE_FOREGROUND) }
        } else {
            setOp(info, permission, AppOpsManager.MODE_IGNORED)
        }
        val userSet = if (oneTime) 0 else PackageManager.FLAG_PERMISSION_USER_SET
        val oneTimeFlag = if (oneTime) PackageManager.FLAG_PERMISSION_ONE_TIME else 0
        updateFlags(
            permission,
            info.packageName,
            PackageManager.FLAG_PERMISSION_USER_FIXED or PackageManager.FLAG_PERMISSION_USER_SET or PackageManager.FLAG_PERMISSION_ONE_TIME or PackageManager.FLAG_PERMISSION_AUTO_REVOKED,
            userSet or oneTimeFlag,
        )
    }

    /** The permission's app op to [mode] when it has one and it differs (`KotlinUtils.setOpMode`). */
    private fun setOp(info: PackageInfo, permission: String, mode: Int) {
        val op = AppOpsManager.permissionToOp(permission) ?: return
        val uid = info.applicationInfo.uid
        if (ops.unsafeCheckOpRaw(op, uid, info.packageName) != mode) ops.setUidMode(op, uid, mode)
    }

    private fun hasBackground(permission: String): Boolean = try {
        packages.getPermissionInfo(permission, 0).backgroundPermission != null
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun flags(permission: String, packageName: String): Int = packages.getPermissionFlags(permission, packageName, user)

    private fun updateFlags(permission: String, packageName: String, mask: Int, values: Int) {
        packages.updatePermissionFlags(permission, packageName, mask, values, user)
    }

    private fun packageInfo(packageName: String): PackageInfo? = try {
        packages.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }

    companion object {
        const val LOCATION = "android.permission-group.LOCATION"
        const val CAMERA = "android.permission-group.CAMERA"
        const val MICROPHONE = "android.permission-group.MICROPHONE"
        private const val ACTIVITY_RECOGNITION = "android.permission-group.ACTIVITY_RECOGNITION"
        private const val BACKGROUND_LOCATION = Manifest.permission.ACCESS_BACKGROUND_LOCATION

        /** Groups whose page offers "Ask every time" (`Utils.ONE_TIME_PERMISSION_GROUPS`). */
        private val ONE_TIME_GROUPS = setOf(LOCATION, CAMERA, MICROPHONE)

        /**
         * Android 11 declares its runtime permissions in group UNDEFINED and groups them in PermissionController's own table (`Utils.PLATFORM_PERMISSIONS`), which no API exposes: the same table, in the same order.
         */
        // PROCESS_OUTGOING_CALLS is deprecated but still a runtime permission apps may hold on Android 11: its group must be known
        @Suppress("DEPRECATION")
        val PLATFORM_PERMISSIONS: Map<String, String> = linkedMapOf(
            Manifest.permission.READ_CONTACTS to "android.permission-group.CONTACTS",
            Manifest.permission.WRITE_CONTACTS to "android.permission-group.CONTACTS",
            Manifest.permission.GET_ACCOUNTS to "android.permission-group.CONTACTS",
            Manifest.permission.READ_CALENDAR to "android.permission-group.CALENDAR",
            Manifest.permission.WRITE_CALENDAR to "android.permission-group.CALENDAR",
            Manifest.permission.SEND_SMS to "android.permission-group.SMS",
            Manifest.permission.RECEIVE_SMS to "android.permission-group.SMS",
            Manifest.permission.READ_SMS to "android.permission-group.SMS",
            Manifest.permission.RECEIVE_MMS to "android.permission-group.SMS",
            Manifest.permission.RECEIVE_WAP_PUSH to "android.permission-group.SMS",
            Manifest.permission.READ_CELL_BROADCASTS to "android.permission-group.SMS",
            Manifest.permission.READ_EXTERNAL_STORAGE to "android.permission-group.STORAGE",
            Manifest.permission.WRITE_EXTERNAL_STORAGE to "android.permission-group.STORAGE",
            Manifest.permission.ACCESS_MEDIA_LOCATION to "android.permission-group.STORAGE",
            Manifest.permission.ACCESS_FINE_LOCATION to LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION to LOCATION,
            Manifest.permission.ACCESS_BACKGROUND_LOCATION to LOCATION,
            Manifest.permission.READ_CALL_LOG to "android.permission-group.CALL_LOG",
            Manifest.permission.WRITE_CALL_LOG to "android.permission-group.CALL_LOG",
            Manifest.permission.PROCESS_OUTGOING_CALLS to "android.permission-group.CALL_LOG",
            Manifest.permission.READ_PHONE_STATE to "android.permission-group.PHONE",
            Manifest.permission.READ_PHONE_NUMBERS to "android.permission-group.PHONE",
            Manifest.permission.CALL_PHONE to "android.permission-group.PHONE",
            Manifest.permission.ADD_VOICEMAIL to "android.permission-group.PHONE",
            Manifest.permission.USE_SIP to "android.permission-group.PHONE",
            Manifest.permission.ANSWER_PHONE_CALLS to "android.permission-group.PHONE",
            Manifest.permission.ACCEPT_HANDOVER to "android.permission-group.PHONE",
            Manifest.permission.RECORD_AUDIO to MICROPHONE,
            Manifest.permission.ACTIVITY_RECOGNITION to ACTIVITY_RECOGNITION,
            Manifest.permission.CAMERA to CAMERA,
            Manifest.permission.BODY_SENSORS to "android.permission-group.SENSORS",
        )

        /** The groups in the table's order. */
        val GROUPS: List<String> = PLATFORM_PERMISSIONS.values.distinct()
    }
}
