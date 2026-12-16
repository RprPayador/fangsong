#!/usr/bin/env python3
"""Extract fixed-style FangSong centre lines from FandolFang outlines.

The font is an offline build-time input and is not shipped in the APK. The
output contains one entry per Unicode character; each stroke is
[median_radius, [[x,y],...], [r,...]] in a 1000-unit, y-up font coordinate system.
Radius is sampled from the raster distance transform and retains the font's
horizontal/vertical weight contrast.
"""
import argparse
import gzip
import json
import math
import numpy as np
from PIL import Image, ImageDraw, ImageFont
from scipy import ndimage
from skimage.measure import approximate_polygon
from skimage.morphology import skeletonize
from scipy.interpolate import splprep, splev

NEIGHBOURS = [(-1, -1), (-1, 0), (-1, 1), (0, -1),
              (0, 1), (1, -1), (1, 0), (1, 1)]


def rdp(points, tolerance=1.05):
    if len(points) <= 2:
        return points
    # skimage uses (row, column); output remains (row, column).
    return approximate_polygon(np.asarray(points, dtype=float), tolerance=tolerance).tolist()


def trace_skeleton(mask):
    """Return centre-line paths and their original-ink radii in raster units."""
    distance = ndimage.distance_transform_edt(mask)
    skel = skeletonize(mask)
    pixels = set(map(tuple, np.argwhere(skel)))
    degree = {}
    for y, x in pixels:
        degree[y, x] = sum((y + dy, x + dx) in pixels for dy, dx in NEIGHBOURS)
    node_pixels = {p for p in pixels if degree[p] != 2}
    node_id = {}
    nodes = []
    # Collapse adjacent junction pixels into one graph node. This avoids tiny
    # artificial edges at thick 45-degree intersections.
    while node_pixels:
        seed = node_pixels.pop()
        component = {seed}
        queue = [seed]
        while queue:
            y, x = queue.pop()
            for dy, dx in NEIGHBOURS:
                q = (y + dy, x + dx)
                if q in node_pixels:
                    node_pixels.remove(q)
                    component.add(q)
                    queue.append(q)
        idx = len(nodes)
        nodes.append([sum(p[0] for p in component) / len(component),
                      sum(p[1] for p in component) / len(component)])
        for p in component:
            node_id[p] = idx

    paths = []
    visited = set()

    def edge_key(a, b):
        return tuple(sorted((a, b)))

    for p, start_node in list(node_id.items()):
        y, x = p
        for dy, dx in NEIGHBOURS:
            q = (y + dy, x + dx)
            if q not in pixels or edge_key(p, q) in visited:
                continue
            chain = [p]
            prev, cur = p, q
            visited.add(edge_key(p, q))
            while cur not in node_id:
                chain.append(cur)
                candidates = [(cur[0] + dy2, cur[1] + dx2) for dy2, dx2 in NEIGHBOURS
                              if (cur[0] + dy2, cur[1] + dx2) in pixels
                              and (cur[0] + dy2, cur[1] + dx2) != prev]
                if not candidates:
                    break
                # Degree-two pixels have exactly one continuation. Defensive
                # selection also keeps malformed skeletons deterministic.
                nxt = sorted(candidates)[0]
                visited.add(edge_key(cur, nxt))
                prev, cur = cur, nxt
            chain.append(cur)
            if cur in node_id:
                chain[0] = nodes[start_node]
                chain[-1] = nodes[node_id[cur]]
            if len(chain) >= 2:
                paths.append(chain)

    # A closed isolated ring has no graph nodes and therefore no edges above.
    for seed in sorted(pixels):
        if seed in node_id:
            continue
        # Only trace loops which did not participate in any edge.
        if any(edge_key(seed, (seed[0] + dy, seed[1] + dx)) in visited
               for dy, dx in NEIGHBOURS):
            continue
        chain = [seed]
        prev, cur = None, seed
        while True:
            candidates = [(cur[0] + dy, cur[1] + dx) for dy, dx in NEIGHBOURS
                          if (cur[0] + dy, cur[1] + dx) in pixels
                          and (cur[0] + dy, cur[1] + dx) != prev]
            if not candidates:
                break
            nxt = sorted(candidates)[0]
            visited.add(edge_key(cur, nxt))
            prev, cur = cur, nxt
            if cur == seed:
                chain.append(cur)
                break
            chain.append(cur)
            if len(chain) > len(pixels) + 1:
                break
        if len(chain) > 2:
            paths.append(chain)

    strokes = []
    for chain in paths:
        chain = rdp(chain)
        length = sum(math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(chain, chain[1:]))
        if length < 2.0:
            continue
        samples = []
        for y, x in chain:
            iy = max(0, min(distance.shape[0] - 1, int(round(y))))
            ix = max(0, min(distance.shape[1] - 1, int(round(x))))
            samples.append(float(distance[iy, ix]))
        positive = [r for r in samples if r > 0.1]
        if not positive:
            continue
        positive.sort()
        radius = positive[len(positive) // 2]
        strokes.append((radius, chain, length, samples))
    return strokes


def smooth_chain(chain, window=9, samples=26):
    """Turn a pixel staircase into a smooth curve.

    The raw skeleton is a one-pixel-wide staircase; feeding that to a round pen
    gives visibly jagged, "rough" strokes. We first average the chain with a
    moving window, then fit a parametric cubic spline and resample it evenly so
    the resulting polyline is smooth and cheap to draw.
    """
    pts = np.asarray(chain, dtype=float)
    if len(pts) < 4:
        return pts.tolist()
    # moving average (keeps the two end points fixed)
    half = max(1, window // 2)
    pad = np.pad(pts, ((half, half), (0, 0)), mode="edge")
    kernel = np.ones(2 * half + 1) / (2 * half + 1)
    sm = np.stack([np.convolve(pad[:, 0], kernel, mode="valid"),
                   np.convolve(pad[:, 1], kernel, mode="valid")], axis=1)
    sm[0], sm[-1] = pts[0], pts[-1]
    # drop consecutive duplicates so the spline fit stays well conditioned
    keep = [0]
    for i in range(1, len(sm)):
        if np.hypot(*(sm[i] - sm[keep[-1]])) > 0.6:
            keep.append(i)
    sm = sm[keep]
    if len(sm) < 4:
        return sm.tolist()
    try:
        k = 3 if len(sm) > 3 else len(sm) - 1
        tck, _ = splprep([sm[:, 0], sm[:, 1]], s=len(sm) * 0.35, k=k)
        u = np.linspace(0, 1, max(samples, len(sm)))
        x, y = splev(u, tck)
        return np.stack([x, y], axis=1).tolist()
    except Exception:
        return sm.tolist()


def extract_char(font, ch, size=256):
    # The baseline is fixed for all characters; no tight-crop normalization is
    # applied, so radicals and character proportions stay those of the font.
    canvas = size + 64
    baseline = size - 16
    image = Image.new("L", (canvas, canvas), 0)
    draw = ImageDraw.Draw(image)
    draw.text((24, baseline), ch, font=font, fill=255, anchor="ls")
    mask = np.asarray(image) > 112
    if not mask.any():
        return []
    result = []
    for radius, chain, length, samples in trace_skeleton(mask):
        smooth = smooth_chain(chain, window=9, samples=28)
        src = np.asarray(chain, dtype=float)
        points = []
        radii = []
        for row, col in smooth:
            # radius follows the nearest original skeleton pixel
            d2 = (src[:, 0] - row) ** 2 + (src[:, 1] - col) ** 2
            rad = samples[int(np.argmin(d2))] if samples else 0.0
            x = round((col - 24) * 1000 / size)
            y = round((baseline - row) * 1000 / size)
            points.append([x, y])
            radii.append(round(rad * 1000 / size, 1))
        # Rounded integer conversion can collapse very short serif details.
        if len(points) < 2 or points[0] == points[-1] and len(points) == 2:
            continue
        result.append([round(radius * 1000 / size, 2), points, radii])
    result.sort(key=lambda s: (min(p[1] for p in s[1]), min(p[0] for p in s[1])), reverse=True)
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("font")
    parser.add_argument("output")
    parser.add_argument("--characters", default="工等周围手写转仿宋")
    parser.add_argument("--size", type=int, default=256)
    args = parser.parse_args()
    font = ImageFont.truetype(args.font, args.size)
    chars = list(dict.fromkeys(args.characters))
    data = {}
    for i, ch in enumerate(chars):
        strokes = extract_char(font, ch, args.size)
        if strokes:
            data[ch] = strokes
        if (i + 1) % 500 == 0:
            print(f"{i + 1}/{len(chars)}", flush=True)
    with gzip.open(args.output, "wt", encoding="utf-8", compresslevel=9) as out:
        json.dump(data, out, ensure_ascii=False, separators=(",", ":"))
    # Fandol's cmap lists some intentionally empty CIDs; they are omitted.
    print(f"wrote {len(data)} non-empty glyphs to {args.output}")


if __name__ == "__main__":
    main()
