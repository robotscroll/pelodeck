"""Run with Python 3 and Pillow from any working directory."""
import json
import re
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent


def check(condition, message):
    if not condition:
        raise ValueError(message)


def validate(folder):
    catalog = folder / "catalog.json"
    check(not catalog.is_symlink() and catalog.stat().st_size <= 512000, "Invalid catalog file")
    rows = json.loads(catalog.read_text(encoding="utf-8"))
    check(type(rows) is list and len(rows) <= 300, "Expected a list of up to 300 profiles")
    used = set()
    for index, row in enumerate(rows, 1):
        label = f"Profile {index}"
        limits = {"name": 60, "welcome": 200, "classes": 320}
        check(type(row) is dict and set(row) - {"introVideos"} == set(limits) | {"channel"},
              f"{label}: check field names")
        for field, limit in limits.items():
            value = row[field]
            check(isinstance(value, str) and value.strip() and value.isprintable()
                  and len(value.encode("utf-16-le")) <= 2 * limit,
                  f"{label}: {field} must be plain text, 1 to {limit} characters")
        match = re.fullmatch(r"https://www\.youtube\.com/channel/(UC[\w-]{22})",
                             row["channel"], re.ASCII)
        check(match, f"{label}: use the canonical YouTube channel URL")
        channel = match[1]
        check(channel not in used, f"{label}: duplicate channel")
        used.add(channel)
        videos = row.get("introVideos", [])
        check(type(videos) is list and len(videos) <= 2 and len(set(videos)) == len(videos),
              f"{label}: use up to two unique intro videos")
        for video in videos:
            check(re.fullmatch(r"https://www\.youtube\.com/watch\?v=[\w-]{11}", video, re.ASCII),
                  f"{label}: invalid intro link")
        cover = folder / "covers" / (channel + ".jpg")
        check(not cover.is_symlink() and cover.is_file() and cover.stat().st_size <= 512000,
              f"{label}: missing or oversized cover {cover.name}")
        with Image.open(cover, formats=["JPEG"]) as image:
            check(image.size == (1280, 720), f"{label}: use 1280 × 720 JPEG")
            check(not image.getexif(), f"{label}: remove EXIF metadata")
            image.load()
    check({p.name for p in (folder / "covers").iterdir()} - {".gitkeep"} ==
          {channel + ".jpg" for channel in used}, "Unexpected file in covers/")
    print(f"Validated {len(rows)} instructor profiles")


if __name__ == "__main__":
    validate(root)
