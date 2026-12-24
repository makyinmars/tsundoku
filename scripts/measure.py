#!/usr/bin/env python3
"""Opens and closes a book again and again, turns pages in between, and says how many frames came late.

  scripts/measure.py [adb serial] [--openings 10] [--turns 5] [--tool path/to/agent-device]

The app must be installed. Taps go through adb, or through agent-device if --tool names it. The app itself counts the
frames (FrameLog.kt): for each one, how many refreshes after the last one the window took it.
"""
import argparse, json, os, re, subprocess, sys, threading, time

APP = "local.tsundoku"
LOG = f"/sdcard/Android/data/{APP}/files/frames.csv"

args = argparse.ArgumentParser()
args.add_argument("serial", nargs="?")
args.add_argument("--openings", type=int, default=10)
args.add_argument("--turns", type=int, default=5, help="page turns after each opening")
args.add_argument("--tool", help="agent-device, for an emulator that others watch")
args.add_argument("--cover", help="x,y of the first book on the shelf, if it should not be looked up")
o = args.parse_args()
adb = [os.path.join(os.environ.get("ANDROID_HOME", os.path.expanduser("~/Library/Android/sdk")), "platform-tools/adb")]
if o.serial: adb += ["-s", o.serial]


def shell(*command):
    return subprocess.run([*adb, "shell", *command], capture_output=True, text=True, stdin=subprocess.DEVNULL).stdout


def tool(*command):
    done = subprocess.run([o.tool, *map(str, command)], capture_output=True, text=True)
    if done.returncode: sys.exit(done.stdout + done.stderr)


def tap(x, y): tool("press", x, y) if o.tool else shell("input", "tap", str(x), str(y))


def swipe(x1, y1, x2, y2, ms):
    if not o.tool: return shell("input", "swipe", *map(str, (x1, y1, x2, y2, ms)))
    steps = max(ms // 16, 1)
    at = lambda i: {"offsetMs": ms * i // steps, "point": {"x": x1 + (x2 - x1) * i / steps, "y": y1 + (y2 - y1) * i / steps}}
    tool("gesture", "path", json.dumps({"durationMs": ms, "samples": [at(i) for i in range(steps + 1)]}))


def back(): tool("back") if o.tool else shell("input", "keyevent", "BACK")


def first_cover():
    file = "/data/local/tmp/window.xml"
    shell("uiautomator", "dump", file)
    name = re.search(r'text="Test 1"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', shell("cat", file))
    shell("rm", file)
    if not name: sys.exit("The shelf is not on screen. Start the app first.")
    return (int(name[1]) + int(name[3])) // 2, int(name[2]) - 150


cover = tuple(map(int, o.cover.split(","))) if o.cover else first_cover()
high, wide = sorted(map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1]))  # the app is always held sideways
near, far, middle = round(wide / 2 - high * 0.55), round(wide / 2 + high * 0.55), round(high * 0.62)



def period(): return int(shell("dumpsys", "SurfaceFlinger", "--latency").split()[0])


# What the display does. The time between frames would not do: an app that always needs two refreshes would look fine.
# Some displays slow down when nothing moves, so ask while a page is being pulled, before the count begins.
tap(*cover)
time.sleep(1.8)
pull = threading.Thread(target=swipe, args=(near, middle, far, middle, 2000))
pull.start()
time.sleep(1.2)
moving = period()
pull.join()
back()
time.sleep(1)

subprocess.run([*adb, "logcat", "-c"])
shell("rm", "-f", LOG)
began = time.time()
for _ in range(o.openings):
    tap(*cover)
    time.sleep(1.8)
    for turn in range(o.turns):
        kind = turn % 5
        if kind == 0: swipe(near, middle, far, middle - 60, 350)
        elif kind == 1: swipe(near, middle, round(wide / 2), middle, 90)
        elif kind == 2: tap(near, middle)
        elif kind == 3: swipe(far, middle, round(wide / 2), middle, 90)
        else: tap(far, middle)
        time.sleep(0.4)
    time.sleep(0.2)
    back()
    time.sleep(0.6)

said = re.findall(r"tsundoku: (opening|turning|closing): (\d+) frames", subprocess.run([*adb, "logcat", "-d", "-s", "tsundoku:I"], capture_output=True, text=True).stdout)
runs = {}
for line in shell("cat", LOG).split():
    run, refresh, taken = map(int, line.split(","))
    runs.setdefault(run, []).append((refresh, taken))
if len(said) != len(runs): print(f"careful: {len(said)} runs in the log, {len(runs)} in the file")
rest = period()
if rest != moving: print(f"careful: the display does {1e9 / rest:.1f} Hz at rest")

total = {}
for (kind, _), frames in zip(said, runs.values()):
    marks = [frames[0][0]] + [b[0] for a, b in zip(frames, frames[1:]) if a[1] != b[1]]
    gaps = [round((b - a) / moving) for a, b in zip(marks, marks[1:])]
    lost = round((frames[-1][0] - marks[-1]) / moving)
    row = total.setdefault(kind, {"runs": 0, "gaps": []})
    row["runs"] += 1
    row["gaps"] += gaps + [lost] * (lost > 1)
print(f"{o.openings} openings and {o.openings * o.turns} page turns in {time.time() - began:.0f} s")
print(f"The display does {1e9 / moving:.1f} Hz while a page moves.")
print(f"{'':10}{'runs':>6}{'frames':>8}{'one refresh':>13}{'two':>6}{'longer':>8}{'longest':>9}")
every = [g for row in total.values() for g in row["gaps"]]
for kind, row in [*total.items(), ("all", {"runs": len(runs), "gaps": every})]:
    g = row["gaps"]
    one, two = sum(x <= 1 for x in g), sum(x == 2 for x in g)
    print(f"{kind:10}{row['runs']:6}{len(g):8}{100 * one / len(g):12.2f}%{two:6}{len(g) - one - two:8}{max(g):9}")
good = sum(x <= 1 for x in every) >= 0.95 * len(every) and max(every) <= 2
print("PASS" if good else "FAIL", "(at least 95% one refresh after the last, none longer than two)")
