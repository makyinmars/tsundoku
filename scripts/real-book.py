#!/usr/bin/env python3
"""PROTOTYPE: puts one of my own volumes on the prototype's shelf.

  uv run --with pillow scripts/real-book.py volume.pdf 15 [adb serial]

Takes the pages out of a PDF that has one picture per page and writes each under the number that the reader knows it by:
1 is the first left page, then 2 is right and 3 is left, and so on. A double page is cut in half and always starts on the
right. A missing number is blank paper. The first page becomes the cover, 000.

For a device, every page gets the exact size it has on that screen. Android would scale it otherwise, and that puts a
grid into grey tones. The real app is to do this itself, so here the pages come up a little sooner than they will there.

The pictures go to evidence/ and app/assets/covers/, which git ignores, and to the app's own folder on the device.
"""
import io, pathlib, shutil, statistics, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from PIL import Image

pdf, number = pathlib.Path(sys.argv[1]).expanduser(), int(sys.argv[2])
serial = sys.argv[3] if len(sys.argv) > 3 else None
root = pathlib.Path(__file__).resolve().parent.parent
out = root / "evidence" / "real" / f"{number:02d}"
shutil.rmtree(out, ignore_errors=True)
out.mkdir(parents=True)


def shown(tall):
    """How big a page is on the device in landscape, as Book.room has it."""
    said = subprocess.run(["adb", "-s", serial, "shell", "wm", "size"], check=True, capture_output=True, text=True).stdout
    high, wide = sorted(map(int, said.split()[-1].split("x")))
    page = min(wide // 2, int(high / tall + 0.5))
    return page, high - 2 * int((high - page * tall) / 2 + 0.5)


def pad(picture, tall, right):
    """The picture on paper of the book's shape, against the spine. Scans of one volume are cut differently, and stretching would show."""
    w, h = picture.size
    if abs(h / w / tall - 1) < 0.006: return picture
    wide, high = (round(h / tall), h) if h / w > tall else (w, round(w * tall))
    edge = picture.crop((w - 3, 0, w, h) if right else (0, 0, 3, h)).convert("L").tobytes()
    dark = statistics.pstdev(edge) < 12 and statistics.mean(edge) < 60
    paper = Image.new(picture.mode, (wide, high), 0 if dark and picture.mode == "L" else "black" if dark else "white")
    paper.paste(picture, (0 if right else wide - w, (high - h) // 2))
    return paper


with tempfile.TemporaryDirectory() as folder:
    subprocess.run(["pdfimages", "-all", str(pdf), f"{folder}/p"], check=True)
    files = sorted(pathlib.Path(folder).iterdir(), key=lambda f: int(f.stem.split("-")[1]))  # 1000 comes after 999, not after 100
    pages = int(next(l for l in subprocess.run(["pdfinfo", str(pdf)], capture_output=True, text=True).stdout.splitlines() if l.startswith("Pages:")).split()[1])
    if len(files) != pages: sys.exit(f"{len(files)} pictures on {pages} pages. Only PDFs with one picture per page work here.")
    sizes = [Image.open(f).size for f in files]
    tall = statistics.median(h / w for w, h in sizes if h >= w)
    size = shown(tall) if serial else None

    n, jobs, doubles = 1, [], []
    for file, (w, h) in zip(files[1:], sizes[1:]):
        if h >= w:
            jobs.append((n, file, None))
            n += 1
        else:
            n += n % 2  # a double page starts on the right
            doubles.append(n // 2)
            jobs += [(n, file, (w // 2, 0, w, h)), (n + 1, file, (0, 0, w // 2, h))]
            n += 2

    def write(job):
        n, file, part = job
        picture = Image.open(file)
        done = pad(picture.crop(part) if part else picture, tall, right=n % 2 == 0)
        if size and done.size != size: done = done.resize(size, Image.LANCZOS)
        if done is picture and file.suffix == ".jpg": shutil.copy(file, out / f"{n:03d}.jpg")
        else: done.save(out / f"{n:03d}.jpg", quality=94, subsampling=0)

    with ThreadPoolExecutor(6) as pool: list(pool.map(write, jobs))
    cover = Image.open(files[0]).convert("RGB")
    (cover.resize(size, Image.LANCZOS) if size else cover).save(out / "000.jpg", quality=94, subsampling=0)
    cover.resize((round(540 / tall), 540), Image.LANCZOS).save(root / "app" / "assets" / "covers" / f"{number:02d}.jpg", quality=92)

leaves = n // 2
megabytes = sum(f.stat().st_size for f in out.iterdir()) / 1e6
print(f"{pdf.name}: {pages} pages, {leaves} leaves, tall {tall:.4f}, {megabytes:.0f} MB. Double pages show at leaf {' '.join(map(str, doubles))}")
print("usual size", statistics.mode(sizes), "made for", size or "any screen", " blank sides", sorted(set(range(1, n)) - {j[0] for j in jobs}))
if serial:
    there = f"/sdcard/Android/data/local.tsundoku/files/real"
    subprocess.run(["adb", "-s", serial, "shell", "rm", "-rf", f"{there}/{number:02d}"], check=True)
    subprocess.run(["adb", "-s", serial, "shell", "mkdir", "-p", there], check=True)
    subprocess.run(["adb", "-s", serial, "push", str(out), f"{there}/"], check=True)
