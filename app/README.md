# Glass Lock (LSPosed module)

Liquid-glass PIN keypad for the lockscreen (SystemUI scope only).

## Build (no Android Studio needed)
1. Create a GitHub repo, upload everything in this folder.
2. Actions tab -> "build" -> Run workflow -> download the `GlassLock-apk` artifact.
3. Install the APK, LSPosed -> Modules -> enable "Glass Lock" -> scope: System UI -> reboot.

## If the keypad does not change
Open LSPosed -> Logs -> Modules and search for `GlassLock`. The module prints the whole
keypad view tree. Send me that log and I'll adjust the class names.
