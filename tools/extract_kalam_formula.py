#!/usr/bin/env python3
"""Extract handwritten formula glyph centre lines from Kalam Regular.

Offline build-time tool (the TTF is never packaged into the APK):

  1. render each Kalam glyph at 1200 px with the baseline at a fixed row,
  2. skeletonize the ink with skimage.morphology.medial_axis,
  3. prune accidental short spurs and collapse junction clusters,
  4. merge / split skeleton branches into natural writing strokes
     (one continuous Euler stroke for single-stroke lowercase letters,
      straight-through pairing at junctions for multi-stroke glyphs),
  5. simplify each stroke with RDP to roughly 8-28 smooth control points,
  6. map to the 1000-unit formula em (y down, baseline 760), centre the ink
     horizontally, and emit Java source with the stroke coordinates.

Manual overrides (y, 1, i, j, x, operators, punctuation, fences, Greek and
the radical) live in HandwrittenMathGlyphs.java / HandwrittenFormulaRenderer
and are applied after this generated base data is registered.
"""
import argparse
import hashlib
import math
import os
import re
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont
from skimage.measure import approximate_polygon
from skimage.morphology import medial_axis
from fontTools.ttLib import TTFont
from fontTools.pens.boundsPen import BoundsPen

SIZE = 1200          # px per em (>= 800 px as required)
EM = 1000.0
BASELINE = 760.0
CANVAS = 2400
ORIGIN_X = 500
BASELINE_Y = 1700
SPUR_LEN = 0.065 * SIZE      # prune accidental medial_axis spurs shorter than this
JUNCTION_MERGE = 0.060 * SIZE
MIN_COMPONENT = 0.012 * SIZE
RDP_TOL = 2.6                # em units (1 em unit = 1/1000 em)
MAX_POINTS = 28
MIN_POINTS = 8
# Kalam ascender 791 / descender 245 in font units. Normalise uniformly so the
# existing formula em (baseline 760, ascender ~190, descender ~936) is matched
# without clipping or stretching any glyph shape.
NORMALIZE_SCALE = 0.72

DIGITS = "0123456789"
LOWER = "abcdefghijklmnopqrstuvwxyz"
UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
# ASCII operators / punctuation / fences present in Kalam plus the math symbols
# Kalam actually carries. Greek (except pi/Pi) and arrows are absent and are
# supplied by small manual overrides in HandwrittenMathGlyphs.
SYMBOLS = "+-=/*.,:;!()[]{}|<>?\"\\\'~_^@#$%&"
UNICODE_SYMBOLS = "\u00d7\u00f7\u00b1\u2264\u2265\u2260\u2248\u221e\u2202\u2211\u222b\u00b7\u221a\u03c0"
EXTRACT_CHARS = DIGITS + LOWER + UPPER + SYMBOLS + UNICODE_SYMBOLS

# Lowercase letters that are required to remain one continuous pen stroke.
ONE_STROKE_LOWER = set("abcdeghmnopqrsuvwyz")
# Kalam draws these as one continuous pen movement too.
EXTRA_SINGLE = set("MN3")
MULTI_STROKE_LOWER = set("fk t x i j".replace(" ", ""))


def render_mask(font, ch):
    img = Image.new("L", (CANVAS, CANVAS), 0)
    draw = ImageDraw.Draw(img)
    draw.text((ORIGIN_X, BASELINE_Y), ch, font=font, fill=255, anchor="ls")
    arr = np.asarray(img)
    ys, xs = np.nonzero(arr > 127)
    if len(xs) == 0:
        return None
    left, right = xs.min(), xs.max() + 1
    top, bottom = ys.min(), ys.max() + 1
    pad = 24
    left = max(0, left - pad)
    top = max(0, top - pad)
    right = min(CANVAS, right + pad)
    bottom = min(CANVAS, bottom + pad)
    mask = arr[top:bottom, left:right] > 127
    return mask, left, top


def font_glyph_info(font_path):
    """Return codepoint -> (glyphName, outline bounds) from the TTF cmap.

    Catches cmap entries that resolve to .notdef or an empty glyph so a missing
    glyph can never be silently extracted as a hollow .notdef box.
    """
    tt = TTFont(font_path)
    cmap = tt.getBestCmap()
    gs = tt.getGlyphSet()
    out = {}
    for cp, name in cmap.items():
        if name == ".notdef":
            continue
        try:
            pen = BoundsPen(gs)
            gs[name].draw(pen)
        except Exception:
            continue
        if pen.bounds is None:
            continue
        x0, y0, x1, y1 = pen.bounds
        if x1 <= x0 or y1 <= y0:
            continue
        out[cp] = (name, pen.bounds)
    return out


def build_adjacency(skel):
    pixels = set(map(tuple, np.argwhere(skel)))
    adj = {p: set() for p in pixels}
    for (y, x) in pixels:
        for dy in (-1, 0, 1):
            for dx in (-1, 0, 1):
                if dy == 0 and dx == 0:
                    continue
                q = (y + dy, x + dx)
                if q not in pixels:
                    continue
                if dy != 0 and dx != 0:
                    # Prefer the orthogonal stair-step so a diagonal corner does
                    # not create a fake degree-3 junction pixel.
                    if (y + dy, x) in pixels or (y, x + dx) in pixels:
                        continue
                adj[(y, x)].add(q)
    return pixels, adj


class Graph:
    def __init__(self):
        self.nodes = {}      # id -> [y, x] (pixel coordinates in crop)
        self.edges = {}      # id -> dict(u, v, pts=[(y,x),...])
        self.next_node = 0
        self.next_edge = 0

    def add_node(self, y, x):
        nid = self.next_node
        self.next_node += 1
        self.nodes[nid] = [float(y), float(x)]
        return nid

    def add_edge(self, u, v, pts):
        eid = self.next_edge
        self.next_edge += 1
        self.edges[eid] = {"u": u, "v": v, "pts": list(pts)}
        return eid

    def incident(self, nid):
        out = []
        for eid, e in self.edges.items():
            if e["u"] == nid:
                out.append((eid, "u"))
            if e["v"] == nid:
                out.append((eid, "v"))
        return out

    def degree(self, nid):
        d = 0
        for e in self.edges.values():
            if e["u"] == nid:
                d += 1
            if e["v"] == nid:
                d += 1
        return d

    def edge_length(self, e):
        pts = e["pts"]
        return sum(math.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1])
                   for i in range(len(pts) - 1))

    def simplify_degree2(self):
        changed = True
        while changed:
            changed = False
            for nid in list(self.nodes):
                inc = self.incident(nid)
                if len(inc) != 2:
                    continue
                (e1, side1), (e2, side2) = inc
                if e1 == e2:
                    continue  # self-loop attached to this node: keep
                a = self.edges[e1]["v"] if side1 == "u" else self.edges[e1]["u"]
                b = self.edges[e2]["v"] if side2 == "u" else self.edges[e2]["u"]
                if a == nid or b == nid:
                    continue
                p1 = self.edges[e1]["pts"]
                if side1 == "u":
                    p1 = list(reversed(p1))
                p2 = self.edges[e2]["pts"]
                if side2 == "v":
                    p2 = list(reversed(p2))
                pts = p1 + p2[1:]
                del self.edges[e1]
                del self.edges[e2]
                del self.nodes[nid]
                self.add_edge(a, b, pts)
                changed = True
                break

    def merge_short_junction_edges(self, max_len):
        changed = True
        while changed:
            changed = False
            for eid, e in list(self.edges.items()):
                u, v = e["u"], e["v"]
                if u == v:
                    continue
                if u not in self.nodes or v not in self.nodes:
                    continue
                if self.degree(u) < 3 or self.degree(v) < 3:
                    continue
                if self.edge_length(e) > max_len:
                    continue
                # Collapse the two junction nodes into u.
                for oeid, oe in self.edges.items():
                    if oeid == eid:
                        continue
                    if oe["u"] == v:
                        oe["u"] = u
                    if oe["v"] == v:
                        oe["v"] = u
                self.nodes[u] = [
                    (self.nodes[u][0] + self.nodes[v][0]) / 2.0,
                    (self.nodes[u][1] + self.nodes[v][1]) / 2.0,
                ]
                del self.nodes[v]
                del self.edges[eid]
                changed = True
                break
        self.simplify_degree2()

    def prune_spurs(self, min_len):
        changed = True
        while changed:
            changed = False
            for eid, e in list(self.edges.items()):
                u, v = e["u"], e["v"]
                if u == v:
                    continue
                if u not in self.nodes or v not in self.nodes:
                    continue
                du, dv = self.degree(u), self.degree(v)
                if (du == 1 and dv >= 3) or (dv == 1 and du >= 3):
                    if self.edge_length(e) < min_len:
                        leaf = u if du == 1 else v
                        del self.edges[eid]
                        if leaf in self.nodes:
                            del self.nodes[leaf]
                        changed = True
                        break
            if changed:
                self.simplify_degree2()

    def prune_tiny_components(self, min_len):
        # Remove disconnected skeleton noise / components with almost no length.
        parent = {}

        def find(x):
            parent.setdefault(x, x)
            while parent[x] != x:
                parent[x] = parent[parent[x]]
                x = parent[x]
            return x

        def union(a, b):
            ra, rb = find(a), find(b)
            if ra != rb:
                parent[rb] = ra

        for nid in self.nodes:
            find(nid)
        for e in self.edges.values():
            union(e["u"], e["v"])
        comps = {}
        for nid in self.nodes:
            comps.setdefault(find(nid), []).append(nid)
        edge_by_comp = {}
        for eid, e in self.edges.items():
            edge_by_comp.setdefault(find(e["u"]), []).append(eid)
        for root, nids in comps.items():
            eids = edge_by_comp.get(root, [])
            total = sum(self.edge_length(self.edges[e]) for e in eids)
            if total < min_len:
                for eid in eids:
                    self.edges.pop(eid, None)
                for nid in nids:
                    self.nodes.pop(nid, None)


def build_graph(skel):
    pixels, adj = build_adjacency(skel)
    graph = Graph()
    if not pixels:
        return graph, []

    degree = {p: len(adj[p]) for p in pixels}
    node_pixels = {p for p in pixels if degree[p] != 2}
    node_of = {}
    # Collapse connected node pixels into one junction/endpoint node.
    remaining = set(node_pixels)
    while remaining:
        seed = min(remaining)
        remaining.remove(seed)
        comp = {seed}
        stack = [seed]
        while stack:
            p = stack.pop()
            for q in sorted(adj[p]):
                if q in remaining:
                    remaining.remove(q)
                    comp.add(q)
                    stack.append(q)
        cy = sum(p[0] for p in comp) / len(comp)
        cx = sum(p[1] for p in comp) / len(comp)
        nid = graph.add_node(cy, cx)
        for p in comp:
            node_of[p] = nid

    visited = set()

    def edge_key(a, b):
        return (a, b) if a <= b else (b, a)

    for p in sorted(node_of.keys()):
        start_nid = node_of[p]
        for q in sorted(adj[p]):
            if edge_key(p, q) in visited:
                continue
            visited.add(edge_key(p, q))
            if q in node_of and node_of[q] == start_nid:
                continue  # internal adjacency inside one collapsed node cluster
            chain = [p, q]
            prev, cur = p, q
            while cur not in node_of:
                nxts = [n for n in adj[cur] if n != prev]
                if not nxts:
                    break
                nxt = sorted(nxts)[0]
                visited.add(edge_key(cur, nxt))
                prev, cur = cur, nxt
                chain.append(cur)
            if cur in node_of:
                end_nid = node_of[cur]
                if start_nid == end_nid and len(chain) <= 2:
                    continue
                pts = [(graph.nodes[start_nid][0], graph.nodes[start_nid][1])]
                for pix in chain[1:-1]:
                    pts.append((float(pix[0]), float(pix[1])))
                pts.append((graph.nodes[end_nid][0], graph.nodes[end_nid][1]))
                if len(pts) >= 2:
                    graph.add_edge(start_nid, end_nid, pts)

    # Pure closed loops (every pixel degree 2) have no node pixels.
    for seed in sorted(pixels):
        if seed in node_of:
            continue
        # Skip pixels already covered by an edge (unlikely for pure loops).
        if any(edge_key(seed, q) in visited for q in adj[seed]):
            continue
        chain = [seed]
        prev, cur = None, seed
        while True:
            nxts = [n for n in sorted(adj[cur]) if n != prev]
            if not nxts:
                break
            nxt = nxts[0]
            visited.add(edge_key(cur, nxt))
            prev, cur = cur, nxt
            if cur == seed:
                chain.append(cur)
                break
            chain.append(cur)
            if len(chain) > len(pixels) + 1:
                break
        if len(chain) >= 3:
            loops.append([(float(p[0]), float(p[1])) for p in chain])

    return graph, loops


loops = []


def direction_at(pts, from_start=True):
    """Unit direction pointing away from the node into the edge."""
    if from_start:
        a = pts[0]
        b = pts[min(len(pts) - 1, 6)]
    else:
        a = pts[-1]
        b = pts[max(0, len(pts) - 7)]
    dy, dx = b[0] - a[0], b[1] - a[1]
    n = math.hypot(dy, dx)
    if n < 1e-6:
        return (0.0, 0.0)
    return (dy / n, dx / n)


def halfedges_at(graph, nid, used_edges):
    out = []
    for eid, e in graph.edges.items():
        if eid in used_edges:
            continue
        if e["u"] == nid:
            out.append((eid, "u", direction_at(e["pts"], True)))
        if e["v"] == nid:
            out.append((eid, "v", direction_at(e["pts"], False)))
    return out


def oriented_pts(e, side):
    return e["pts"] if side == "u" else list(reversed(e["pts"]))


def _oriented_pts(e, side):
    return e["pts"] if side == "u" else list(reversed(e["pts"]))


def _halfedges_at(edges, nid, used_edges):
    out = []
    for eid, e in edges.items():
        if eid in used_edges:
            continue
        if e["u"] == nid:
            out.append((eid, "u", direction_at(e["pts"], True)))
        if e["v"] == nid:
            out.append((eid, "v", direction_at(e["pts"], False)))
    return out


def _euler_on_edges(nodes, edges, start):
    used = set()
    stack = [(start, (0.0, 1.0), None)]
    out_edges = []
    while stack:
        v, inc_dir, incoming = stack[-1]
        cands = _halfedges_at(edges, v, used)
        if cands:
            best = max(cands, key=lambda c: (round(c[2][0] * inc_dir[0] + c[2][1] * inc_dir[1], 9), -c[0], c[1]))
            eid, side, _ = best
            e = edges[eid]
            pts = _oriented_pts(e, side)
            other = e["v"] if side == "u" else e["u"]
            a = pts[max(0, len(pts) - 7)]
            b = pts[-1]
            dy, dx = b[0] - a[0], b[1] - a[1]
            n = math.hypot(dy, dx)
            out_dir = (dy / n, dx / n) if n > 1e-6 else inc_dir
            used.add(eid)
            stack.append((other, out_dir, (eid, side)))
        else:
            stack.pop()
            if incoming is not None:
                out_edges.append(incoming)
    if len(out_edges) != len(edges):
        return None
    out_edges.reverse()
    pts = []
    for eid, side in out_edges:
        seg = _oriented_pts(edges[eid], side)
        if not pts:
            pts.extend(seg)
        elif math.hypot(seg[0][0] - pts[-1][0], seg[0][1] - pts[-1][1]) < 1e-6:
            pts.extend(seg[1:])
        else:
            pts.extend(seg)
    return pts


def _all_pairs(nodes, edges):
    """Dijkstra distances and parent edge paths between graph nodes."""
    import heapq
    adj = {}
    for eid, e in edges.items():
        u, v = e["u"], e["v"]
        length = sum(math.hypot(e["pts"][i + 1][0] - e["pts"][i][0],
                                e["pts"][i + 1][1] - e["pts"][i][1])
                     for i in range(len(e["pts"]) - 1))
        adj.setdefault(u, []).append((v, length, eid))
        adj.setdefault(v, []).append((u, length, eid))
    dist = {}
    paths = {}
    for src in nodes:
        d = {src: 0.0}
        prev = {}
        pq = [(0.0, src)]
        while pq:
            du, u = heapq.heappop(pq)
            if du > d.get(u, 1e30) + 1e-9:
                continue
            for v, w, eid in adj.get(u, []):
                nd = du + w
                if nd < d.get(v, 1e30) - 1e-9:
                    d[v] = nd
                    prev[v] = (u, eid)
                    heapq.heappush(pq, (nd, v))
        dist[src] = d
        for dst in nodes:
            if dst == src or dst not in d:
                paths[(src, dst)] = None
                continue
            chain = []
            cur = dst
            while cur != src:
                pu, eid = prev[cur]
                chain.append(eid)
                cur = pu
            chain.reverse()
            paths[(src, dst)] = chain
    return dist, paths


def _min_matching(verts, dist):
    if not verts:
        return 0.0, []
    best = [1e30, None]

    def rec(rem, cost, pairs):
        if cost >= best[0]:
            return
        if not rem:
            best[0] = cost
            best[1] = list(pairs)
            return
        a = rem[0]
        for i in range(1, len(rem)):
            b = rem[i]
            d = dist[a].get(b, 1e30)
            rec(rem[1:i] + rem[i + 1:], cost + d, pairs + [(a, b)])

    rec(list(verts), 0.0, [])
    return best[0], best[1]


def cover_stroke(graph, component_edges):
    """One continuous pen stroke covering every skeleton edge of a component.

    If the component has 0 or 2 odd-degree nodes a plain Euler trail is used.
    Otherwise short skeleton edges are retraced (as a real pen retraces the
    stem of b/d/h/m/n/p/q/r/u) via a minimum-weight open Chinese-postman walk.
    """
    base = {eid: graph.edges[eid] for eid in component_edges}
    nodes = set()
    for e in base.values():
        nodes.add(e["u"])
        nodes.add(e["v"])
    nodes = sorted(nodes)
    deg = {n: 0 for n in nodes}
    for e in base.values():
        deg[e["u"]] += 1
        deg[e["v"]] += 1
    odd = [n for n in nodes if deg[n] % 2 == 1]
    edges = {eid: dict(e, pts=list(e["pts"])) for eid, e in base.items()}
    next_id = max(edges.keys()) + 1 if edges else 1

    if len(odd) <= 2:
        if len(odd) == 2:
            a, b = odd
            pa, pb = graph.nodes[a], graph.nodes[b]
            start = a if (pa[0] < pb[0] - 2 or (abs(pa[0] - pb[0]) <= 2 and pa[1] <= pb[1])) else b
        else:
            start = min(nodes, key=lambda n: (graph.nodes[n][0], graph.nodes[n][1]))
        return _euler_on_edges(graph.nodes, edges, start)

    dist, paths = _all_pairs(nodes, base)
    best = None
    for i in range(len(odd)):
        for j in range(i + 1, len(odd)):
            s, t = odd[i], odd[j]
            rem = [n for n in odd if n != s and n != t]
            cost, pairs = _min_matching(rem, dist)
            ps, pt = graph.nodes[s], graph.nodes[t]
            # Prefer natural top/left start; break ties by lower duplicate cost.
            if (pt[0] < ps[0] - 2) or (abs(pt[0] - ps[0]) <= 2 and pt[1] < ps[1]):
                s, t = t, s
            key = (round(cost, 2), graph.nodes[s][0], graph.nodes[s][1])
            if best is None or key < best[0]:
                best = (key, s, t, pairs)
    _, start, end, pairs = best
    for a, b in pairs:
        chain = paths.get((a, b))
        if not chain:
            continue
        for eid in chain:
            e = base[eid]
            edges[next_id] = {"u": e["u"], "v": e["v"], "pts": list(e["pts"])}
            next_id += 1
    return _euler_on_edges(graph.nodes, edges, start)


def paired_strokes(graph, component_edges):
    edges = {eid: graph.edges[eid] for eid in component_edges}
    # Build halfedge list at each node.
    inc = {}
    for eid, e in edges.items():
        inc.setdefault(e["u"], []).append((eid, "u", direction_at(e["pts"], True)))
        inc.setdefault(e["v"], []).append((eid, "v", direction_at(e["pts"], False)))
    # Pair opposite halfedges at junctions (degree >= 3).
    pair = {}  # (eid, side) -> (eid2, side2)
    for nid, hes in inc.items():
        if len(hes) < 3:
            continue
        cand = []
        for i in range(len(hes)):
            for j in range(i + 1, len(hes)):
                a, b = hes[i], hes[j]
                if a[0] == b[0]:
                    continue
                dot = a[2][0] * b[2][0] + a[2][1] * b[2][1]
                cand.append((dot, a[0], b[0], i, j))
        cand.sort()
        used_idx = set()
        for dot, _ea, _eb, i, j in cand:
            if i in used_idx or j in used_idx:
                continue
            if dot > 0.25:
                continue
            used_idx.add(i)
            used_idx.add(j)
            a, b = hes[i], hes[j]
            pair[(a[0], a[1])] = (b[0], b[1])
            pair[(b[0], b[1])] = (a[0], a[1])

    def other_side(eid, side):
        return "v" if side == "u" else "u"

    used_edges = set()
    strokes = []
    # Start from unpaired halfedges (stroke ends).
    starts = []
    for eid, e in edges.items():
        for side in ("u", "v"):
            if (eid, side) not in pair:
                starts.append((eid, side))
    # Each unpaired halfedge is one stroke end; trace from both directions via
    # unused edges. Build chains by walking through paired continuations.
    def trace_from(eid, side):
        chain = []
        cur_e, cur_side = eid, side
        while cur_e not in used_edges:
            used_edges.add(cur_e)
            chain.append((cur_e, cur_side))
            exit_side = other_side(cur_e, cur_side)
            if (cur_e, exit_side) not in pair:
                break
            nxt_e, nxt_side = pair[(cur_e, exit_side)]
            if nxt_e in used_edges:
                break
            cur_e, cur_side = nxt_e, nxt_side
        return chain

    for eid, side in starts:
        if eid in used_edges:
            continue
        chain = trace_from(eid, side)
        if chain:
            strokes.append(chain)
    # Closed cycles with all edges paired.
    for eid in edges:
        if eid in used_edges:
            continue
        chain = trace_from(eid, "u")
        if chain:
            strokes.append(chain)
    return strokes


def chain_to_points(graph, chain):
    pts = []
    for eid, side in chain:
        seg = oriented_pts(graph.edges[eid], side)
        if not pts:
            pts.extend(seg)
        else:
            if math.hypot(seg[0][0] - pts[-1][0], seg[0][1] - pts[-1][1]) < 1e-6:
                pts.extend(seg[1:])
            else:
                pts.extend(seg)
    return pts


def smooth_polyline(pts, passes=1):
    if len(pts) < 4 or passes <= 0:
        return list(pts)
    out = list(pts)
    for _ in range(passes):
        cur = [out[0]]
        for i in range(1, len(out) - 1):
            cur.append(((out[i - 1][0] + 2 * out[i][0] + out[i + 1][0]) / 4.0,
                        (out[i - 1][1] + 2 * out[i][1] + out[i + 1][1]) / 4.0))
        cur.append(out[-1])
        out = cur
    return out


def simplify_stroke(pts, closed=False):
    if len(pts) < 3:
        return pts
    pts = smooth_polyline(pts, 1)
    tol = RDP_TOL
    for _ in range(8):
        arr = np.asarray(pts, dtype=float)
        simp = approximate_polygon(arr, tolerance=tol).tolist()
        if len(simp) <= MAX_POINTS:
            break
        tol *= 1.35
    else:
        simp = approximate_polygon(np.asarray(pts, dtype=float), tolerance=tol).tolist()
    if len(simp) > MAX_POINTS:
        # Uniform arc-length resample as a last resort.
        simp = resample(simp, MAX_POINTS)
    # A long stroke should have at least ~8 control points for smooth curves.
    if len(simp) < MIN_POINTS:
        total = polyline_length(pts)
        if total > 130:
            simp = resample(pts, MIN_POINTS)
    return simp


def polyline_length(pts):
    return sum(math.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1])
               for i in range(len(pts) - 1))


def resample(pts, n):
    if len(pts) < 2:
        return pts
    segs = []
    total = 0.0
    for i in range(len(pts) - 1):
        d = math.hypot(pts[i + 1][0] - pts[i][0], pts[i + 1][1] - pts[i][1])
        segs.append(d)
        total += d
    if total <= 1e-6:
        return [pts[0], pts[-1]]
    out = []
    step = total / (n - 1)
    idx = 0
    acc = 0.0
    for k in range(n):
        target = k * step
        while idx < len(segs) - 1 and acc + segs[idx] < target:
            acc += segs[idx]
            idx += 1
        if segs[idx] < 1e-9:
            out.append(pts[idx])
        else:
            t = (target - acc) / segs[idx]
            t = max(0.0, min(1.0, t))
            out.append((pts[idx][0] + (pts[idx + 1][0] - pts[idx][0]) * t,
                        pts[idx][1] + (pts[idx + 1][1] - pts[idx][1]) * t))
    return out


def rotate_closed_start(pts):
    """pts are (x, y) em points; start a closed loop at the top-left and go
    left/down first (counter-clockwise like a handwritten o)."""
    if len(pts) < 4:
        return pts
    if math.hypot(pts[0][0] - pts[-1][0], pts[0][1] - pts[-1][1]) > 3.0:
        return pts
    core = pts[:-1]
    if not core:
        return pts
    top = min(range(len(core)), key=lambda i: (core[i][1], core[i][0]))
    core = core[top:] + core[:top]
    nxt = core[1 % len(core)]
    if nxt[0] > core[0][0]:
        core = [core[0]] + list(reversed(core[1:]))
    return core + [core[0]]


def orient_open(pts):
    """pts are (x, y) em points; start at the top end (or left if horizontal)."""
    if len(pts) < 2:
        return pts
    a, b = pts[0], pts[-1]
    if (b[1] < a[1] - 2.0) or (abs(b[1] - a[1]) <= 2.0 and b[0] < a[0]):
        return list(reversed(pts))
    return pts


def to_em(pts, left, top):
    out = []
    for (y, x) in pts:
        full_y = y + top
        full_x = x + left
        em_x = (full_x - ORIGIN_X) * (EM / SIZE) * NORMALIZE_SCALE
        em_y = BASELINE + (full_y - BASELINE_Y) * (EM / SIZE) * NORMALIZE_SCALE
        out.append((em_x, em_y))
    return out


def extract_glyph(font, ch):
    global loops
    rendered = render_mask(font, ch)
    if rendered is None:
        return None, {"error": "empty"}
    mask, left, top = rendered
    skel, dist = medial_axis(mask, return_distance=True, rng=np.random.default_rng(0))
    loops = []
    graph, loops = build_graph(skel)
    graph.merge_short_junction_edges(JUNCTION_MERGE)
    graph.prune_spurs(SPUR_LEN)
    graph.prune_tiny_components(MIN_COMPONENT)
    graph.simplify_degree2()

    raw_strokes = []  # (pixel_pts, closed)
    for lp in loops:
        if polyline_length(lp) >= MIN_COMPONENT:
            raw_strokes.append((lp, True))

    # Connected components over remaining edges/nodes.
    parent = {}

    def find(x):
        parent.setdefault(x, x)
        while parent[x] != x:
            parent[x] = parent[parent[x]]
            x = parent[x]
        return x

    def union(a, b):
        ra, rb = find(a), find(b)
        if ra != rb:
            parent[rb] = ra

    for nid in graph.nodes:
        find(nid)
    for e in graph.edges.values():
        union(e["u"], e["v"])
    comp_edges = {}
    for eid, e in graph.edges.items():
        comp_edges.setdefault(find(e["u"]), []).append(eid)

    force_single = ch in ONE_STROKE_LOWER or ch in EXTRA_SINGLE
    for root, eids in comp_edges.items():
        if not eids:
            continue
        if force_single:
            pts = cover_stroke(graph, eids)
            if pts is not None:
                raw_strokes.append((pts, False))
                continue
        chains = paired_strokes(graph, eids)
        for chain in chains:
            pts = chain_to_points(graph, chain)
            if len(pts) >= 2:
                closed = len(pts) > 3 and math.hypot(
                    pts[0][0] - pts[-1][0], pts[0][1] - pts[-1][1]) < 3.0
                raw_strokes.append((pts, closed))

    # Convert, simplify, normalize x around 500 and baseline 760.
    strokes_em = []
    for pts, closed in raw_strokes:
        if len(pts) < 2:
            continue
        em = to_em(pts, left, top)
        simp = simplify_stroke(em, closed)
        if len(simp) < 2:
            continue
        if ch.isalnum() and ch not in "ij" and polyline_length(simp) < 110.0:
            # Accidental medial-axis spur / tiny junction artifact on a letter
            # or digit. i/j dots, punctuation and math symbols keep their
            # intentional dots/short strokes (i/j dots are separate font
            # components, not hand-authored coordinates).
            continue
        if closed:
            simp = rotate_closed_start(simp)
        else:
            simp = orient_open(simp)
        strokes_em.append((simp, closed))

    if not strokes_em:
        return None, {"error": "no-strokes"}

    all_pts = [p for st, _ in strokes_em for p in st]
    min_x = min(p[0] for p in all_pts)
    max_x = max(p[0] for p in all_pts)
    cx = (min_x + max_x) / 2.0
    out_strokes = []
    for st, _ in strokes_em:
        norm = []
        for x, y in st:
            nx = x - cx + 500.0
            nx = max(1.0, min(999.0, nx))
            ny = max(1.0, min(999.0, y))
            norm.append((round(nx, 1), round(ny, 1)))
        # Drop consecutive duplicate points.
        dedup = [norm[0]]
        for p in norm[1:]:
            if abs(p[0] - dedup[-1][0]) > 0.05 or abs(p[1] - dedup[-1][1]) > 0.05:
                dedup.append(p)
        if len(dedup) >= 2:
            out_strokes.append(dedup)
    if not out_strokes:
        return None, {"error": "degenerate"}
    pts_all = [p for st in out_strokes for p in st]
    xs = [p[0] for p in pts_all]
    ys = [p[1] for p in pts_all]
    advance = max(180.0, (max(xs) - min(xs)) + 100.0)
    info = {
        "strokes": len(out_strokes),
        "points": [len(st) for st in out_strokes],
        "minX": min(xs), "maxX": max(xs),
        "minY": min(ys), "maxY": max(ys),
        "advance": advance,
    }
    return out_strokes, info


def fmt_points(pts):
    return ", ".join("{{{:.1f}f, {:.1f}f}}".format(x, y) for x, y in pts)


def java_escape_key(ch):
    if ch == "\\":
        return "\\\\"
    if ch == '"':
        return "\\\""
    return ch


def write_java(out_path, glyphs, font_sha):
    lines = []
    lines.append("package com.ruisui.fangsong.core;")
    lines.append("")
    lines.append("/**")
    lines.append(" * Generated offline by tools/extract_kalam_formula.py from Kalam Regular")
    lines.append(" * (SIL OFL 1.1, Copyright 2014 Indian Type Foundry). Do not edit by hand;")
    lines.append(" * re-run the extractor instead. The TTF is a build-time input and is not")
    lines.append(" * packaged into the APK.")
    lines.append(" *")
    lines.append(" * Font SHA-256: " + font_sha)
    lines.append(" * Coordinates: 1000-unit em, y down, baseline y=760.")
    lines.append(" */")
    lines.append("final class KalamFormulaData {")
    lines.append("    /** SHA-256 of the offline Kalam Regular TTF used to generate this data. */")
    lines.append("    static final String FONT_SHA256 = \"" + font_sha + "\";")
    lines.append("    /** Number of glyphs extracted from the font (digits, Latin, operators, punctuation, symbols). */")
    lines.append("    static final int EXTRACTED_GLYPH_COUNT = " + str(len(glyphs)) + ";")
    lines.append("    private KalamFormulaData() {}")
    lines.append("")
    lines.append("    static void registerAll() {")
    for ch in EXTRACT_CHARS:
        strokes = glyphs.get(ch)
        if not strokes:
            continue
        # Advance uses the normalised ink width + 0.10em bearings (matching
        # HandwrittenFormulaRenderer.GLYPH_LEFT_BEARING + RIGHT_BEARING).
        allp = [p for st in strokes for p in st]
        xs = [p[0] for p in allp]
        adv = max(180.0, (max(xs) - min(xs)) + 100.0)
        args = []
        for st in strokes:
            args.append("new float[][]{" + fmt_points(st) + "}")
        lines.append("        HandwrittenMathGlyphs.add(\"{}\", {:.1f}f, {});".format(
            java_escape_key(ch), adv, ", ".join(args)))
    lines.append("    }")
    lines.append("}")
    with open(out_path, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")


def render_sheet(path, glyphs, font_path):
    """Small offline sanity sheet of the extracted skeleton strokes."""
    cell = 130
    cols = 13
    rows = (len(glyphs) + cols - 1) // cols
    img = Image.new("RGB", (cols * cell, rows * cell), (250, 250, 247))
    draw = ImageDraw.Draw(img)
    font = ImageFont.truetype(font_path, 16)
    for idx, ch in enumerate(EXTRACT_CHARS):
        if ch not in glyphs:
            continue
        cx = (idx % cols) * cell
        cy = (idx // cols) * cell
        draw.rectangle([cx, cy, cx + cell - 1, cy + cell - 1], outline=(225, 230, 235))
        draw.text((cx + 4, cy + 2), ch, font=font, fill=(120, 130, 140))
        scale = 0.105
        for st in glyphs[ch]:
            pts = [(cx + cell * 0.5 + (x - 500) * scale,
                    cy + cell * 0.22 + (y - 180) * scale) for x, y in st]
            draw.line(pts, fill=(25, 35, 50), width=2)
            for p in pts:
                draw.ellipse([p[0] - 1.4, p[1] - 1.4, p[0] + 1.4, p[1] + 1.4],
                             fill=(200, 60, 50))
    img.save(path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--font", default="tools/fonts/Kalam-Regular.ttf")
    ap.add_argument("--out", default="src/com/ruisui/fangsong/core/KalamFormulaData.java")
    ap.add_argument("--log", default="evidence/v118/r24-kalam-extract.log")
    ap.add_argument("--sheet", default="")
    args = ap.parse_args()

    with open(args.font, "rb") as f:
        font_sha = hashlib.sha256(f.read()).hexdigest()
    font = ImageFont.truetype(args.font, SIZE)
    font_info = font_glyph_info(args.font)
    glyphs = {}
    logs = []
    logs.append("font=" + args.font)
    logs.append("font_sha256=" + font_sha)
    logs.append("render_size_px=" + str(SIZE))
    logs.append("skeleton=medial_axis")
    logs.append("em=1000 baseline=760")
    logs.append("spur_prune_units={:.1f} junction_merge_units={:.1f} min_component_units={:.1f}".format(
        SPUR_LEN * EM / SIZE, JUNCTION_MERGE * EM / SIZE, MIN_COMPONENT * EM / SIZE))
    for ch in EXTRACT_CHARS:
        cp = ord(ch)
        if cp not in font_info:
            raise SystemExit("font has no real glyph for {} U+{:04X} (missing/.notdef/empty)".format(
                ch, cp))
        gname, ob = font_info[cp]
        strokes, info = extract_glyph(font, ch)
        if strokes is None:
            raise SystemExit("extract failed for {} U+{:04X} glyph={} {}".format(
                ch, cp, gname, info.get("error")))
        glyphs[ch] = strokes
        logs.append(
            "glyph={} cp=U+{:04X} font_glyph={} outline_bbox=({:.1f},{:.1f})-({:.1f},{:.1f}) strokes={} points={} bbox=({:.1f},{:.1f})-({:.1f},{:.1f}) advance={:.1f}".format(
                ch, cp, gname, ob[0], ob[1], ob[2], ob[3],
                info["strokes"], "/".join(str(n) for n in info["points"]),
                info["minX"], info["minY"], info["maxX"], info["maxY"], info["advance"]))
    if len(glyphs) != len(EXTRACT_CHARS):
        raise SystemExit("missing extracted glyphs: {}".format(
            [c for c in EXTRACT_CHARS if c not in glyphs]))
    write_java(args.out, glyphs, font_sha)
    if args.log:
        os.makedirs(os.path.dirname(args.log) or ".", exist_ok=True)
        with open(args.log, "w", encoding="utf-8") as f:
            f.write("\n".join(logs) + "\n")
    if args.sheet:
        render_sheet(args.sheet, glyphs, args.font)
    print("\n".join(logs))


if __name__ == "__main__":
    main()
