# Store listing

Images and texts for the Google Play and App Store listings, in the stores'
locale codes.

```
store/
  play/                          Google Play
    icon-512.png                 hi-res icon (the app icon, 512 × 512)
    de-DE/ en-US/
      title.txt                  ≤ 30 characters
      short_description.txt      ≤ 80
      full_description.txt       ≤ 4000
      feature-graphic.png        1024 × 500
      phone/01.png … 06.png      1080 × 1920 screenshots
  appstore/                      App Store
    de-DE/ en-US/
      name.txt                   ≤ 30 characters
      subtitle.txt               ≤ 30
      promotional_text.txt       ≤ 170, can change without a new version
      description.txt            ≤ 4000
      keywords.txt               ≤ 100, comma-separated, no words from name or subtitle
      release_notes.txt          "What's New" of the current version
      support_url.txt, marketing_url.txt, privacy_url.txt
      iphone/01.png … 06.png     1320 × 2868, the 6.9" iPhone size
      ipad/01.png … 06.png       2064 × 2752, the 13" iPad size
  screens/de, screens/en         raw Android emulator screenshots for play/
  screens-ios/<lang>/iphone|ipad raw iOS Simulator screenshots for appstore/
  render.py                      turns the screenshots into play/ and appstore/
  fonts/RobotoFlex-Regular.ttf   the app's Roboto (from the Android system image; SIL Open Font
                                 License 1.1, notice in the font's metadata)
```

The file names follow fastlane `supply` and `deliver`, should the listings
ever be uploaded from CI. For now they go in by hand: Play Console › Grow users
› Store presence › Main store listing, and App Store Connect › the app › the
version page (screenshots, promotional text, description, keywords, support
and marketing URL, What's New) and App Information (name, subtitle, privacy
policy URL).

## Making new images

1. Android: take the screenshots on the emulator (1080 × 2400), app language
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

2. iOS: build the app for the simulator, run it on an iPhone 17 Pro Max and an
   iPad Pro 13-inch, set the status bar and take the same six screenshots:

   ```bash
   xcrun simctl status_bar <device> override --time 9:41 --dataNetwork wifi --wifiBars 3 --cellularMode active --cellularBars 4 --operatorName "" --batteryState charged --batteryLevel 100
   xcrun simctl io <device> screenshot store/screens-ios/de/iphone/feed.png
   ```

   (Prefix `DEVELOPER_DIR=/Applications/Xcode.app/Contents/Developer` if
   Xcode isn't the selected developer directory.) The renderer draws the
   Dynamic Island, which the simulator leaves out of its screenshots.

3. Render (needs Google Chrome and Pillow):

   ```bash
   python3 store/render.py
   ```
