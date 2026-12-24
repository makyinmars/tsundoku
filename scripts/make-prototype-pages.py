#!/usr/bin/env python3
"""Draws the covers and pages the page-turn prototype bundles. Needs rsvg-convert and magick.

    scripts/make-prototype-pages.py
"""
import importlib.util
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

root = Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location("books", root / "scripts/make-books.py")
books = importlib.util.module_from_spec(spec)
spec.loader.exec_module(books)

COVERS, PAGES = 14, 48
shelf = root / "app/assets/covers"
bundle = root / "app/modules/book/android/src/main/assets/proto"


def save(svg, size, quality, *paths):
    picture = books.run(["magick", "png:-", "-resize", size, "-colorspace", "Gray", "-quality", quality, "jpg:-"], books.raster(svg))
    for path in paths:
        path.write_bytes(picture)


def cover(n):
    svg = books.cover_svg(f"Prototype {n:02}", "48 pages, right to left", True)
    save(svg, "480x720", "86", shelf / f"{n:02}.jpg", bundle / f"cover-{n:02}.jpg")


def page(n):
    svg = books.page_svg("Prototype", n, "LEFT" if n % 2 else "RIGHT", 0)
    save(svg, "800x1200", "76", bundle / f"page-{n:02}.jpg")


for folder in (shelf, bundle):
    folder.mkdir(parents=True, exist_ok=True)
with ThreadPoolExecutor(12) as pool:
    list(pool.map(cover, range(1, COVERS + 1)))
    list(pool.map(page, range(1, PAGES + 1)))
print(sum(f.stat().st_size for f in bundle.iterdir()) // 1024, "KB in", bundle.relative_to(root))
