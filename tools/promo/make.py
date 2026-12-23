#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""The promotional video, in Arabic and English, made from the app's real screens.

The emulator test (tools/ci/ui-test.py) leaves its screenshots in ./shots; every scene is laid out
as a web page (the site's font, so Arabic is shaped properly), photographed by a headless browser,
then put in motion and joined with ffmpeg. A scene whose screenshot is missing is left out.

Usage: make.py SHOTS_DIR OUT_DIR [ar|en ...]   (needs ffmpeg and google-chrome or firefox)
"""
import html, os, shutil, subprocess, sys, tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
ASSETS = os.path.join(ROOT, "site-assets")
W, H, FPS = 1080, 1920, 30
SCENE_S, INTRO_S, OUTRO_S, XFADE_S = 3.6, 3.4, 4.2, 0.6
SITE = "salehgnutux.github.io/GT-BMS"

TEXT = {
    "ar": dict(
        tagline="راقب بطاريتك الذكية من هاتفك",
        pills=["حرّ ومفتوح المصدر", "بلا إعلانات ولا حساب", "للقراءة فقط"],
        get="حمّله مجاناً", where="أندرويد · غنو/لينكس", license="GPL-3.0 · بلا تتبع",
    ),
    "en": dict(
        tagline="Watch your smart battery from your phone",
        pills=["Free and open source", "No ads, no account", "Read-only"],
        get="Get it free", where="Android · GNU/Linux", license="GPL-3.0 · no tracking",
    ),
}

# (screenshot in English, screenshot in Arabic, title/subtitle per language). The Battery screens lose
# their top (status bar and the test battery's "connecting" line), the others only the status bar.
HEADER_CROP = {"01-live.png", "16-ar-live.png", "01c-reach-one-way.png", "17-ar-reach.png", "p-en-cells.png", "p-ar-cells.png",
               "03a-charge-completed.png", "14-ar-charge-a.png", "02-consumption.png", "p-ar-consumption.png",
               "03b-health.png", "p-ar-health.png", "03c-maintenance.png", "p-ar-maintenance.png"}
SHOT_W, SHOT_H, PHONE_W, PAD = 1080, 2340, 700, 16
SCENES = [
    ("01-live.png", "16-ar-live.png",
     ("Everything at a glance", "Level, voltage, current, power and range, straight from the BMS"),
     ("كل شيء بنظرة", "النسبة والجهد والتيار والقدرة والمدى، مباشرة من نظام إدارة البطارية")),
    ("01c-reach-one-way.png", "17-ar-reach.png",
     ("Will I make it?", "Know before you leave whether the charge is enough, and at what speed"),
     ("هل أصل؟", "اعرف قبل أن تنطلق إن كانت الشحنة تكفي، وبأي سرعة")),
    ("p-en-cells.png", "p-ar-cells.png",
     ("Every cell watched", "A plain verdict: normal, acceptable, needs a check or dangerous"),
     ("كل خلية تحت المراقبة", "حكم صريح: طبيعي، مقبول، يحتاج فحصاً، خطير")),
    ("03a-charge-completed.png", "14-ar-charge-a.png",
     ("An honest charge report", "Why it stopped and which cell, completed even when you were away"),
     ("تقرير شحن صادق", "سبب التوقف والخلية، ويكتمل وإن كنت بعيداً عن البطارية")),
    ("02-consumption.png", "p-ar-consumption.png",
     ("Consumption and cost", "Recovered energy, and a hint when the tyres need air"),
     ("الاستهلاك والتكلفة", "الطاقة المستردّة، وتنبيه حين تحتاج العجلات إلى هواء")),
    ("03b-health.png", "p-ar-health.png",
     ("Battery health over time", "Capacity month by month, and a PDF report to hand over"),
     ("صحة البطارية عبر الزمن", "السعة شهراً بشهر، وتقرير PDF للبيع أو الضمان")),
    ("03c-maintenance.png", "p-ar-maintenance.png",
     ("Maintenance on time", "Checks by distance or days, and a log of the work"),
     ("الصيانة في موعدها", "فحوص حسب المسافة أو الأيام، وسجل للأعمال")),
    ("04a-widget-items.png", "p-ar-widget.png",
     ("Widgets your way", "Three sizes, with the details you choose"),
     ("ودجت كما تريد", "ثلاثة نماذج، بالتفاصيل التي تختارها")),
    ("04c-backup-on.png", "18-ar-backup.png",
     ("Encrypted backups", "Automatic, with your own password (AES-256)"),
     ("نسخ احتياطي مشفّر", "تلقائي، بكلمة مرورك أنت (AES-256)")),
    ("13c-finger-lock.png", "p-ar-lock.png",
     ("Your privacy, protected", "Fingerprint, pattern or password. No account, no ads, no tracking"),
     ("خصوصيتك محمية", "بصمة أو نقش أو كلمة مرور. بلا حساب ولا إعلانات ولا تتبع")),
]

CSS = """
@font-face{font-family:UA;src:url('file://%(font_r)s')}
@font-face{font-family:UA;font-weight:700;src:url('file://%(font_b)s')}
*{margin:0;padding:0;box-sizing:border-box}
html,body{width:%(w)dpx;height:%(h)dpx;overflow:hidden}
body{font-family:UA,sans-serif;color:#fff;background:#0B0F1A;position:relative}
.bg{position:absolute;inset:0;background:
  radial-gradient(900px 700px at 85%% 8%%,rgba(33,150,243,.32),transparent 60%%),
  radial-gradient(800px 800px at 10%% 95%%,rgba(67,209,122,.20),transparent 60%%),
  linear-gradient(170deg,#0E1424 0%%,#0B0F1A 55%%,#0A1320 100%%)}
.grid{position:absolute;inset:0;opacity:.07;background-image:linear-gradient(#fff 1px,transparent 1px),
  linear-gradient(90deg,#fff 1px,transparent 1px);background-size:60px 60px}
.brand{position:absolute;top:58px;inset-inline-start:64px;display:flex;align-items:center;gap:18px;font-weight:700;font-size:34px;letter-spacing:.5px}
.brand img{width:62px;height:62px;border-radius:16px}
.cap{position:absolute;top:150px;inset-inline:64px}
.cap h1{font-size:72px;line-height:1.15;font-weight:700}
.cap p{margin-top:18px;font-size:36px;line-height:1.45;color:#AEB6CC}
.bar{width:120px;height:8px;border-radius:4px;background:linear-gradient(90deg,#2196F3,#43D17A);margin-top:26px}
.phone{position:absolute;left:50%%;transform:translateX(-50%%);padding:16px;border-radius:66px;
  background:#05070D;border:3px solid #2A3350;box-shadow:0 50px 140px rgba(33,150,243,.30),0 0 0 10px rgba(255,255,255,.03)}
.screen{overflow:hidden;border-radius:52px}
.screen img{display:block;width:100%%}
.center{position:absolute;inset:0;display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;padding:0 80px}
.icon{width:300px;height:300px;border-radius:72px;box-shadow:0 40px 120px rgba(33,150,243,.45)}
.name{font-size:120px;font-weight:700;margin-top:56px;letter-spacing:2px}
.tag{font-size:48px;color:#C9D1E6;margin-top:22px;line-height:1.4}
.pills{display:flex;flex-wrap:wrap;gap:18px;justify-content:center;margin-top:64px}
.pill{font-size:34px;padding:16px 34px;border-radius:999px;border:2px solid rgba(77,163,255,.55);background:rgba(33,150,243,.12)}
.url{font-size:46px;font-weight:700;margin-top:40px;padding:22px 44px;border-radius:28px;background:linear-gradient(90deg,#1E88E5,#2BB673);direction:ltr}
.small{font-size:34px;color:#AEB6CC;margin-top:30px}
"""


def page(lang, body):
    css = CSS % dict(w=W, h=H, font_r=os.path.join(ASSETS, "fonts", "Ubuntu Arabic Regular.otf"),
                     font_b=os.path.join(ASSETS, "fonts", "Ubuntu Arabic Bold.ttf"))
    d = "rtl" if lang == "ar" else "ltr"
    return f'<!DOCTYPE html><html lang="{lang}" dir="{d}"><head><meta charset="utf-8"><style>{css}</style></head>' \
           f'<body><div class="bg"></div><div class="grid"></div>{body}</body></html>'


ICON = "file://" + os.path.join(ASSETS, "gt-bms-icon.png")
e = html.escape


def intro(lang):
    t = TEXT[lang]
    pills = "".join(f'<span class="pill">{e(p)}</span>' for p in t["pills"])
    return page(lang, f'<div class="center"><img class="icon" src="{ICON}"><div class="name">GT-BMS</div>'
                      f'<div class="tag">{e(t["tagline"])}</div><div class="pills">{pills}</div></div>')


def outro(lang):
    t = TEXT[lang]
    return page(lang, f'<div class="center"><img class="icon" src="{ICON}" style="width:220px;height:220px">'
                      f'<div class="name" style="font-size:96px">{e(t["get"])}</div><div class="tag">{e(t["where"])}</div>'
                      f'<div class="url">{SITE}</div><div class="small">{e(t["license"])}</div></div>')


def scene(lang, shot, title, sub):
    # The Arabic screens were taken with larger letters (font scale 1.3): a taller header
    crop = (345 if lang == "ar" else 300) if os.path.basename(shot) in HEADER_CROP else 135
    k = (PHONE_W - 2 * PAD - 6) / SHOT_W        # border-box: padding and the 3 px border inside
    h = int((SHOT_H - crop) * k)
    top = 470 + max(0, (H - 40 - 470 - h - 2 * PAD) // 2)
    return page(lang, f'<div class="brand"><img src="{ICON}">GT-BMS</div>'
                      f'<div class="cap"><h1>{e(title)}</h1><p>{e(sub)}</p><div class="bar"></div></div>'
                      f'<div class="phone" style="top:{top}px;width:{PHONE_W}px"><div class="screen" style="height:{h}px">'
                      f'<img src="file://{shot}" style="margin-top:-{int(crop * k)}px"></div></div>')


def browser():
    for b in ("google-chrome", "chromium", "chromium-browser"):
        if shutil.which(b): return ("chrome", b)
    if shutil.which("firefox"): return ("firefox", "firefox")
    sys.exit("no google-chrome, chromium or firefox")


def snap(kind, exe, html_path, png):
    if kind == "chrome":
        cmd = [exe, "--headless=new", "--no-sandbox", "--disable-gpu", "--hide-scrollbars", "--allow-file-access-from-files",
               f"--window-size={W},{H}", "--force-device-scale-factor=1", f"--screenshot={png}", "file://" + html_path]
    else:
        cmd = [exe, "--headless", "--window-size", f"{W},{H}", "--screenshot", png, "file://" + html_path]
    subprocess.run(cmd, check=True, capture_output=True, timeout=120)
    if not os.path.exists(png): sys.exit(f"no picture from the browser for {html_path}")


def run(*a): subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", *a], check=True)


def clip(png, seconds, out, zoom_in=True):
    """Slow, smooth zoom (drawn at twice the size so it does not shake)."""
    n = int(seconds * FPS)
    z = f"1+0.035*on/{n}" if zoom_in else f"1.035-0.035*on/{n}"
    run("-i", png, "-vf", f"scale={W*2}:{H*2},zoompan=z='{z}':x='iw/2-(iw/zoom/2)':y='ih/2-(ih/zoom/2)':d={n}:s={W}x{H}:fps={FPS},format=yuv420p",
        "-frames:v", str(n), "-c:v", "libx264", "-crf", "16", "-preset", "veryfast", out)


def music(seconds, out):
    """A quiet pad, made here (no recording, nothing to license): A, F#m, D, E, four seconds each."""
    ch = [(220.0, 277.18, 329.63), (185.0, 220.0, 277.18), (146.83, 220.0, 293.66), (164.81, 207.65, 246.94)]
    def f(k): return "+".join(f"if(eq(mod(floor(t/4),4),{i}),{c[k]},0)" for i, c in enumerate(ch))
    expr = "+".join(f"sin(2*PI*({f(k)})*t)" for k in range(3))
    expr = f"0.07*({expr})*(0.75+0.25*sin(2*PI*t/4-PI/2))"
    run("-f", "lavfi", "-i", f"aevalsrc='{expr}':s=44100:d={seconds}",
        "-af", f"lowpass=f=1400,aecho=0.8:0.7:60|120:0.35|0.25,afade=t=in:d=1.5,afade=t=out:st={seconds-2.5}:d=2.5,volume=0.8",
        "-c:a", "aac", "-b:a", "128k", out)


def make(lang, shots, outdir, kind, exe, tmp):
    parts = [("intro", intro(lang), INTRO_S)]
    for en, ar, ten, tar in SCENES:
        p = os.path.join(shots, ar if lang == "ar" else en)
        if not os.path.exists(p): print(f"  {lang}: no {os.path.basename(p)}, scene left out"); continue
        title, sub = tar if lang == "ar" else ten
        parts.append((os.path.basename(p), scene(lang, os.path.abspath(p), title, sub), SCENE_S))
    parts.append(("outro", outro(lang), OUTRO_S))
    clips = []
    for i, (name, doc, secs) in enumerate(parts):
        h = os.path.join(tmp, f"{lang}-{i}.html"); png = os.path.join(tmp, f"{lang}-{i}.png"); mp4 = os.path.join(tmp, f"{lang}-{i}.mp4")
        open(h, "w", encoding="utf-8").write(doc)
        snap(kind, exe, h, png)
        clip(png, secs, mp4, zoom_in=i % 2 == 0)
        clips.append((mp4, secs))
        if i == 0: run("-i", png, "-q:v", "3", os.path.join(outdir, f"GT-BMS-promo-{lang}.jpg"))
    # Join with cross-fades; the slide follows the reading direction
    slide = "slideright" if lang == "ar" else "slideleft"
    kinds = ["fade", "smooth" + ("right" if lang == "ar" else "left"), "fade", slide]
    inputs, f, t, prev = [], [], 0.0, "0:v"
    for mp4, _ in clips: inputs += ["-i", mp4]
    for k in range(1, len(clips)):
        t += clips[k - 1][1] - XFADE_S
        tr = "fadeblack" if k == len(clips) - 1 else kinds[k % len(kinds)]
        f.append(f"[{prev}][{k}:v]xfade=transition={tr}:duration={XFADE_S}:offset={t:.2f}[v{k}]")
        prev = f"v{k}"
    total = sum(s for _, s in clips) - XFADE_S * (len(clips) - 1)
    pad = os.path.join(tmp, f"{lang}-music.m4a"); music(total, pad)
    out = os.path.join(outdir, f"GT-BMS-promo-{lang}.mp4")
    run(*inputs, "-i", pad, "-filter_complex", ";".join(f), "-map", f"[{prev}]", "-map", f"{len(clips)}:a",
        "-c:v", "libx264", "-crf", "25", "-preset", "slow", "-pix_fmt", "yuv420p", "-r", str(FPS),
        "-c:a", "copy", "-shortest", "-movflags", "+faststart", out)
    print(f"  {lang}: {len(clips) - 2} scenes, {total:.1f} s, {os.path.getsize(out) // 1024} KB → {out}")


def main():
    if len(sys.argv) < 3: sys.exit(__doc__)
    shots, outdir = sys.argv[1], sys.argv[2]
    langs = sys.argv[3:] or ["ar", "en"]
    os.makedirs(outdir, exist_ok=True)
    kind, exe = browser()
    with tempfile.TemporaryDirectory() as tmp:
        for lang in langs: make(lang, shots, outdir, kind, exe, tmp)


if __name__ == "__main__":
    main()
