# Store listing

Images and texts for the Google Play listing, in Play's locale codes.

```
store/
  play/
    icon-512.png                 hi-res icon (the app icon, 512 × 512)
    de-DE/ en-US/
      title.txt                  ≤ 30 characters
      short_description.txt      ≤ 80
      full_description.txt       ≤ 4000
      feature-graphic.png        1024 × 500
      phone/01.png … 06.png      1080 × 1920 screenshots
  screens/de, screens/en         raw emulator screenshots the images are made from
  render.py                      turns screens/ into play/
  fonts/RobotoFlex-Regular.ttf   the app's Roboto (from the Android system image; SIL Open Font
                                 License 1.1, notice in the font's metadata)
```

The file names follow fastlane `supply`, should the listing ever be uploaded
from CI; for now they go into the Play Console by hand
(Grow users › Store presence › Main store listing).

## Making new images

1. Take the screenshots on the Android emulator (1080 × 2400), app language
   set in the app's settings, with a clean status bar:

   ```bash
   adb shell settings put global sysui_demo_allowed 1
   adb shell am broadcast -a com.android.systemui.demo -e command enter
   adb shell am broadcast -a com.android.systemui.demo -e command clock -e hhmm 1215
   adb shell am broadcast -a com.android.systemui.demo -e command notifications -e visible false
   adb exec-out screencap -p > store/screens/de/feed.png
   ```

   Names: `feed`, `photo`, `detail`, `vegan`, `dark`, `favorites`
   (see `SHOTS` in `render.py`, which also holds the headlines).
   Take the feed while the Mensa is open, so the status line says "Open".
   Leave the status bar in: `render.py` moves the clock and icons in from the
   edges so the phone frame's rounded corners don't cut them off.

2. Render (needs Google Chrome and Pillow):

   ```bash
   python3 store/render.py
   ```
