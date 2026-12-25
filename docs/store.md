# Texts for Google Play

Drafts. Nothing here has been submitted.

## Listing (English)

**Short description (80 characters at most):** Your apps as words, time limits that work, notifications when you want them.

**Full description:**

Plain is a home screen without icons, badges or feeds. Your apps are words, and a few of them can share a folder. The rest is up to you.

HOW LONG?
Choose the apps that eat your time. Plain asks how long before they open, and tells you when time is up. Leaving is always the big button. You can also give an app a number of minutes a day.

MODES
Work, Evening, Sleep, or your own. A mode shows other apps on home, closes the ones you choose, and can hold notifications until it ends. Start one by hand, from Quick Settings, or on a schedule.

QUIET DELIVERIES
Let notifications wait and arrive together, a few times a day. Calls, alarms, navigation and sign-in codes always get through.

YOURS
One calm look, with gestures you can set yourself. No ads, no account, and no internet permission: nothing can leave your phone.

Plain uses the AccessibilityService API to notice which app is open, so it can ask how long, enforce the limits you set, count time per app, and lock the screen with a double tap. It cannot read what is on your screen. Both this and notification access are optional.

## Ficha (español)

**Descripción breve:** Tus apps en palabras, límites de tiempo y notificaciones cuando tú quieras.

## Accessibility declaration

- **Is it an accessibility tool?** No.
- **What it is used for:** app functionality. Detects which app is in front, to show the time prompt the user asked for, enforce limits the user set, and count time on the device; performs the "lock screen", "recents", "notifications" and "quick settings" actions on a user gesture.
- **What it does not do:** it declares `canRetrieveWindowContent="false"`, performs no taps or typing, and does not get in the way of uninstalling or switching it off.
- **Video to record:** Settings > Permissions > Accessibility access; the full text on the consent page; "Not now"; then "Open accessibility settings", switching it on, and the prompt appearing over an app.

## Data safety form

No data collected. No data shared. The app has no internet permission.
