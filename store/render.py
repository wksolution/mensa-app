#!/usr/bin/env python3
"""Renders the Google Play and App Store images from the app screenshots.

    python3 store/render.py            # every language
    python3 store/render.py de         # one language

Google Play (store/play/<locale>/, locale codes de-DE, en-US), from the Android
emulator screenshots in store/screens/<lang>/:
    phone/01.png … 06.png   1080 × 1920 phone screenshots
    feature-graphic.png     1024 × 500, no alpha (Play rejects it with one)
    icon-512.png            512 × 512 hi-res icon (only once, in store/play/)

App Store (store/appstore/<locale>/), from the iOS Simulator screenshots in
store/screens-ios/<lang>/iphone/ (iPhone 17 Pro Max) and …/ipad/ (iPad Pro 13"):
    iphone/01.png … 06.png  1320 × 2868, Apple's 6.9" iPhone size
    ipad/01.png … 06.png    2064 × 2752, Apple's 13" iPad size

Each picture is an HTML page rendered by headless Chrome, so the text is set
in Roboto Flex (the app's own Roboto, store/fonts) in the app's colours
(ui/Tokens.kt). Screenshots come from the Android emulator at 1080 × 2400:
`adb exec-out screencap -p > store/screens/de/feed.png`.
"""
import html
import pathlib
import subprocess
import sys
import tempfile

from PIL import Image

ROOT = pathlib.Path(__file__).resolve().parent
APP = ROOT.parent
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
LOGO = APP / "iosApp/iosApp/Assets.xcassets/AppIcon.appiconset/MensaApp-Logo.png"

# LightMensaPalette in ui/Tokens.kt
FOREST, FOREST_DEEP, MOSS = "#2F5D4A", "#0F2A20", "#DDE8DF"
AMBER, AMBER_DARK, AMBER_LIGHT = "#C08A3E", "#8A5E1F", "#F5E8CF"
PAPER, INK, SUB, HAIR = "#FAFAF3", "#161E18", "#5A6760", "#E2E6DC"

# Per screenshot: the capture in store/screens/<lang>/, a small label above,
# the headline (second line in green, like the app's onboarding headline) and
# the background. Captures are 1080 × 2400.
SHOTS = {
    "de": [
        dict(file="feed", eyebrow="Alle Mensen in Göttingen", head=("Was gibt’s heute", "in der Mensa?"), bg="forest"),
        dict(file="photo", eyebrow="Fotos von Gästen", head=("So sieht’s", "wirklich aus."), bg="paper"),
        dict(file="detail", eyebrow="Preise, Sterne, Allergene", head=("Alles Wichtige", "auf einen Blick."), bg="paper"),
        dict(file="vegan", eyebrow="Vegan · Vegetarisch · Fisch", head=("Ein Tipp, und du", "siehst, was du isst."), bg="paper"),
        dict(file="dark", eyebrow="Mittag · Nachmittag · Dunkel", head=("Mittags, nachmittags,", "auch im Dunkeln."), bg="deep"),
        dict(file="favorites", eyebrow="Favoriten", head=("Dein Lieblingsessen?", "Wir sagen Bescheid."), bg="forest"),
    ],
    "en": [
        dict(file="feed", eyebrow="Every Mensa in Göttingen", head=("What’s for lunch", "at the Mensa?"), bg="forest"),
        dict(file="photo", eyebrow="Photos from guests", head=("See what’s", "really served."), bg="paper"),
        dict(file="detail", eyebrow="Prices, stars, allergens", head=("Everything you need", "at a glance."), bg="paper"),
        dict(file="vegan", eyebrow="Vegan · Vegetarian · Fish", head=("One tap and you", "see only what you eat."), bg="paper"),
        dict(file="dark", eyebrow="Lunch · Afternoon · Dark", head=("Lunch, afternoon,", "and after dark."), bg="deep"),
        dict(file="favorites", eyebrow="Favorites", head=("Your favorite dish?", "We’ll let you know."), bg="forest"),
    ],
}

FEATURE = {
    "de": dict(file="feed", line="Speiseplan, Preise und echte Fotos für alle Mensen in Göttingen."),
    "en": dict(file="feed", line="Menus, prices and real photos for every Mensa in Göttingen."),
}

# Play's locale codes for the output folders (as in the release workflow's whatsnew files).
LOCALE = {"de": "de-DE", "en": "en-US"}

# The emulator's status bar (dumpsys window: statusBars frame [0,0][1080,63]) is
# made for a screen with square corners: thin, with the clock and icons close to
# the edges. In the phone frame, with its rounded corners, it is redrawn the way a
# phone with rounded corners has it: STATUS_HEIGHT tall, clock and icons centred
# in it, STATUS_INSET from the sides. The app moves down by the difference; the
# bottom of the capture is below the image anyway.
STATUS_BAR = 63
STATUS_HEIGHT = 112
STATUS_INSET = 84

BG = {
    # background, eyebrow, first headline line, second headline line
    "paper": (PAPER, AMBER_DARK, INK, FOREST),
    "forest": (FOREST, AMBER_LIGHT, "#FFFFFF", MOSS),
    # DarkMensaPalette: for the screenshot in dark mode
    "deep": (FOREST_DEEP, "#E6B873", "#FFFFFF", "#8DC9A8"),
}

FONT = f"""
@font-face {{ font-family: 'Roboto Flex'; src: url('{(ROOT / 'fonts/RobotoFlex-Regular.ttf').as_uri()}');
  font-weight: 100 1000; font-stretch: 25% 151%; }}
* {{ margin: 0; padding: 0; box-sizing: border-box; }}
html, body {{ font-family: 'Roboto Flex', sans-serif; -webkit-font-smoothing: antialiased; overflow: hidden; }}
/* The app's Roboto: Flex's large optical sizes are blacker than what the app shows. */
h1 {{ font-optical-sizing: none; }}
"""


def phone_page(shot: dict, screen: pathlib.Path) -> str:
    bg, eyebrow, line1, line2 = BG[shot["bg"]]
    a, b = (html.escape(t) for t in shot["head"])
    return f"""<!DOCTYPE html><html><head><meta charset="utf-8"><style>{FONT}
body {{ width: 1080px; height: 1920px; background: {bg}; position: relative; }}
.text {{ position: absolute; left: 88px; right: 88px; top: 118px; }}
.eyebrow {{ font-size: 30px; font-weight: 650; letter-spacing: 0.14em; text-transform: uppercase; color: {eyebrow}; }}
h1 {{ margin-top: 30px; font-size: 88px; font-weight: 800; line-height: 1.04; letter-spacing: -0.02em; color: {line1}; }}
h1 span {{ display: block; color: {line2}; }}
.phone {{ position: absolute; left: 50%; transform: translateX(-50%); top: 424px; width: 772px; height: 1720px;
  background: #11140F; border-radius: 100px; padding: 16px;
  box-shadow: 0 2px 0 rgba(255,255,255,0.06) inset, 0 40px 90px rgba(15,42,32,{0.18 if shot['bg'] == 'paper' else 0.4}); }}
.screen {{ width: 740px; height: 1688px; border-radius: 85px; overflow: hidden; background: {PAPER}; }}
.screen img {{ width: 740px; display: block; }}
</style></head><body>
<div class="text"><div class="eyebrow">{html.escape(shot['eyebrow'])}</div><h1>{a}<span>{b}</span></h1></div>
<div class="phone"><div class="screen"><img src="{screen.as_uri()}"></div></div>
</body></html>"""


def feature_page(lang: str, screen: pathlib.Path) -> str:
    f = FEATURE[lang]
    return f"""<!DOCTYPE html><html><head><meta charset="utf-8"><style>{FONT}
body {{ width: 1024px; height: 500px; background: {PAPER}; position: relative; }}
.logo {{ position: absolute; left: 18px; top: 34px; width: 432px; height: 432px; }}
.text {{ position: absolute; left: 380px; top: 128px; width: 360px; }}
h1 {{ font-size: 62px; font-weight: 800; line-height: 1.0; letter-spacing: -0.02em; color: {INK}; }}
h1 span {{ display: block; color: {FOREST}; }}
p {{ margin-top: 22px; font-size: 24px; line-height: 1.32; font-weight: 450; color: {SUB}; }}
.phone {{ position: absolute; left: 770px; top: 46px; width: 226px; height: 500px; background: #11140F;
  border-radius: 34px; padding: 6px; box-shadow: 0 18px 40px rgba(15,42,32,0.16); }}
.screen {{ width: 214px; height: 476px; border-radius: 28px; overflow: hidden; }}
.screen img {{ width: 214px; display: block; }}
</style></head><body>
<img class="logo" src="{LOGO.as_uri()}">
<div class="text"><h1>Mensa<span>Göttingen</span></h1><p>{html.escape(f['line'])}</p></div>
<div class="phone"><div class="screen"><img src="{screen.as_uri()}"></div></div>
</body></html>"""


def inset_status_bar(src: pathlib.Path, tmp: pathlib.Path) -> pathlib.Path:
    """A copy of the capture with a taller status bar (see STATUS_HEIGHT), the
    clock and the wifi and battery icons centred in it, clear of the frame's
    rounded corners. The bar's colour is the most common one in the captured
    bar (paper, or the dark background in dark mode)."""
    im = Image.open(src).convert("RGB")
    w, h = im.size
    bar = im.crop((0, 0, w, STATUS_BAR))
    _, bg = max(bar.getcolors(w * STATUS_BAR))
    ink = [(x, y) for x in range(w) for y in range(STATUS_BAR)
           if sum(abs(c - d) for c, d in zip(bar.getpixel((x, y)), bg)) > 30]

    out_im = Image.new("RGB", (w, h), bg)
    out_im.paste(im.crop((0, STATUS_BAR, w, h - (STATUS_HEIGHT - STATUS_BAR))), (0, STATUS_HEIGHT))
    for side in ("clock", "icons"):
        pts = [(x, y) for x, y in ink if (x < w // 2) == (side == "clock")]
        if not pts:
            continue
        x0, x1 = min(x for x, _ in pts), max(x for x, _ in pts) + 1
        y0, y1 = min(y for _, y in pts), max(y for _, y in pts) + 1
        x = STATUS_INSET if side == "clock" else w - STATUS_INSET - (x1 - x0)
        out_im.paste(bar.crop((x0, y0, x1, y1)), (x, (STATUS_HEIGHT - (y1 - y0)) // 2))
    out = tmp / f"{src.parent.name}-{src.name}"
    out_im.save(out)
    return out


# App Store sizes and how the device is drawn on them. The simulator screenshots
# have the device's own resolution and a status bar set with
# `xcrun simctl status_bar <device> override` (see README.md), so they go in as
# they are. Lengths are in output pixels.
APPLE = {
    "iphone": dict(
        size=(1320, 2868), text_left=104, text_top=150, eyebrow=38, h1=104,
        device_top=600, device_width=1010, bezel=18,
        # iPhone 17 Pro Max: corners of about 62 pt, the Dynamic Island 126 × 37 pt, 11 pt from the top.
        corner_pt=62, points=440, island=(126, 37, 11),
    ),
    "ipad": dict(
        size=(2064, 2752), text_left=160, text_top=170, eyebrow=48, h1=148,
        device_top=560, device_width=1600, bezel=30,
        # iPad Pro 13": corners of about 18 pt, 1032 pt wide; the camera sits in the bezel.
        corner_pt=18, points=1032, island=None,
    ),
}


def apple_page(shot: dict, screen: pathlib.Path, device: str) -> str:
    d = APPLE[device]
    w, h = d["size"]
    bg, eyebrow, line1, line2 = BG[shot["bg"]]
    a, b = (html.escape(t) for t in shot["head"])
    screen_w = d["device_width"] - 2 * d["bezel"]
    with Image.open(screen) as im:
        screen_h = round(screen_w * im.height / im.width)
    scale = screen_w / d["points"]            # output pixels per point
    radius = d["corner_pt"] * scale
    island = ""
    if d["island"]:
        iw, ih, itop = (v * scale for v in d["island"])
        island = (f'<div style="position:absolute; left:50%; transform:translateX(-50%); top:{itop}px;'
                  f' width:{iw}px; height:{ih}px; border-radius:{ih / 2}px; background:#000;"></div>')
    shadow = 0.18 if shot["bg"] == "paper" else 0.4
    return f"""<!DOCTYPE html><html><head><meta charset="utf-8"><style>{FONT}
body {{ width: {w}px; height: {h}px; background: {bg}; position: relative; }}
.text {{ position: absolute; left: {d['text_left']}px; right: {d['text_left']}px; top: {d['text_top']}px; }}
.eyebrow {{ font-size: {d['eyebrow']}px; font-weight: 650; letter-spacing: 0.14em; text-transform: uppercase; color: {eyebrow}; }}
h1 {{ margin-top: {d['eyebrow']}px; font-size: {d['h1']}px; font-weight: 800; line-height: 1.04; letter-spacing: -0.02em; color: {line1}; }}
h1 span {{ display: block; color: {line2}; }}
.device {{ position: absolute; left: 50%; transform: translateX(-50%); top: {d['device_top']}px;
  width: {d['device_width']}px; height: {screen_h + 2 * d['bezel']}px; padding: {d['bezel']}px;
  background: #11140F; border-radius: {radius + d['bezel']}px;
  box-shadow: 0 2px 0 rgba(255,255,255,0.06) inset, 0 50px 110px rgba(15,42,32,{shadow}); }}
.screen {{ position: relative; width: {screen_w}px; height: {screen_h}px; border-radius: {radius}px; overflow: hidden; }}
.screen img {{ width: {screen_w}px; display: block; }}
</style></head><body>
<div class="text"><div class="eyebrow">{html.escape(shot['eyebrow'])}</div><h1>{a}<span>{b}</span></h1></div>
<div class="device"><div class="screen"><img src="{screen.as_uri()}">{island}</div></div>
</body></html>"""


def render(page: str, out: pathlib.Path, size: tuple[int, int]) -> None:
    out.parent.mkdir(parents=True, exist_ok=True)
    # Chrome writes the screenshot to a temporary file: it fails on a path with a space.
    with tempfile.TemporaryDirectory() as tmp:
        src = pathlib.Path(tmp) / "page.html"
        shot = pathlib.Path(tmp) / "shot.png"
        src.write_text(page, encoding="utf-8")
        args = [CHROME, "--headless=new", "--disable-gpu", "--hide-scrollbars", "--force-device-scale-factor=1",
                "--allow-file-access-from-files", f"--window-size={size[0]},{size[1]}",
                "--virtual-time-budget=3000", f"--screenshot={shot}", src.as_uri()]
        # Headless Chrome now and then exits with status 2 on a busy machine: one more try.
        if subprocess.run(args, capture_output=True).returncode != 0:
            subprocess.run(args, check=True, capture_output=True)
        # Play wants 24-bit images without alpha; also check the size came out right.
        im = Image.open(shot).convert("RGB")
    assert im.size == size, f"{out}: {im.size} != {size}"
    im.save(out, optimize=True)


def main(langs: list[str]) -> None:
    with tempfile.TemporaryDirectory() as tmp:
        for lang in langs:
            screens = ROOT / "screens" / lang
            out = ROOT / "play" / LOCALE[lang]
            for i, shot in enumerate(SHOTS[lang], 1):
                src = screens / f"{shot['file']}.png"
                if not src.exists():
                    print(f"skip {lang}/{shot['file']}: no {src.relative_to(APP)}")
                    continue
                screen = inset_status_bar(src, pathlib.Path(tmp))
                render(phone_page(shot, screen), out / "phone" / f"{i:02d}.png", (1080, 1920))
                print("phone", lang, i)
            feature = screens / f"{FEATURE[lang]['file']}.png"
            if feature.exists():
                screen = inset_status_bar(feature, pathlib.Path(tmp))
                render(feature_page(lang, screen), out / "feature-graphic.png", (1024, 500))
                print("feature graphic", lang)
        for lang in langs:
            for device, d in APPLE.items():
                for i, shot in enumerate(SHOTS[lang], 1):
                    src = ROOT / "screens-ios" / lang / device / f"{shot['file']}.png"
                    if not src.exists():
                        continue
                    render(apple_page(shot, src, device),
                           ROOT / "appstore" / LOCALE[lang] / device / f"{i:02d}.png", d["size"])
                    print(device, lang, i)
    icon = Image.open(LOGO).convert("RGB").resize((512, 512), Image.LANCZOS)
    icon.save(ROOT / "play" / "icon-512.png", optimize=True)
    print("icon")


if __name__ == "__main__":
    main(sys.argv[1:] or list(SHOTS))
