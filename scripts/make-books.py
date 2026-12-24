#!/usr/bin/env python3
"""Make CBZ files for testing. Same output every run, no real manga involved.

    scripts/make-books.py [folder]        default: books/

Every page shows its number, the side it belongs on, where the spine is, and a
letter in each corner, so a swapped, mirrored or upside-down page is obvious.
Needs rsvg-convert, magick and cwebp on the PATH.
"""
import io
import random
import subprocess
import sys
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

W, H = 1600, 2400
M = 110
INK = "#111"


def run(command, data):
    return subprocess.run(command, input=data, capture_output=True, check=True).stdout


# ---------- drawing ----------

def tone(name, size, radius, dot, ground="none"):
    """A 45 degree screentone as an upright tile: rotated tiles take seconds a page to draw."""
    spots = [(0, 0), (size, 0), (0, size), (size, size), (size / 2, size / 2)]
    circles = "".join(f'<circle cx="{x}" cy="{y}" r="{radius}" fill="{dot}"/>' for x, y in spots)
    return f'<pattern id="{name}" width="{size}" height="{size}" patternUnits="userSpaceOnUse"><rect width="{size}" height="{size}" fill="{ground}"/>{circles}</pattern>'


DEFS = f"""<defs>{tone("dots", 20, 3.4, INK)}{tone("fine", 12, 1.7, INK)}{tone("heavy", 20, 3.6, "#fff", INK)}
<linearGradient id="fade" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff"/><stop offset="1" stop-color="#777"/></linearGradient>
</defs>"""


def cat(x, y, size, black, mood):
    """A small cat, so the pages have somebody in them."""
    fur, line = (INK, "#fff") if black else ("#fff", INK)
    s = size / 100
    eye = {
        "calm": '<path d="M-26 -4q9 10 18 0M8 -4q9 10 18 0" fill="none" stroke-width="5"/>',
        "wide": '<circle cx="-17" cy="-4" r="10" fill="#fff"/><circle cx="17" cy="-4" r="10" fill="#fff"/><circle cx="-15" cy="-3" r="4" fill="#111"/><circle cx="19" cy="-3" r="4" fill="#111"/>',
        "cross": '<path d="M-28 -12l18 8M28 -12l-18 8" stroke-width="6"/><circle cx="-16" cy="2" r="4"/><circle cx="16" cy="2" r="4"/>',
    }[mood]
    return f"""<g transform="translate({x} {y}) scale({s})" stroke="{INK}" stroke-width="5" stroke-linejoin="round" stroke-linecap="round">
<path d="M46 118q58 -14 40 -66q-8 -20 -24 -8" fill="none" stroke="{fur if black else INK}" stroke-width="{16 if black else 5}"/>
<path d="M-44 130q-14 -84 44 -92q58 8 44 92z" fill="{fur}"/>
<path d="M-50 4l-6 -62l34 26q22 -8 44 0l34 -26l-6 62q0 44 -50 46q-50 -2 -50 -46z" fill="{fur}"/>
<g stroke="{line}" fill="{line}">{eye}<path d="M-5 12h10l-5 7z"/><path d="M0 19q-8 12 -16 3M0 19q8 12 16 3" fill="none" stroke-width="4"/>
<path d="M-36 14l-34 -6M-36 22l-34 6M36 14l34 -6M36 22l34 6" stroke="{INK}" stroke-width="3"/></g></g>"""


def bubble(x, y, rx, ry, words, tail):
    lines = "".join(
        f'<text x="{x + (len(words) - 1) * 27 - i * 54}" y="{y - (len(w) - 1) * 25 + 16 + j * 50}" font-size="46" text-anchor="middle" font-family="Hiragino Mincho ProN" font-weight="600">{c}</text>'
        for i, w in enumerate(words)
        for j, c in enumerate(w)
    )
    return f'<path d="M{x - 26} {y + ry * 0.8}L{x + tail} {y + ry * 1.5}L{x + 26} {y + ry * 0.8}z" fill="#fff" stroke="{INK}" stroke-width="7"/><ellipse cx="{x}" cy="{y}" rx="{rx}" ry="{ry}" fill="#fff" stroke="{INK}" stroke-width="7"/><path d="M{x - 23} {y + ry * 0.78}L{x + 23} {y + ry * 0.78}" stroke="#fff" stroke-width="12"/>{lines}'


def halftone(r, x, y, w, h, up):
    """Dots that grow down the panel: shows moire and banding."""
    out, step = [], 22
    for row in range(int(h / step) + 1):
        t = row * step / h
        radius = (1 - t if up else t) * 13
        if radius < 0.8:
            continue
        shift = step / 2 if row % 2 else 0
        out += [f'<circle cx="{x + c * step + shift:.0f}" cy="{y + row * step}" r="{radius:.1f}"/>' for c in range(int(w / step) + 1)]
    return f'<g fill="{INK}">{"".join(out)}</g>'


def speed(r, x, y, w, h):
    cx, cy, far = x + w * r.uniform(0.35, 0.65), y + h * r.uniform(0.4, 0.6), w + h
    out = []
    for i in range(150):
        turn = f"rotate({i * 2.4 + r.uniform(-1, 1):.2f} {cx:.0f} {cy:.0f})"
        near = min(w, h) * r.uniform(0.34, 0.6)
        out.append(f'<path d="M{cx + near:.0f} {cy:.0f}L{cx + far:.0f} {cy - r.uniform(4, 20):.0f}v{r.uniform(8, 34):.0f}z" transform="{turn}"/>')
    return f'<g fill="{INK}">{"".join(out)}</g>', cx, cy


def city(r, x, y, w, h):
    out = [f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="#1b1b1b"/><circle cx="{x + w * 0.76:.0f}" cy="{y + h * 0.24:.0f}" r="{min(w, h) * 0.13:.0f}" fill="#fff"/>']
    left = x
    while left < x + w:
        wide, tall = r.randint(70, 170), h * r.uniform(0.25, 0.62)
        out.append(f'<rect x="{left}" y="{y + h - tall:.0f}" width="{wide}" height="{tall:.0f}" fill="#000" stroke="#fff" stroke-width="3"/>')
        out += [
            f'<rect x="{left + a}" y="{y + h - tall + b:.0f}" width="14" height="22" fill="#fff"/>'
            for a in range(18, wide - 24, 32)
            for b in range(24, int(tall) - 20, 44)
            if r.random() < 0.4
        ]
        left += wide
    return "".join(out)


def hills(r, x, y, w, h):
    out = [f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="url(#fade)"/>']
    for depth, fill in enumerate(("url(#fine)", "url(#dots)", "url(#heavy)")):
        base = y + h * (0.45 + depth * 0.18)
        points = [f"{x + w * i / 7:.0f},{base + r.uniform(-0.12, 0.1) * h:.0f}" for i in range(8)]
        shape = f"{x},{y + h} {' '.join(points)} {x + w},{y + h}"
        out.append(f'<polygon points="{shape}" fill="#fff"/><polygon points="{shape}" fill="{fill}" stroke="{INK}" stroke-width="6"/>')
    return "".join(out)


WORDS = [["ねこ", "だ！"], ["どこ？"], ["ついて", "きて"], ["…"], ["本が", "いっぱい"], ["まって！"], ["よむ？"], ["つぎへ"]]


def scene(r, x, y, w, h):
    small = min(w, h)
    kind = r.choice(["speed", "city", "hills", "tone", "tone", "rain"])
    who = cat(x + w * 0.5, y + h * 0.56, small * 0.34, r.random() < 0.5, r.choice(["calm", "wide", "cross"]))
    say = bubble(x + w * r.choice([0.2, 0.8]), y + h * 0.27, 96, min(150, h * 0.2), r.choice(WORDS), r.choice([-40, 40]))
    if kind == "speed":
        lines, cx, cy = speed(r, x, y, w, h)
        return lines + cat(cx, cy - small * 0.06, small * 0.3, True, "wide")
    if kind == "city":
        return city(r, x, y, w, h) + cat(x + w * 0.3, y + h * 0.52, small * 0.24, False, "calm")
    if kind == "hills":
        return hills(r, x, y, w, h) + say
    if kind == "tone":
        return halftone(r, x, y, w, h, r.random() < 0.5) + who + say
    rain = "".join(f'<path d="M{x + r.uniform(0, w):.0f} {y + r.uniform(-60, h):.0f}l-26 120"/>' for _ in range(90))
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="url(#fine)"/><g stroke="{INK}" stroke-width="4">{rain}</g>{who}{say}'


LAYOUTS = [
    [(0, 0, 1, 0.34), (0.42, 0.34, 0.58, 0.33), (0, 0.34, 0.42, 0.33), (0, 0.67, 1, 0.33)],
    [(0.5, 0, 0.5, 0.42), (0, 0, 0.5, 0.42), (0, 0.42, 1, 0.58)],
    [(0, 0, 1, 0.55), (0.62, 0.55, 0.38, 0.45), (0, 0.55, 0.62, 0.45)],
    [(0.36, 0, 0.64, 0.3), (0, 0, 0.36, 0.3), (0, 0.3, 1, 0.36), (0.55, 0.66, 0.45, 0.34), (0, 0.66, 0.55, 0.34)],
    [(0, 0, 1, 1)],
]


def panels(r, x0, y0, w0, h0):
    out, gap = [], 15
    for i, (px, py, pw, ph) in enumerate(r.choice(LAYOUTS)):
        x, y, w, h = x0 + px * w0 + gap, y0 + py * h0 + gap, pw * w0 - 2 * gap, ph * h0 - 2 * gap
        box = f'x="{x:.0f}" y="{y:.0f}" width="{w:.0f}" height="{h:.0f}"'
        out.append(f'<clipPath id="p{i}"><rect {box}/></clipPath><rect {box} fill="#fff"/><g clip-path="url(#p{i})">{scene(r, round(x), round(y), round(w), round(h))}</g><rect {box} fill="none" stroke="{INK}" stroke-width="9"/>')
    return "".join(out)


def corners(w):
    spots = [("A", 34, 64, "start"), ("B", w - 34, 64, "end"), ("C", 34, H - 30, "start"), ("D", w - 34, H - 30, "end")]
    return "".join(f'<text x="{x}" y="{y}" text-anchor="{a}" font-size="52" font-weight="bold" font-family="Helvetica">{c}</text>' for c, x, y, a in spots)


def number(x, text, size=560):
    style = f'x="{x}" y="{H * 0.5 + size * 0.35:.0f}" font-size="{size}" text-anchor="middle" font-family="Helvetica" font-weight="bold"'
    return f'<text {style} stroke="#fff" stroke-width="64" stroke-linejoin="round" fill="#fff">{text}</text><text {style} fill="{INK}">{text}</text>'


def wrap(body, w=W):
    return f'<svg xmlns="http://www.w3.org/2000/svg" width="{w}" height="{H}" viewBox="0 0 {w} {H}">{DEFS}<rect width="{w}" height="{H}" fill="#fbfaf7"/>{body}</svg>'


def page_svg(title, n, side, seed):
    """side is the half of the open book this page belongs on."""
    r = random.Random(f"{title}/{n}/{seed}")
    spine = "RIGHT" if side == "LEFT" else "LEFT"
    x = W - 26 if spine == "RIGHT" else 26
    foot = f'<text x="{W / 2}" y="{H - 34}" text-anchor="middle" font-size="40" font-family="Helvetica" font-weight="bold">{title}  ·  page {n}  ·  {side} side  ·  spine on the {spine.lower()}</text>'
    fold = f'<path d="M{x} 130V{H - 130}" stroke="{INK}" stroke-width="10" stroke-dasharray="44 26"/>'
    return wrap(panels(r, M, M, W - 2 * M, H - 2 * M) + number(W / 2, n) + corners(W) + fold + foot)


def wide_svg(title, n):
    r = random.Random(f"{title}/wide/{n}")
    foot = f'<text x="{W}" y="{H - 34}" text-anchor="middle" font-size="40" font-family="Helvetica" font-weight="bold">{title}  ·  page {n}  ·  one wide picture across both sides</text>'
    band = f'<path d="M{M} {H * 0.72}Q{W} {H * 0.5} {2 * W - M} {H * 0.72}" fill="none" stroke="{INK}" stroke-width="40"/><path d="M{M} {H * 0.76}Q{W} {H * 0.54} {2 * W - M} {H * 0.76}" fill="none" stroke="#fff" stroke-width="12"/>'
    return wrap(panels(r, M, M, 2 * W - 2 * M, H - 2 * M) + band + number(W * 0.5, n) + number(W * 1.5, n) + corners(2 * W) + foot, 2 * W)


def cover_svg(title, line, right_to_left):
    r = random.Random(f"{title}/cover")
    spine = f'<rect x="{W - 90 if right_to_left else 0}" width="90" height="{H}" fill="#fff" opacity="0.16"/>'
    dots = "".join(
        f'<circle cx="{r.uniform(0, W):.0f}" cy="{r.uniform(0, H):.0f}" r="{r.uniform(2, 6):.1f}" fill="#fff" opacity="{r.uniform(0.3, 1):.2f}"/>' for _ in range(260)
    )
    tone = r.choice(["#20242b", "#3a3a3a", "#5c5a55", "#7a7770", "#15171a"])
    number_ = title.split()[-1]
    return f"""<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}" viewBox="0 0 {W} {H}">{DEFS}<rect width="{W}" height="{H}" fill="{tone}"/>{dots}
<circle cx="{W * 0.5}" cy="{H * 0.6}" r="540" fill="#f4f1ea"/><circle cx="{W * 0.5}" cy="{H * 0.6}" r="540" fill="url(#fine)" opacity="0.35"/>
{cat(W * 0.5, H * 0.6, 620, True, r.choice(["calm", "wide", "cross"]))}
<text x="{W / 2}" y="470" text-anchor="middle" font-size="330" font-weight="600" font-family="Hiragino Mincho ProN" fill="#fff">積読</text>
<text x="{W / 2}" y="640" text-anchor="middle" font-size="96" font-family="Helvetica" font-weight="bold" fill="#fff" letter-spacing="14">TEST BOOK {number_}</text>
<text x="{W / 2}" y="{H - 130}" text-anchor="middle" font-size="58" font-family="Helvetica" fill="#fff">{line}</text>{spine}</svg>"""


# ---------- files ----------

def raster(svg):
    return run(["rsvg-convert", "-f", "png"], svg.encode())


def jpeg(png, *extra):
    return run(["magick", "png:-", "-colorspace", "Gray", *extra, "-quality", "86", "jpg:-"], png)


# magick writes the time into every PNG, so each run made other files, and the app took them for other books.
UNDATED = ["-define", "png:exclude-chunks=date,time"]


def encode(png, kind):
    if kind == "jpg":
        return jpeg(png)
    if kind == "progressive":
        return jpeg(png, "-interlace", "JPEG")
    if kind == "colour":
        return run(["magick", "png:-", "-colorspace", "sRGB", "-type", "TrueColor", "-quality", "88", "jpg:-"], png)
    if kind == "png":
        return run(["magick", "png:-", "-colorspace", "Gray", "-depth", "4", *UNDATED, "png:-"], png)
    if kind == "webp":
        return run(["cwebp", "-quiet", "-q", "82", "-o", "-", "--", "-"], png)
    raise ValueError(kind)


KINDS = ["jpg", "png", "webp", "progressive", "colour"]
SUFFIX = {"jpg": "jpg", "progressive": "jpeg", "colour": "JPG", "png": "png", "webp": "webp"}


class RawName(zipfile.ZipInfo):
    """Stores the name's bytes as they are, the way old Japanese tools did."""

    raw = b""

    def _encodeFilenameFlags(self):
        return self.raw, self.flag_bits & ~0x800


def zipped(entries, shift_jis=False, stored=False):
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w") as z:
        for name, data in entries:
            info = (RawName if shift_jis else zipfile.ZipInfo)(name, (2026, 1, 1, 0, 0, 0))
            if shift_jis:
                info.raw = name.encode("shift_jis")
            info.compress_type = zipfile.ZIP_STORED if stored or not name.endswith((".png", ".xml")) else zipfile.ZIP_DEFLATED
            z.writestr(info, data)
    return buffer.getvalue()


def comic_info(title, manga, extra=""):
    return f'<?xml version="1.0" encoding="utf-8"?>\n<ComicInfo><Title>{title}</Title><Manga>{manga}</Manga>{extra}</ComicInfo>\n'.encode()


def draw(title, count, line, wide=(), right_to_left=True, kinds=KINDS):
    """Cover plus count pages, as (kind, bytes). A page's side assumes the cover stands alone."""
    first, second = ("LEFT", "RIGHT") if right_to_left else ("RIGHT", "LEFT")
    jobs, place = [("jpg" if len(kinds) > 1 else kinds[0], cover_svg(title, line, right_to_left))], 0
    for n in range(1, count + 1):
        kind = kinds[n % len(kinds)]
        if n in wide:
            place += place % 2 == 0  # a wide page starts on the right-hand page of a spread
            jobs.append((kind, wide_svg(title, n)))
            place += 2
        else:
            jobs.append((kind, page_svg(title, n, second if place % 2 else first, 0)))
            place += 1
    with ThreadPoolExecutor(12) as pool:
        return list(pool.map(lambda job: (job[0], encode(raster(job[1]), job[0])), jobs))


def named(pages, pattern):
    return [(pattern.format(n=i, ext=SUFFIX[kind]), data) for i, (kind, data) in enumerate(pages)]


def book_01():
    return zipped(named(draw("Test 01", 24, "24 pages, right to left"), "{n}.{ext}"))


def book_02():
    pages = named(draw("Test 02", 13, "odd page count"), "page {n}.{ext}")
    return zipped(pages + [("ComicInfo.xml", comic_info("Odd count", "YesAndRightToLeft"))])


def book_03():
    # page 6 falls on the start of a spread, page 10 doesn't
    return zipped(named(draw("Test 03", 14, "wide pictures at pages 6 and 10", wide=(6, 10)), "chapter 1/{n:03}.{ext}"))


def book_04():
    hurt = {3: lambda d: d[: len(d) // 3], 5: lambda d: b"", 8: lambda d: b"this is not a picture\n" * 40, 10: lambda d: d[:400] + bytes(4000) + d[4400:]}
    pages = named(draw("Test 04", 12, "pages 3, 5, 8 and 10 are damaged"), "{n:02}.{ext}")
    pages = [(name, hurt[i](data) if i in hurt else data) for i, (name, data) in enumerate(pages)]
    junk = [("__MACOSX/._01.jpg", b"\0\5\26\7"), (".DS_Store", b"\0\0\0\1Bud1"), ("Thumbs.db", b"\xd0\xcf\x11\xe0"), ("notes.txt", b"not a page")]
    return zipped(pages + junk)


def book_05():
    whole = zipped(named(draw("Test 05", 10, "the file stops half way"), "{n}.{ext}"))
    return whole[: len(whole) * 6 // 10]


def book_06():
    return b"this is not a zip file\n" * 200


def book_07():
    return zipped(named(draw("Test 07", 10, "Shift-JIS file names"), "第一話　猫/ページ{n}.{ext}"), shift_jis=True)


def book_08():
    pages = named(draw("Test 08", 16, "left to right", right_to_left=False), "{n}.{ext}")
    return zipped(pages + [("ComicInfo.xml", comic_info("Left to right", "No"))])


def book_09():
    return zipped(named(draw("Test 09", 200, "200 pages", kinds=["jpg"]), "{n}.{ext}"), stored=True)


# Every kind of file a scan can come in. The label is printed on the page.
AWKWARD = [
    ("jpg", "CMYK", ["-colorspace", "CMYK", "-quality", "88", "jpg:-"]),
    ("jpg", "turned by its EXIF tag", ["-colorspace", "Gray", "-rotate", "-90", "-quality", "88", "jpg:-"]),
    ("png", "16 bit grey", ["-colorspace", "Gray", "-depth", "16", "png:-"]),
    ("png", "interlaced", ["-colorspace", "Gray", "-interlace", "PNG", "png:-"]),
    ("png", "palette", ["-colors", "16", "png8:-"]),
    ("png", "1 bit", ["-monochrome", "png:-"]),
    ("png", "transparent paper", ["-transparent", "white", "png32:-"]),
    ("webp", "lossless WebP", ["-define", "webp:lossless=true", "webp:-"]),
    ("gif", "GIF", ["-colorspace", "Gray", "gif:-"]),
    ("bmp", "BMP", ["-type", "TrueColor", "bmp3:-"]),
    ("avif", "AVIF, Android 12 and later", ["-quality", "60", "avif:-"]),
    ("heic", "HEIC", ["-quality", "60", "heic:-"]),
    ("jxl", "JPEG XL, not on Android", ["-quality", "80", "jxl:-"]),
]

# The part of a JPEG that says "turn me a quarter to the right". magick doesn't write it.
TURNED = b"\xff\xe1\0\x22Exif\0\0MM\0\x2a\0\0\0\x08\0\x01\x01\x12\0\x03\0\0\0\x01\0\x06\0\0\0\0\0\0"


def book_10():
    def page(n, ext, label, how):
        svg = page_svg(f"Test 10  ·  {label}", n, "RIGHT" if n % 2 == 0 else "LEFT", 0)
        data = run(["magick", "png:-", *UNDATED, *how], raster(svg))
        return f"{n}.{ext}", data[:2] + TURNED + data[2:] if "EXIF" in label else data

    with ThreadPoolExecutor(12) as pool:
        pages = list(pool.map(lambda job: page(job[0], *job[1]), enumerate(AWKWARD, 1)))
    return zipped([("0.jpg", jpeg(raster(cover_svg("Test 10", "every kind of picture", True))))] + pages)


def book_11():
    # In Shift-JIS, 表 holds the byte of a backslash, and Android reads 上 and 下 as the same broken name.
    names = ["表紙", "第1話/上", "第1話/下", "第2話/1", "第2話/2", "第2話/10", "第10話/1", "第10.5話/1", "第11話/1"]
    drawn = draw("Test 11", len(names) - 1, "chapters 1, 2, 10, 10.5 and 11")
    pages = [(f"{name}.{SUFFIX[kind]}", data) for name, (kind, data) in zip(names, drawn)]
    random.Random(11).shuffle(pages)
    return zipped(pages, shift_jis=True)


BOOKS = {
    "Test 01 - plain": book_01,
    "Test 02 - odd count": book_02,
    "Test 03 - wide pages": book_03,
    "Test 04 - damaged pages": book_04,
    "Test 05 - cut off archive": book_05,
    "Test 06 - not an archive": book_06,
    "Test 07 - Shift-JIS names": book_07,
    "Test 08 - left to right": book_08,
    "Test 09 - long": book_09,
    "Test 10 - every kind of picture": book_10,
    "Test 11 - names": book_11,
}


def main(out):
    """Only draws what is missing or older than this script."""
    out.mkdir(parents=True, exist_ok=True)
    for name, make in BOOKS.items():
        path = out / f"{name}.cbz"
        if not path.exists() or path.stat().st_mtime < Path(__file__).stat().st_mtime:
            path.write_bytes(make())
        print(f"{path.stat().st_size / 1e6:7.1f} MB  {path.name}", flush=True)


if __name__ == "__main__":
    main(Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "books")
