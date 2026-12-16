# The app's R8 rules (as the family's). The libraries (kotlinx.serialization) bring their own.

# :system calls Android 11's system and hidden API, compiled against the framework's headers (LOGIKA-1 §1, LOGIKA-2 §1,
# owner's D16): classes that the public android.jar R8 sees doesn't have. They exist on the watch; nothing here is to be
# shrunk against them. None of them is implemented in this app (an implementation would need keeping by name, below).
-dontwarn android.debug.AdbManager
-dontwarn android.debug.IAdbManager
-dontwarn android.debug.IAdbManager$Stub
-dontwarn android.debug.PairDevice
-dontwarn android.net.wifi.WifiConfiguration$NetworkSelectionStatus
-dontwarn android.net.wifi.WifiManager$ActionListener
-dontwarn android.os.SystemProperties
-dontwarn android.os.ServiceManager
-dontwarn android.os.BatteryStats
-dontwarn android.os.BatteryStats$HistoryItem
-dontwarn android.app.INotificationManager
-dontwarn android.app.INotificationManager$Stub
-dontwarn android.content.pm.ParceledListSlice
-dontwarn android.service.notification.ZenModeConfig
-dontwarn android.service.notification.ZenModeConfig$ScheduleInfo
-dontwarn android.service.notification.ScheduleCalendar
-dontwarn com.android.internal.app.IBatteryStats
-dontwarn com.android.internal.app.IBatteryStats$Stub
-dontwarn com.android.internal.app.LocalePicker
-dontwarn com.android.internal.os.BatterySipper
-dontwarn com.android.internal.os.BatterySipper$DrainType
-dontwarn com.android.internal.os.BatteryStatsHelper

# Settings implements WifiManager.ActionListener (system API) in :system's WifiActionListener: R8 doesn't know the
# interface, so it took the methods for unused and dropped them – Wi-Fi's first answer crashed the app (AbstractMethodError,
# owner's test). Kept by name: a rule on the unknown interface doesn't match.
-keep class sh.hnet.watch.settings.system.WifiActionListener {
    public void onSuccess();
    public void onFailure(int);
}

# Enum values are stored by name: keep the names as written.
-keepclassmembers enum sh.hnet.** {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# The licenses' JSON (AboutLibraries' format) read with kotlinx.serialization: its generated serializers are kept by the library's rules.

# Stack traces stay readable enough to report
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
