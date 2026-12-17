#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Drives the debug app on a fresh emulator: the offline range, report rows, and the app lock.
All data is invented here. Screenshots go to ./shots. Usage: ui-test.py app-debug.apk"""
import json, os, re, sqlite3, subprocess, sys, time
import xml.etree.ElementTree as ET

PKG = "com.gnutux.gtbms"
BAT = "AA:BB:CC:00:11:22"
os.makedirs("shots", exist_ok=True)
failures = []


def adb(*a, check=False, raw=False):
    r = subprocess.run(["adb", *a], capture_output=True, timeout=120)
    if check and r.returncode: raise SystemExit(f"adb {a}: {r.stderr.decode()}")
    return r.stdout if raw else r.stdout.decode(errors="replace")


def sh(c): return adb("shell", c)
def shot(n): open(f"shots/{n}.png", "wb").write(adb("exec-out", "screencap", "-p", raw=True))


def nodes():
    for _ in range(4):
        sh("uiautomator dump /sdcard/u.xml")
        try: return list(ET.fromstring(adb("exec-out", "cat", "/sdcard/u.xml")).iter("node"))
        except ET.ParseError: time.sleep(1)
    return []


def box(n): return list(map(int, re.findall(r"\d+", n.get("bounds"))))
def texts(): return [n.get("text").replace("\u00a0", " ") for n in nodes() if n.get("text")]


def has(t, secs=10):
    end = time.time() + secs
    while True:
        if any(t in x for x in texts()): return True
        if time.time() > end: return False
        time.sleep(1)


def tap(t, scrolls=0, wait=1.5):
    for i in range(scrolls + 1):
        every = nodes()
        # The whole text first, and the last of them (bottom bar, dialog buttons), else any text containing it
        m = [n for n in every if n.get("text") == t][::-1] or [n for n in every if t in n.get("text", "")]
        if m:
            a = box(m[0]); sh(f"input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}"); time.sleep(wait); return True
        if i < scrolls: sh("input swipe 500 1500 500 800 300"); time.sleep(1)
    check(f"find “{t}”", False); return False


def check(name, ok):
    print(("ok    " if ok else "FAIL  ") + name, flush=True)
    if not ok: failures.append(name); shot(f"fail-{len(failures)}"); print("      on screen:", texts()[:25])


def draw(*dots):
    """The pattern square is the biggest empty square view on screen."""
    best = None
    for n in nodes():
        a = box(n); w, h = a[2] - a[0], a[3] - a[1]
        if n.get("class") == "android.view.View" and abs(w - h) < 4 and w > 300 and (best is None or w < best[2] - best[0]): best = a
    if not best: return check("find the pattern", False)
    s = (best[2] - best[0]) / 6
    p = [(int(best[0] + s * (d % 3 * 2 + 1)), int(best[1] + s * (d // 3 * 2 + 1))) for d in dots]
    sh(";".join([f"input motionevent DOWN {p[0][0]} {p[0][1]}"] + [f"input motionevent MOVE {x} {y}" for x, y in p] + [f"input motionevent UP {p[-1][0]} {p[-1][1]}"]))
    time.sleep(2)


def start(): sh(f"am start -n {PKG}/com.vanaccess.bms.ui.MainActivity"); time.sleep(6)
def stop(): sh(f"am force-stop {PKG}")


def data():
    now = int(time.time() * 1000); H = 3_600_000
    db = sqlite3.connect("t.db")
    db.executescript("""CREATE TABLE sessions(id INTEGER PRIMARY KEY AUTOINCREMENT, type TEXT NOT NULL, start_ms INTEGER NOT NULL, end_ms INTEGER NOT NULL, battery TEXT, data TEXT NOT NULL);
      CREATE TABLE points(session_id INTEGER NOT NULL, t_ms INTEGER NOT NULL, v REAL, i REAL, soc INTEGER, speed REAL, lat REAL, lon REAL);
      PRAGMA user_version=1;""")
    for d in range(20):                      # 25 Wh/km lately, 20 before: consumption that went up
        km, use = 8.0, 25.0 if d < 4 else 20.0
        t = now - (d + 1) * 24 * H
        db.execute("INSERT INTO sessions(type,start_ms,end_ms,battery,data) VALUES('trip',?,?,?,?)", (t, t + H // 2, BAT, json.dumps(dict(
            distance_km=km, wh=km * use, ah=km * use / 72, wh_per_km=use, gap_s=0, max_speed=45, avg_speed=16, soc_start=80, soc_end=70, max_v=73, min_v=70,
            regen_v=2, regen_wh=6.0, regen_ah=.08, regen_n=4, regen_s=30, throttle_shocks=1))))
    db.execute("INSERT INTO sessions(type,start_ms,end_ms,battery,data) VALUES('charge',?,?,?,?)", (now - 5 * H, now - 2 * H, BAT, json.dumps(dict(
        ah=15.8, wh=1235, soc_start=38, soc_end=90, avg_current=5.0, max_v=79.4, max_cell_v=3.463, max_cell_idx=17, stop_soc=90, stop_v=79.4, gap_s=0,
        stop_max_cell=3.463, stop_max_idx=16, stop_min_cell=3.44, stop_min_idx=14, stop_delta_mv=23))))
    db.commit(); db.close()
    json.dump(dict(v=1, address=BAT, time=now - H, pack_v=72.0, current=0.0, remain=30.0, full=33.0, cycles=12, soc=90, cell_count=20, temps=[22.0], chg_fet=True, dsg_fet=True,
        protect=0, balance=0, sw="", mfg="", source="", alarms=None, mos=None, soh=None, mos_all=[], heating=None, cells=[3.6] * 20), open("last_reading.json", "w"))
    open("gt_bms_prefs.xml", "w").write(f"""<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>
      <string name="selected_device_address">{BAT}</string><string name="selected_device_name">TEST</string><string name="battery_type">jk</string>
      <boolean name="per_battery_v17" value="true" /><string name="vehicle_type@{BAT}">emoto</string></map>""")


adb("install", "-r", sys.argv[1], check=True)
for p in "BLUETOOTH_SCAN BLUETOOTH_CONNECT BLUETOOTH_ADVERTISE POST_NOTIFICATIONS ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION".split(): sh(f"pm grant {PKG} android.permission.{p}")
data()
for f in ("t.db", "last_reading.json", "gt_bms_prefs.xml"): adb("push", f, "/data/local/tmp/", check=True)
sh("chmod 644 /data/local/tmp/*")
sh(f"run-as {PKG} sh -c 'mkdir -p databases shared_prefs files; cp /data/local/tmp/t.db databases/gt_bms_reports.db; cp /data/local/tmp/gt_bms_prefs.xml shared_prefs/; cp /data/local/tmp/last_reading.json files/'")
start()
for _ in range(3):                      # the questions asked once, one per start
    t = texts()
    for no in ("Later", "Not now"):
        if no in t: tap(no)
    stop(); start()

# 1. The range out of reach uses the trips (about 21 Wh/km: over 80 km), not the vehicle's usual 35 (under 60 km)
r = [int(m.group(1)) for x in texts() for m in [re.search(r"≈ (\d+) km", x)] if m]
shot("01-live"); print("range:", r); check("range out of reach comes from the trips", bool(r) and r[0] >= 75)
stop(); start(); r2 = [int(m.group(1)) for x in texts() for m in [re.search(r"≈ (\d+) km", x)] if m]
check("the same range after a restart", r == r2)

# 2. Reports
tap("Battery"); tap("Reports"); tap("Consumption"); time.sleep(2); shot("02-consumption")
t = " ".join(texts()); check("recovered distance", bool(re.search(r"≈ \d+\.\d km", t))); check("tyre pressure", "Tyre pressure" in t); check("rising consumption noticed", "low tyre pressure" in t)
tap("Charges"); time.sleep(1); sh("input tap 540 720"); time.sleep(2); sh("input swipe 540 1500 540 700 300"); time.sleep(1); shot("03-charge")
sh("input keyevent 4"); time.sleep(1)
tap("Info"); shot("04-info"); check("signal strength row", has("Signal strength", 3))

# 3. The lock
def security(): tap("Settings"); tap("Protection", scrolls=3)
security(); shot("05-security-off")
tap("Set a pattern"); draw(0, 3, 6, 7); draw(0, 3, 6, 8); check("two different patterns refused", has("do not match", 3))
time.sleep(1); draw(0, 3, 6, 7); draw(0, 3, 6, 7); check("pattern set", has("Protected by a pattern")); shot("06-security-on")
sh("input keyevent 3"); time.sleep(2); start(); check("no question within the minute", has("Protected by a pattern", 4))
stop(); start(); shot("07-locked"); check("locked after a restart", has("Draw the pattern")); check("nothing of the app shown", not has("Protected by a pattern", 0))
for _ in range(4): draw(0, 1, 2, 5); time.sleep(1.5)
check("a wrong pattern is refused", has("Wrong", 3)); draw(0, 3, 6, 7); check("the right one opens", has("Settings", 8))
stop(); start()
for _ in range(5): draw(0, 1, 2, 5); time.sleep(1.5)
check("five wrong tries make a wait", has("Too many wrong", 4)); shot("08-wait")
stop(); start(); check("a restart does not shorten it", has("Too many wrong", 5)); draw(0, 3, 6, 7); check("the right pattern waits too", has("Too many wrong", 2))
time.sleep(62); draw(0, 3, 6, 7); check("opens after the wait", has("Settings", 8))

# 4. One operation, once the minute is over
tap("Battery"); tap("Reports"); tap("Trips"); time.sleep(62); sh("input tap 540 720"); time.sleep(2); tap("Delete"); tap("Delete"); shot("09-delete")
check("deleting asks first", has("Protected operation", 4)); tap("Cancel")

# 5. Forgotten: the phone's own lock removes it
sh("locksettings set-pin 1234"); stop(); start(); tap("Forgot"); time.sleep(3); shot("10-phone-lock")
sh("input text 1234"); sh("input keyevent 66"); time.sleep(3); shot("11-recovered"); check("removed with the phone's lock", has("Settings", 8) and not has("Draw the pattern", 0))
stop(); start(); check("no lock any more", not has("Draw the pattern", 2))

# 6. A password
security(); tap("Set a password"); sh("input text abcd"); sh("input keyevent 61"); sh("input text abcd"); time.sleep(1); tap("Save"); check("password set", has("Protected by a password")); shot("12-password")
stop(); start(); shot("13-password-lock"); tap("Password"); sh("input text abcd"); sh("input keyevent 66"); check("password opens", has("Settings", 8))

# 7. Arabic, larger letters: the rows as most users see them
sh("settings put system font_scale 1.3"); sh(f"cmd locale set-app-locales {PKG} --locales ar-MA"); time.sleep(4); stop(); start()
tap("كلمة المرور"); sh("input text abcd"); sh("input keyevent 66"); time.sleep(3)
tap("البطارية"); tap("التقارير"); tap("الشحن"); time.sleep(1); sh("input tap 540 760"); time.sleep(2); shot("14-ar-charge-a"); sh("input swipe 540 1500 540 600 300"); time.sleep(1); shot("15-ar-charge-b")

crash = adb("logcat", "-d", "-b", "crash")
check("no crash", PKG not in crash)
if PKG in crash: print(crash[-4000:])
print(f"{len(failures)} failure(s)"); sys.exit(1 if failures else 0)
