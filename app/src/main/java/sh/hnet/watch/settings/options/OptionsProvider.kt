package sh.hnet.watch.settings.options

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import sh.hnet.watch.settings.SettingsApplication

/** The watch's options for the bridge ([OptionsContract]): what [WatchOptions] reads and writes, as bundles. */
class OptionsProvider : ContentProvider() {
    private val options by lazy { WatchOptions(context!!.applicationContext as SettingsApplication) }

    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        OptionsContract.METHOD_GET -> Bundle().apply {
            putParcelableArrayList(OptionsContract.EXTRA_OPTIONS, options.all().mapTo(ArrayList()) { option ->
                Bundle().apply {
                    putString(OptionsContract.KEY, option.key)
                    option.bool?.let { putBoolean(OptionsContract.BOOL, it) }
                    option.number?.let { putLong(OptionsContract.NUMBER, it) }
                    option.string?.let { putString(OptionsContract.STRING, it) }
                    if (option.numbers.isNotEmpty()) putLongArray(OptionsContract.NUMBERS, option.numbers.toLongArray())
                    if (option.strings.isNotEmpty()) putStringArray(OptionsContract.STRINGS, option.strings.toTypedArray())
                    if (!option.writable) putBoolean(OptionsContract.WRITABLE, false)
                    if (!option.available) putBoolean(OptionsContract.AVAILABLE, false)
                }
            })
        }
        OptionsContract.METHOD_SET -> {
            if (arg != null && extras != null) {
                val set = options.set(
                    arg,
                    bool = if (extras.containsKey(OptionsContract.BOOL)) extras.getBoolean(OptionsContract.BOOL) else null,
                    number = if (extras.containsKey(OptionsContract.NUMBER)) extras.getLong(OptionsContract.NUMBER) else null,
                    string = extras.getString(OptionsContract.STRING),
                )
                if (!set) options.refused(arg)
            }
            Bundle()
        }
        OptionsContract.METHOD_WATCH -> Bundle().apply {
            putParcelableArrayList(OptionsContract.EXTRA_URIS, ArrayList(options.uris))
            putStringArrayList(OptionsContract.EXTRA_ACTIONS, ArrayList(options.actions))
        }
        else -> null
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
