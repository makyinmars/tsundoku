#!/usr/bin/env python3
"""Opens and closes a book again and again, turns pages in between, and says how many frames came late.

  scripts/measure.py [adb serial] [--openings 10] [--turns 5] [--book "Test 01 - plain"] [--tool path/to/agent-device]

The app must be installed. Taps go through adb, or through agent-device if --tool names it. The app itself notes for every
frame at which refresh the window could show it (FrameLog.kt). This counts how many refreshes lie between two of them, from
the first frame of a movement to the last. Every opening has to run to its end, and every touch has to turn one page, one
after the other. If anything else happened, there is no result at all.
"""
import argparse, json, os, re, subprocess, sys, time
from concurrent.futures import ThreadPoolExecutor
from itertools import zip_longest

APP = "local.tsundoku"
LOG = f"/sdcard/Android/data/{APP}/files/frames.csv"

args = argparse.ArgumentParser()
args.add_argument("serial", nargs="?")
args.add_argument("--openings", type=int, default=10)
args.add_argument("--turns", type=int, default=5, help="page turns after each opening")
args.add_argument("--tool", help="agent-device, for an emulator that others watch")
args.add_argument("--book", default="Test 01 - plain", help="the title under its cover")
args.add_argument("--cover", help="x,y of that cover, if the title can't be looked up because agent-device reads the screen")
o = args.parse_args()
adb = [os.path.join(os.environ.get("ANDROID_HOME", os.path.expanduser("~/Library/Android/sdk")), "platform-tools/adb")]
if o.serial: adb += ["-s", o.serial]


def shell(*command):
    done = subprocess.run([*adb, "shell", *command], capture_output=True, text=True, stdin=subprocess.DEVNULL)
    if done.returncode: sys.exit(f"{' '.join(command)} failed: {done.stdout}{done.stderr}")
    return done.stdout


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


def cover_of(book):
    file = "/data/local/tmp/window.xml"
    shell("uiautomator", "dump", file)
    name = re.search(rf'text="{re.escape(book)}"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', shell("cat", file))
    shell("rm", file)
    if not name: sys.exit(f"{book} is not on screen. Start the app first.")
    return (int(name[1]) + int(name[3])) // 2, int(name[2]) - 150


cover = tuple(map(int, o.cover.split(","))) if o.cover else cover_of(o.book)
high, wide = sorted(map(int, re.findall(r"(\d+)x(\d+)", shell("wm", "size"))[-1]))  # the app is always held sideways
near, far, middle = round(wide / 2 - high * 0.55), round(wide / 2 + high * 0.55), round(high * 0.62)


def period(): return int(shell("dumpsys", "SurfaceFlinger", "--latency").split()[0])


# What the display does. The time between frames would not do: an app that always needs two refreshes would look fine.
# Some displays slow down when nothing moves, so ask while a page is being pulled, before the count begins.
tap(*cover)
time.sleep(1.8)
with ThreadPoolExecutor(1) as other:
    pull = other.submit(swipe, near, middle, far, middle, 2000)
    time.sleep(1.2)
    moving = period()
pull.result()  # stops here if the swipe failed
back()
time.sleep(1)

shell("rm", "-f", LOG, "&&", "[", "!", "-e", LOG, "]")
began = time.time()
for opening in range(o.openings):
    tap(*cover)
    time.sleep(1.8)
    on, off = (near, far) if opening % 2 == 0 else (far, near)  # there and back, or the book would run out of pages
    for turn in range(o.turns):
        kind = turn % 5
        if kind == 0: swipe(on, middle, off, middle - 60, 350)
        elif kind == 1: swipe(off, middle, round(wide / 2), middle, 90)
        elif kind == 2: tap(on, middle)
        elif kind == 3: tap(off, middle)
        else: swipe(on, middle, round(wide / 2), middle, 90)
        time.sleep(0.6)  # a page that was tapped flies for almost half a second, and is counted when it lies
    time.sleep(0.2)
    back()
    time.sleep(0.6)

time.sleep(0.5)
runs = {}
for line in shell("cat", LOG).split():
    kind, run, *rest = line.split(",")
    frames, end = runs.setdefault((int(run), kind), ([], []))
    if rest[0] == "end": end += map(int, rest[1:])
    else: frames.append(tuple(map(int, rest)))
rest = period()
if rest != moving: print(f"careful: the display does {1e9 / rest:.1f} Hz at rest")

wanted = [("opening", 0), *[("turning", 1)] * o.turns, ("closing", 0)] * o.openings
found = [(kind, end[1] if end else None) for (_, kind), (_, end) in sorted(runs.items())]
for i, (is_, should) in enumerate(zip_longest(found, wanted)):
    if is_ != should: sys.exit(f"INCOMPLETE: movement {i + 1}, with its pages, was {is_} and not {should}")
total = {}
for (run, kind), (frames, end) in sorted(runs.items()):
    if end[0] != len(frames) or not end[2]: sys.exit(f"INCOMPLETE: {kind} {run} was cut short")
    marks = [frames[0][0] - moving, *(seen for _, seen in frames if seen)]  # from the refresh before the first frame
    row = total.setdefault(kind, {"runs": 0, "gaps": []})
    row["runs"] += 1
    row["gaps"] += [round((b - a) / moving) for a, b in zip(marks, marks[1:])]
print(f"{o.openings} openings of {o.book} and {o.openings * o.turns} page turns in {time.time() - began:.0f} s")
print(f"The display does {1e9 / moving:.1f} Hz while a page moves.")
print(f"{'':10}{'runs':>6}{'frames':>8}{'one refresh':>13}{'two':>6}{'longer':>8}{'longest':>9}")
every = [g for row in total.values() for g in row["gaps"]]
for kind, row in [*total.items(), ("all", {"runs": len(runs), "gaps": every})]:
    g = row["gaps"]
    one, two = sum(x <= 1 for x in g), sum(x == 2 for x in g)
    print(f"{kind:10}{row['runs']:6}{len(g):8}{100 * one / len(g):12.2f}%{two:6}{len(g) - one - two:8}{max(g):9}")
good = sum(x <= 1 for x in every) >= 0.95 * len(every) and max(every) <= 2
print("PASS" if good else "FAIL", "(at least 95% one refresh after the last, none longer than two)")
sys.exit(not good)
