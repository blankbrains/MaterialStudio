#!/usr/bin/env python3
"""生成模板封面、示例素材与种子结果图（纯色渐变 + 几何图形，零第三方依赖，全部原创）。

输出目录：backend/src/main/resources/static/demo/{covers,samples,results}
用法：python scripts/generate-demo-assets.py
"""
from __future__ import annotations

import os
import struct
import zlib

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEMO = os.path.join(ROOT, "backend", "src", "main", "resources", "static", "demo")

# 5x7 像素字体（仅大写字母、数字与少量符号），用于封面文字
FONT = {
    "A": ["01110", "10001", "10001", "11111", "10001", "10001", "10001"],
    "B": ["11110", "10001", "10001", "11110", "10001", "10001", "11110"],
    "C": ["01110", "10001", "10000", "10000", "10000", "10001", "01110"],
    "D": ["11110", "10001", "10001", "10001", "10001", "10001", "11110"],
    "E": ["11111", "10000", "10000", "11110", "10000", "10000", "11111"],
    "F": ["11111", "10000", "10000", "11110", "10000", "10000", "10000"],
    "G": ["01110", "10001", "10000", "10111", "10001", "10001", "01110"],
    "H": ["10001", "10001", "10001", "11111", "10001", "10001", "10001"],
    "I": ["11111", "00100", "00100", "00100", "00100", "00100", "11111"],
    "J": ["00111", "00010", "00010", "00010", "00010", "10010", "01100"],
    "K": ["10001", "10010", "10100", "11000", "10100", "10010", "10001"],
    "L": ["10000", "10000", "10000", "10000", "10000", "10000", "11111"],
    "M": ["10001", "11011", "10101", "10101", "10001", "10001", "10001"],
    "N": ["10001", "11001", "10101", "10011", "10001", "10001", "10001"],
    "O": ["01110", "10001", "10001", "10001", "10001", "10001", "01110"],
    "P": ["11110", "10001", "10001", "11110", "10000", "10000", "10000"],
    "Q": ["01110", "10001", "10001", "10001", "10101", "10010", "01101"],
    "R": ["11110", "10001", "10001", "11110", "10100", "10010", "10001"],
    "S": ["01111", "10000", "10000", "01110", "00001", "00001", "11110"],
    "T": ["11111", "00100", "00100", "00100", "00100", "00100", "00100"],
    "U": ["10001", "10001", "10001", "10001", "10001", "10001", "01110"],
    "V": ["10001", "10001", "10001", "10001", "10001", "01010", "00100"],
    "W": ["10001", "10001", "10001", "10101", "10101", "11011", "10001"],
    "X": ["10001", "10001", "01010", "00100", "01010", "10001", "10001"],
    "Y": ["10001", "10001", "01010", "00100", "00100", "00100", "00100"],
    "Z": ["11111", "00001", "00010", "00100", "01000", "10000", "11111"],
    "0": ["01110", "10001", "10011", "10101", "11001", "10001", "01110"],
    "1": ["00100", "01100", "00100", "00100", "00100", "00100", "01110"],
    "2": ["01110", "10001", "00001", "00110", "01000", "10000", "11111"],
    "3": ["11110", "00001", "00001", "01110", "00001", "00001", "11110"],
    "4": ["00010", "00110", "01010", "10010", "11111", "00010", "00010"],
    "5": ["11111", "10000", "11110", "00001", "00001", "10001", "01110"],
    "6": ["00110", "01000", "10000", "11110", "10001", "10001", "01110"],
    "7": ["11111", "00001", "00010", "00100", "01000", "01000", "01000"],
    "8": ["01110", "10001", "10001", "01110", "10001", "10001", "01110"],
    "9": ["01110", "10001", "10001", "01111", "00001", "00010", "01100"],
    "-": ["00000", "00000", "00000", "11111", "00000", "00000", "00000"],
    " ": ["00000"] * 7,
}


def lerp(a, b, t):
    return int(a + (b - a) * t)


def make_canvas(w, h, c1, c2, diagonal=True):
    """返回像素列表 rows[y][x] = (r,g,b)。"""
    px = [[None] * w for _ in range(h)]
    for y in range(h):
        for x in range(w):
            t = (x + y) / (w + h) if diagonal else y / max(1, h - 1)
            px[y][x] = (lerp(c1[0], c2[0], t), lerp(c1[1], c2[1], t), lerp(c1[2], c2[2], t))
    return px


def fill_rect(px, x0, y0, w, h, color, alpha=1.0):
    hh, ww = len(px), len(px[0])
    for y in range(max(0, y0), min(hh, y0 + h)):
        row = px[y]
        for x in range(max(0, x0), min(ww, x0 + w)):
            r, g, b = row[x]
            row[x] = (lerp(r, color[0], alpha), lerp(g, color[1], alpha), lerp(b, color[2], alpha))


def fill_circle(px, cx, cy, radius, color, alpha=1.0):
    hh, ww = len(px), len(px[0])
    r2 = radius * radius
    for y in range(max(0, cy - radius), min(hh, cy + radius + 1)):
        dy = y - cy
        for x in range(max(0, cx - radius), min(ww, cx + radius + 1)):
            dx = x - cx
            if dx * dx + dy * dy <= r2:
                r, g, b = px[y][x]
                px[y][x] = (lerp(r, color[0], alpha), lerp(g, color[1], alpha), lerp(b, color[2], alpha))


def draw_text(px, x, y, text, scale, color, alpha=1.0):
    cx = x
    for ch in text.upper():
        glyph = FONT.get(ch)
        if glyph is None:
            cx += 6 * scale
            continue
        for gy, line in enumerate(glyph):
            for gx, bit in enumerate(line):
                if bit == "1":
                    fill_rect(px, cx + gx * scale, y + gy * scale, scale, scale, color, alpha)
        cx += 6 * scale


def write_png(path, px):
    h, w = len(px), len(px[0])
    raw = bytearray()
    for row in px:
        raw.append(0)
        for (r, g, b) in row:
            raw.extend((max(0, min(255, r)), max(0, min(255, g)), max(0, min(255, b))))

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(bytes(raw), 9))
    png += chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


PALETTES = {
    "demo-postcard":       ((24, 78, 126), (240, 170, 90)),
    "demo-xmas-card":      ((120, 20, 30), (30, 90, 50)),
    "demo-pet-avatar":     ((228, 190, 140), (150, 100, 60)),
    "demo-wedding-invite": ((236, 226, 220), (176, 140, 150)),
    "demo-sea-journal":    ((18, 96, 150), (120, 200, 220)),
    "demo-couple-frame":   ((60, 40, 80), (200, 120, 140)),
}


def gen_cover(tid, seed=0):
    c1, c2 = PALETTES[tid]
    px = make_canvas(600, 400, c1, c2)
    # 装饰：圆形 + 色带 + 文字
    fill_circle(px, 420 + seed * 18, 130, 90, (255, 255, 255), 0.18)
    fill_circle(px, 180, 300 - seed * 12, 60, (255, 255, 255), 0.12)
    fill_rect(px, 0, 300, 600, 100, (10, 12, 16), 0.62)
    label = tid.replace("demo-", "").replace("-", " ").upper()
    draw_text(px, 36, 322, label[:16], 5, (255, 255, 255), 0.95)
    draw_text(px, 36, 370, "MATERIAL STUDIO", 2, (163, 196, 55), 0.95)
    write_png(os.path.join(DEMO, "covers", tid + ".png"), px)


def gen_sample(tid, seed=0):
    c1, c2 = PALETTES[tid]
    px = make_canvas(800, 600, c2, c1)
    fill_circle(px, 200 + seed * 30, 180, 110, (255, 255, 255), 0.22)
    fill_circle(px, 560, 420, 150, (0, 0, 0), 0.16)
    fill_rect(px, 0, 500, 800, 100, (10, 12, 16), 0.5)
    draw_text(px, 28, 522, ("SAMPLE " + str(seed + 1)), 5, (255, 255, 255), 0.92)
    write_png(os.path.join(DEMO, "samples", tid + ".png"), px)


def gen_seed_result(task_id, tid, label, seed=0):
    c1, c2 = PALETTES[tid]
    px = make_canvas(1200, 800, c1, c2)
    fill_circle(px, 900 - seed * 40, 260, 180, (255, 255, 255), 0.2)
    fill_circle(px, 300, 560, 140, (0, 0, 0), 0.16)
    fill_rect(px, 0, 576, 1200, 224, (0, 0, 0), 0.55)
    draw_text(px, 48, 610, label[:18], 7, (255, 255, 255), 0.96)
    draw_text(px, 48, 700, "SEED RESULT #" + str(task_id), 4, (163, 196, 55), 0.95)
    write_png(os.path.join(DEMO, "results", "seed-%d.png" % task_id), px)


def main():
    for i, tid in enumerate(PALETTES):
        gen_cover(tid, i)
        gen_sample(tid, i)
    gen_seed_result(1001, "demo-xmas-card", "MERRY CHRISTMAS", 0)
    gen_seed_result(1003, "demo-pet-avatar", "MY PET AVATAR", 1)
    gen_seed_result(1004, "demo-sea-journal", "SEA JOURNAL", 2)
    print("generated covers/samples/seed results under", DEMO)


if __name__ == "__main__":
    main()
