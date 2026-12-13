"""The store icon (fastlane/metadata/android/en-US/images/icon.png), drawn from the app's own adaptive icon: no binary is
made by hand (CLAUDE.md rule 29). python3 -I tools/fdroid/icon.py <out.png>; test_repo.py checks the committed one.

The 72 dp the launcher shows of the 108 dp icon, in a 512 px circle as Ganimede's store icon: the background colour, then
every path of ic_launcher_foreground.xml in order (fills and strokes, clip-path of their group), 4 rows of samples a pixel
with exact horizontal coverage. Only the path commands the icon uses: M L H V h v A Z.
"""
import math
import os
import re
import struct
import sys
import xml.etree.ElementTree as ET
import zlib

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", ".."))
RES = os.path.join(ROOT, "src", "main", "res")
A = "{http://schemas.android.com/apk/res/android}"
SIZE, VISIBLE, ROWS = 512, 72.0, 4
SCALE = SIZE / VISIBLE
OFFSET = (108 - VISIBLE) / 2


def colour(text):
    v = text.lstrip("#")
    if len(v) == 6:
        v = "FF" + v
    return [int(v[i:i + 2], 16) / 255 for i in (2, 4, 6, 0)]  # r g b a


def arc(x1, y1, rx, ry, large, sweep, x2, y2):
    """SVG endpoint arc (no rotation) as points after (x1, y1)."""
    dx, dy = (x1 - x2) / 2, (y1 - y2) / 2
    lam = (dx / rx) ** 2 + (dy / ry) ** 2
    if lam > 1:
        rx, ry = rx * math.sqrt(lam), ry * math.sqrt(lam)
    num = rx * rx * ry * ry - rx * rx * dy * dy - ry * ry * dx * dx
    k = math.sqrt(max(0.0, num / (rx * rx * dy * dy + ry * ry * dx * dx)))
    if large == sweep:
        k = -k
    cx, cy = k * rx * dy / ry + (x1 + x2) / 2, -k * ry * dx / rx + (y1 + y2) / 2
    a1 = math.atan2((y1 - cy) / ry, (x1 - cx) / rx)
    delta = math.atan2((y2 - cy) / ry, (x2 - cx) / rx) - a1
    if sweep and delta < 0:
        delta += 2 * math.pi
    elif not sweep and delta > 0:
        delta -= 2 * math.pi
    n = max(4, int(abs(delta) * max(rx, ry) * SCALE / 4))  # about 4 px a segment
    return [(cx + rx * math.cos(a1 + delta * i / n), cy + ry * math.sin(a1 + delta * i / n)) for i in range(1, n + 1)]


def subpaths(data):
    """[(points, closed)] in pixels."""
    tokens = re.findall(r"[MLHVAZmlhvaz]|-?[0-9]*\.?[0-9]+(?:e-?[0-9]+)?", data)
    out, pts, x, y, i, cmd = [], [], 0.0, 0.0, 0, None
    while i < len(tokens):
        if tokens[i].isalpha():
            cmd = tokens[i]
            i += 1
            if cmd in "Zz":
                out.append((pts, True))
                pts = [pts[0]]
                x, y = pts[0]
                continue
        n = lambda j: float(tokens[i + j])
        if cmd in "ML":
            if cmd == "M" and pts:
                out.append((pts, False))
            x, y = n(0), n(1)
            pts = pts + [(x, y)] if cmd == "L" else [(x, y)]
            i += 2
            cmd = "L" if cmd == "M" else cmd
        elif cmd in "Hh":
            x = n(0) + (x if cmd == "h" else 0)
            pts.append((x, y))
            i += 1
        elif cmd in "Vv":
            y = n(0) + (y if cmd == "v" else 0)
            pts.append((x, y))
            i += 1
        elif cmd == "A":
            pts += arc(x, y, n(0), n(1), int(n(3)), int(n(4)), n(5), n(6))
            x, y = n(5), n(6)
            i += 7
        else:
            raise ValueError("path command %r is not drawn by icon.py" % cmd)
    if len(pts) > 1:
        out.append((pts, False))
    return [([((px - OFFSET) * SCALE, (py - OFFSET) * SCALE) for px, py in p], c) for p, c in out if len(p) > 1]


def positive(poly):
    area = sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(poly, poly[1:] + poly[:1]))
    return poly if area > 0 else poly[::-1]


def stroke(parts, width):
    """The stroke as positively wound polygons: a quad a segment, a disc a vertex (round joins and caps)."""
    h, polys = width * SCALE / 2, []
    for pts, closed in parts:
        seq = pts + [pts[0]] if closed and pts[-1] != pts[0] else pts
        for (ax, ay), (bx, by) in zip(seq, seq[1:]):
            d = math.hypot(bx - ax, by - ay)
            if d == 0:
                continue
            nx, ny = -(by - ay) / d * h, (bx - ax) / d * h
            polys.append(positive([(ax + nx, ay + ny), (bx + nx, by + ny), (bx - nx, by - ny), (ax - nx, ay - ny)]))
        steps = max(8, int(h * 2))
        for cx, cy in seq:
            polys.append([(cx + h * math.cos(2 * math.pi * k / steps), cy + h * math.sin(2 * math.pi * k / steps))
                          for k in range(steps)])
    return polys


def spans(polys, y):
    """Nonzero-winding intervals of the polygons on the line y."""
    hits = []
    for poly in polys:
        for (ax, ay), (bx, by) in zip(poly, poly[1:] + poly[:1]):
            if (ay <= y < by) or (by <= y < ay):
                hits.append((ax + (y - ay) * (bx - ax) / (by - ay), 1 if by > ay else -1))
    hits.sort()
    out, wind, start = [], 0, 0.0
    for x, w in hits:
        if wind == 0:
            start = x
        wind += w
        if wind == 0:
            out.append((start, x))
    return out


def intersect(a, b):
    out = []
    for s0, s1 in a:
        for t0, t1 in b:
            lo, hi = max(s0, t0), min(s1, t1)
            if lo < hi:
                out.append((lo, hi))
    return out


def cover(polys, clip):
    """{row: [coverage per pixel]} of the polygons, clipped."""
    ys = [p[1] for poly in polys for p in poly]
    rows = {}
    for row in range(max(0, int(min(ys))), min(SIZE, int(max(ys)) + 1)):
        line = None
        for s in range(ROWS):
            y = row + (s + 0.5) / ROWS
            got = spans(polys, y)
            if clip is not None:
                got = intersect(got, spans(clip, y))
            for x0, x1 in got:
                x0, x1 = max(0.0, x0), min(float(SIZE), x1)
                if line is None:
                    line = [0.0] * SIZE
                px = int(x0)
                while px < x1:
                    line[px] += (min(px + 1, x1) - max(px, x0)) / ROWS
                    px += 1
        if line is not None:
            rows[row] = line
    return rows


def draw(group, clip, shapes):
    for node in group:
        if node.tag == "clip-path":
            clip = [p for p, _ in subpaths(node.get(A + "pathData"))]
        elif node.tag == "group":
            draw(node, clip, shapes)
        elif node.tag == "path":
            parts = subpaths(node.get(A + "pathData"))
            if node.get(A + "fillColor"):
                shapes.append(([positive(p) for p, _ in parts], clip, colour(node.get(A + "fillColor"))))
            if node.get(A + "strokeColor"):
                shapes.append((stroke(parts, float(node.get(A + "strokeWidth"))), clip, colour(node.get(A + "strokeColor"))))


def render():
    bg = colour(ET.parse(os.path.join(RES, "values", "ic_launcher_background.xml")).getroot().find("color").text)
    image = [[bg[:3] for _ in range(SIZE)] for _ in range(SIZE)]
    shapes = []
    draw(ET.parse(os.path.join(RES, "drawable", "ic_launcher_foreground.xml")).getroot(), None, shapes)
    for polys, clip, (r, g, b, a) in shapes:
        for row, line in cover(polys, clip).items():
            for px, c in enumerate(line):
                if c > 0:
                    k = min(1.0, c) * a
                    p = image[row][px]
                    image[row][px] = [p[0] + (r - p[0]) * k, p[1] + (g - p[1]) * k, p[2] + (b - p[2]) * k]
    circle = [[(SIZE / 2 + SIZE / 2 * math.cos(2 * math.pi * k / 512), SIZE / 2 + SIZE / 2 * math.sin(2 * math.pi * k / 512))
               for k in range(512)]]
    mask = cover(circle, None)
    raw = bytearray()
    for row in range(SIZE):
        raw.append(0)  # filter: none
        alpha = mask.get(row, [0.0] * SIZE)
        for px in range(SIZE):
            raw += bytes(round(v * 255) for v in image[row][px]) + bytes([round(min(1.0, alpha[px]) * 255)])
    return bytes(raw)


def png(raw):
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", SIZE, SIZE, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def pixels(path):
    """The filtered rows of a PNG written by png(): the comparison does not depend on zlib's version."""
    with open(path, "rb") as f:
        data = f.read()
    idat, i = b"", 8
    while i < len(data):
        n, kind = struct.unpack(">I4s", data[i:i + 8])
        if kind == b"IDAT":
            idat += data[i + 8:i + 8 + n]
        i += 12 + n
    return zlib.decompress(idat)


if __name__ == "__main__":
    with open(sys.argv[1], "wb") as out:
        out.write(png(render()))
