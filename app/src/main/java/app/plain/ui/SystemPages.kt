package app.plain.ui

import android.os.Build
import android.provider.Settings
import app.plain.R

/** Android's own settings screens, one search away. Not every phone has every one. */
enum class SystemPage(val label: Int, val words: Int, val action: String) {
    Internet(R.string.sys_internet, R.string.sys_internet_words, if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS),
    Bluetooth(R.string.sys_bluetooth, R.string.sys_bluetooth_words, Settings.ACTION_BLUETOOTH_SETTINGS),
    Sound(R.string.sys_sound, R.string.sys_sound_words, Settings.ACTION_SOUND_SETTINGS),
    Volume(R.string.sys_volume, R.string.sys_volume_words, if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_VOLUME else Settings.ACTION_SOUND_SETTINGS),
    Display(R.string.sys_display, R.string.sys_display_words, Settings.ACTION_DISPLAY_SETTINGS),
    Notifications(R.string.sys_notifications, R.string.sys_notifications_words, "android.settings.NOTIFICATION_SETTINGS"),
    Disturb(R.string.sys_dnd, R.string.sys_dnd_words, "android.settings.ZEN_MODE_SETTINGS"),
    Battery(R.string.sys_battery, R.string.sys_battery_words, "android.intent.action.POWER_USAGE_SUMMARY"),
    Apps(R.string.sys_apps, R.string.sys_apps_words, Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS),
    Defaults(R.string.sys_defaults, R.string.sys_defaults_words, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
    Privacy(R.string.sys_privacy, R.string.sys_privacy_words, "android.settings.PRIVACY_SETTINGS"),
    Location(R.string.sys_location, R.string.sys_location_words, Settings.ACTION_LOCATION_SOURCE_SETTINGS),
    Security(R.string.sys_security, R.string.sys_security_words, Settings.ACTION_SECURITY_SETTINGS),
    Storage(R.string.sys_storage, R.string.sys_storage_words, Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
    Airplane(R.string.sys_airplane, R.string.sys_airplane_words, Settings.ACTION_AIRPLANE_MODE_SETTINGS),
    Language(R.string.sys_language, R.string.sys_language_words, Settings.ACTION_LOCALE_SETTINGS),
    Keyboard(R.string.sys_keyboard, R.string.sys_keyboard_words, Settings.ACTION_INPUT_METHOD_SETTINGS),
    Date(R.string.sys_date, R.string.sys_date_words, Settings.ACTION_DATE_SETTINGS),
    All(R.string.sys_all, R.string.sys_all_words, Settings.ACTION_SETTINGS),
}
