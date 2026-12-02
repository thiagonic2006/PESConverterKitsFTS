"""PES 2021 kit (2048x2048) -> FTS 15 kit, written as 512, 1024 and 2048 px transparent PNGs.

usage: python3 convert.py kit_pes.png fts_template.png out_prefix [--shirt #RRGGBB] [--shorts #RRGGBB]
  -> out_prefix_512.png, out_prefix_1024.png, out_prefix_2048.png

Slots 6, 7, 8 (club badge, league badge, kit logo) are left empty on purpose.
Slots 9 / 10 (shirt number colour / shorts number colour, the two little squares on the right
side of the template) are painted with the chosen colours (auto: black on light kits, white on dark ones).

Needs: pillow, numpy, scipy.
"""
import math
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageOps
from scipy import ndimage

SIZES = (512, 1024, 2048)
TEMPLATE_SIZE = 490      # the FTS template is drawn on a 490 px grid; every box below is in that grid

# name: (PES source box @2048, FTS destination box @490, rotation degrees (counter-clockwise))
MAP = {
    # body: PES top half (back + black band) -> FTS upper body; PES bottom half (front) -> FTS wide chest
    "body_top":   ((704, 40, 1350, 994),     (175, 0, 322, 187),    0),
    "body_front": ((704, 994, 1350, 1869),   (156, 186, 335, 363),  0),
    "collar":     ((672, 1916, 1376, 1990),  (322, 0, 335, 111),    90),
    "longslv_R":  ((0, 118, 696, 666),       (4, 4, 153, 121),      0),
    "longslv_L":  ((1352, 118, 2048, 666),   (343, 5, 488, 119),    0),
    "shortslv_R": ((458, 678, 760, 1230),    (72, 114, 166, 257),   0),
    "shortslv_L": ((1290, 678, 1590, 1230),  (326, 114, 421, 257),  0),
    "socks_R":    ((0, 630, 384, 1172),      (9, 261, 151, 360),    -90),
    "socks_L":    ((1664, 630, 2048, 1172),  (341, 261, 482, 360),  90),
    "shorts_R":   ((40, 1175, 650, 1920),    (2, 366, 216, 488),    90),
    "shorts_L":   ((1398, 1175, 2008, 1920), (277, 368, 488, 488),  -90),
}

# 9 = shirt number colour, 10 = shorts number colour (x0, y0, x1, y1 in the 490 grid)
NUMBER_SHIRT = (451, 242, 463, 254)
NUMBER_SHORTS = (464, 242, 476, 254)
# areas that must stay empty: 6 club badge, 7 league badge, 8 kit logo, and the 9/10 area (repainted below)
EMPTY_SLOTS = [(10, 135, 60, 190), (10, 198, 60, 250), (432, 138, 482, 186), (446, 238, 486, 258)]

BG = (29, 64, 116)       # background colour of the PES template (never part of a kit)
SLEEVE_POLY_R = [(14, 222), (604, 154), (640, 118), (665, 125), (678, 136), (688, 159), (696, 201),
                 (696, 527), (688, 588), (678, 625), (672, 652), (640, 666), (604, 630), (14, 563)]
SHORT_POLY_R = [(458, 737), (668, 713), (703, 677), (731, 691), (747, 717), (760, 762), (760, 1089),
                (747, 1166), (739, 1206), (703, 1227), (668, 1190), (458, 1168)]
SHORTS_POLY_R = [(66, 1254), (650, 1254), (650, 1886), (66, 1886)]   # real sewn area of the PES shorts


def bleed_fix(img, tol=24):
    """Replace ONLY the exact template-background colour that touches the crop border (never kit colours)."""
    a = np.array(img).astype(int)
    isbg = np.abs(a - np.array(BG)).sum(-1) < tol
    if not isbg.any() or isbg.all():
        return img
    lab, _ = ndimage.label(isbg)
    edge = set(np.unique(np.concatenate([lab[0], lab[-1], lab[:, 0], lab[:, -1]]))) - {0}
    isbg = np.isin(lab, list(edge))
    isbg = ndimage.binary_dilation(isbg, iterations=2)   # anti-aliased edge pixels
    idx = ndimage.distance_transform_edt(isbg, return_distances=False, return_indices=True)
    return Image.fromarray(np.array(img)[idx[0], idx[1]])


def extend_outwards(a, inside):
    """Fill pixels outside 'inside' with the nearest inside pixel of the same column (keeps vertical bars
    straight); columns with no inside pixel are then filled from the nearest inside pixel of the same row."""
    a = a.copy()
    ok = inside.copy()
    h, w = ok.shape
    for x in range(w):
        ys = np.flatnonzero(ok[:, x])
        if len(ys) == 0:
            continue
        miss = np.flatnonzero(~ok[:, x])
        pos = np.searchsorted(ys, miss)
        lo = ys[np.clip(pos - 1, 0, len(ys) - 1)]
        hi = ys[np.clip(pos, 0, len(ys) - 1)]
        a[miss, x] = a[np.where(np.abs(miss - lo) <= np.abs(hi - miss), lo, hi), x]
        ok[miss, x] = True
    for y in range(h):
        xs = np.flatnonzero(ok[y])
        miss = np.flatnonzero(~ok[y])
        if len(xs) == 0 or len(miss) == 0:
            continue
        pos = np.searchsorted(xs, miss)
        lo = xs[np.clip(pos - 1, 0, len(xs) - 1)]
        hi = xs[np.clip(pos, 0, len(xs) - 1)]
        a[y, miss] = a[y, np.where(np.abs(miss - lo) <= np.abs(hi - miss), lo, hi)]
    return a


def complete_piece(piece, src, poly, mirror, inset=0):
    """Anything outside the real piece shape (or in its outer 'inset' px) is PES background/shading ->
    replaced by extending the piece's own colours outwards."""
    pts = [((2048 - x if mirror else x) - src[0], y - src[1]) for x, y in poly]
    m = Image.new("L", piece.size, 0)
    ImageDraw.Draw(m).polygon(pts, fill=255)
    inside = np.array(m) > 0
    if inset:
        inside = ndimage.binary_erosion(inside, structure=np.ones((3, 3)), iterations=inset, border_value=0)
    return Image.fromarray(extend_outwards(np.array(piece), inside))


def load_pes(path):
    pes = Image.open(path).convert("RGB")
    side = min(pes.size)                  # the texture is square: ignore a footer/header bar
    if pes.size != (2048, 2048):
        pes = pes.crop((0, 0, side, side)).resize((2048, 2048), Image.LANCZOS)
    return pes


def build_pieces(pes):
    """Cut, clean and rotate every piece once (independent of the output size)."""
    pieces = []
    for name, (src, dst, rot) in MAP.items():
        piece = bleed_fix(pes.crop(src))
        if name.startswith("longslv"):
            piece = complete_piece(piece, src, SLEEVE_POLY_R, name.endswith("_L"))
        elif name.startswith("shorts_"):
            piece = complete_piece(piece, src, SHORTS_POLY_R, name.endswith("_L"))
        elif name.startswith("shortslv"):
            piece = complete_piece(piece, src, SHORT_POLY_R, name.endswith("_L"), inset=18)
        if rot:
            piece = piece.rotate(rot, expand=True)
        pieces.append((piece, dst))
    return pieces


def luminance(rgb):
    r, g, b = rgb
    return 0.2126 * r + 0.7152 * g + 0.0722 * b


def auto_number_colors(pes):
    """Black numbers on light areas, white on dark ones (chest for the shirt, shorts area for the shorts)."""
    def mean(box):
        return tuple(np.array(pes.crop(box)).reshape(-1, 3).mean(0))
    shirt = (0, 0, 0) if luminance(mean((760, 1100, 1300, 1800))) > 115 else (255, 255, 255)
    shorts = (0, 0, 0) if luminance(mean((120, 1300, 600, 1850))) > 115 else (255, 255, 255)
    return shirt, shorts


def compose(pieces, template, size, shirt_rgb, shorts_rgb):
    k = size / TEMPLATE_SIZE                           # compose directly at the final size: one resample only
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    for piece, dst in pieces:
        d = [round(v * k) for v in dst]
        piece = piece.resize((d[2] - d[0], d[3] - d[1]), Image.LANCZOS).convert("RGBA")
        out.paste(piece, (d[0], d[1]))
    # keep only what lies inside the template pieces (everything on its white background -> transparent)
    t = np.array(template.convert("RGB").resize((size, size), Image.BILINEAR)).astype(int)
    keep = (765 - t.sum(-1)) > 100
    o = np.array(out)
    o[..., 3] = np.where(keep, o[..., 3], 0)
    # small gaps left by rounding the slot boxes: copy the nearest opaque pixel
    opaque = o[..., 3] > 0
    holes = keep & ~opaque
    if holes.any() and opaque.any():
        dist, idx = ndimage.distance_transform_edt(~opaque, return_indices=True)
        fill = holes & (dist <= max(3, math.ceil(2 * k)))
        o[fill] = o[idx[0][fill], idx[1][fill]]
    # slots 6, 7, 8 and the 9/10 area stay empty...
    for x0, y0, x1, y1 in EMPTY_SLOTS:
        o[round(y0 * k):round(y1 * k), round(x0 * k):round(x1 * k)] = 0
    # ...and 9 / 10 get their colour (opaque squares)
    for (x0, y0, x1, y1), rgb in ((NUMBER_SHIRT, shirt_rgb), (NUMBER_SHORTS, shorts_rgb)):
        o[round(y0 * k):round(y1 * k), round(x0 * k):round(x1 * k)] = (*rgb, 255)
    o[o[..., 3] == 0] = 0
    return Image.fromarray(o.astype("uint8"), "RGBA")


def hex_to_rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def convert(pes_path, tpl_path, out_prefix, shirt=None, shorts=None, sizes=SIZES):
    pes = load_pes(pes_path)
    auto_shirt, auto_shorts = auto_number_colors(pes)
    shirt = shirt or auto_shirt
    shorts = shorts or auto_shorts
    pieces = build_pieces(pes)
    template = Image.open(tpl_path)
    paths = []
    for s in sizes:
        p = f"{out_prefix}_{s}.png"
        compose(pieces, template, s, shirt, shorts).save(p)
        paths.append(p)
    return paths


if __name__ == "__main__":
    args = sys.argv[1:]
    opts = {}
    for flag in ("--shirt", "--shorts"):
        if flag in args:
            i = args.index(flag)
            opts[flag[2:]] = hex_to_rgb(args[i + 1])
            del args[i:i + 2]
    print("\n".join(convert(args[0], args[1], args[2], **opts)))
