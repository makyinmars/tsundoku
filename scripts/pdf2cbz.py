#!/usr/bin/env python3
"""Turns PDFs of scanned manga into CBZ files, the only kind of book that Tsundoku opens.

  scripts/pdf2cbz.py FOLDER book.pdf...      writes a CBZ for each PDF into FOLDER
  scripts/pdf2cbz.py --tablet book.pdf...    copies the CBZ files to Download/Tsundoku on the connected tablet instead

For the tablet it takes one book at a time and keeps nothing on the Mac, so a big collection needs little room here. Books
that are on the tablet already are skipped, so it can simply be started again after it was stopped.

A PDF whose pages are one JPEG each gives exactly those JPEGs, not one pixel changed. Any other would have to be drawn, which
takes minutes and is a little less sharp, so it is left out unless you add --draw.

Needs poppler, and adb for the tablet. With several devices connected, set ANDROID_SERIAL to the one you mean.
It can't see text or drawings on top of a picture. None of the 116 volumes it was made for has any."""
import hashlib, pathlib, re, shlex, shutil, subprocess, sys, tempfile, zipfile

HEIGHT = 2400  # of a drawn page
TABLET = "/sdcard/Download/Tsundoku"


class Trouble(Exception): pass


def said(*command):
    done = subprocess.run(command, capture_output=True, text=True)
    if done.returncode: raise Trouble(f"{command[0]}: {(done.stderr or done.stdout).strip()}")
    return done.stdout


def look(pdf):
    """The number of pages, and whether pdfimages can simply take them out: one upright JPEG on each, as large as the page."""
    info = said("pdfinfo", "-f", "1", "-l", "100000", pdf)
    sizes = [(float(w), float(h)) for w, h in re.findall(r"^Page +\d+ size: +(\S+) x (\S+)", info, re.M)]
    # page num type width height color comp bpc enc interp object ID x-ppi y-ppi size ratio
    found = [line.split() for line in said("pdfimages", "-list", pdf).splitlines()[2:]]
    fills = lambda pixels, ppi, points: abs(pixels * 72 / ppi / points - 1) < 0.02
    plain = [(int(p[0]), p[2], p[8]) for p in found] == [(i + 1, "image", "jpeg") for i in range(len(sizes))]
    turned = re.search(r"^Page +\d+ rot: +[^0\s]", info, re.M)
    return len(sizes), plain and not turned and all(
        fills(int(p[3]), int(p[12]), w) and fills(int(p[4]), int(p[13]), h) for p, (w, h) in zip(found, sizes))


def upright(jpeg):
    """Turns the Exif part into a comment. A PDF ignores its "turn me", Android doesn't: page 79 of volume 104 has one."""
    b, p = bytearray(jpeg), 2
    while p + 3 < len(b) and b[p] == 0xFF and b[p + 1] != 0xDA:
        if b[p + 1] == 0xE1: b[p + 1] = 0xFE
        p += 2 + b[p + 2] * 256 + b[p + 3]
    return bytes(b)


def convert(pdf, pages, plain, cbz):
    take = ["pdfimages", "-all"] if plain else ["pdftoppm", "-jpeg", "-jpegopt", "quality=92", "-scale-to-x", "-1", "-scale-to-y", str(HEIGHT)]
    with tempfile.TemporaryDirectory() as folder:
        said(*take, pdf, f"{folder}/p")
        files = sorted(pathlib.Path(folder).iterdir(), key=lambda f: int(f.stem.split("-")[1]))
        if len(files) != pages: raise Trouble(f"{len(files)} pictures for {pages} pages")
        with zipfile.ZipFile(cbz, "w") as z:
            for i, file in enumerate(files, 1): z.writestr(f"{i}.jpg", upright(file.read_bytes()))


def tablet(*command):
    return said("adb", "shell", " ".join(shlex.quote(c) for c in command))


def send(cbz):
    """A book has its real name on the tablet only once all of it is there. Android's file picker has to be told of it."""
    there = f"{TABLET}/{cbz.name}"
    said("adb", "push", str(cbz), f"{there}.part")
    with cbz.open("rb") as f: sent = hashlib.file_digest(f, "sha256").hexdigest()
    if tablet("sha256sum", f"{there}.part").split()[0] != sent: raise Trouble(f"{cbz.name} was damaged on its way to the tablet")
    tablet("mv", f"{there}.part", there)
    tablet("content", "call", "--uri", "content://media", "--method", "scan_file", "--arg", there)


def main(arguments):
    draw = "--draw" in arguments
    pdfs = [pathlib.Path(a) for a in arguments if a.lower().endswith(".pdf")]
    places = [a for a in arguments if not a.lower().endswith(".pdf") and a != "--draw"]
    if len(places) != 1 or not pdfs: sys.exit(__doc__)
    place, = places
    if place == "--tablet":
        tablet("mkdir", "-p", TABLET)
        have = set(tablet("ls", TABLET).splitlines())
    else:
        have = {f.name for f in pathlib.Path(place).iterdir()}
    left = 0
    for i, pdf in enumerate(pdfs, 1):
        say = lambda what: print(f"{i}/{len(pdfs)}  {pdf.stem}: {what}", flush=True)
        if f"{pdf.stem}.cbz" in have:
            say("is there already")
            continue
        with tempfile.TemporaryDirectory() as folder:
            made = pathlib.Path(folder, f"{pdf.stem}.cbz")
            try:
                pages, plain = look(str(pdf))
                if not plain and not draw: raise Trouble("its pages are not one JPEG each (--draw)")
                convert(str(pdf), pages, plain, made)
            except Trouble as why:
                say(f"LEFT OUT, {why}")
                left += 1
                continue
            if place == "--tablet": send(made)
            else: shutil.move(made, place)
        say(f"{pages} pages" + ("" if plain else f", drawn {HEIGHT} pixels high"))
    if left: sys.exit(f"{left} of {len(pdfs)} left out")


if __name__ == "__main__":
    try: main(sys.argv[1:])
    except Trouble as why: sys.exit(str(why))
