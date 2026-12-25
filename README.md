# Glass Lock 7.0 (LSPosed module + settings app)

Liquid-glass PIN keypad for the lockscreen (scope: System UI).

* Keys use the OneGlass lens shader on the lockscreen wallpaper.
* Drag a key and it stretches toward your finger.
* Rows: dots on top, keys 1-9, [OK] 0, then SOS (left) and Отменить / Удалить (right).
* OK is hidden automatically for 6-digit PINs.
* Open the "Glass Lock" app to edit the glass, keys, dots and texts with a live preview.
  The keypad loads the settings every time it opens.

## Build
Android Studio, or GitHub Actions (.github/workflows/build.yml) -> artifact GlassLock-apk.
Enable the module in LSPosed (scope: System UI), reboot.

## If something does not change
LSPosed -> Logs -> Modules, search `GlassLock`, and send me the lines.

## Credits
The lens shader and its look values come from OneGlass 8.93 (personal use only; ask its author
before redistributing).
