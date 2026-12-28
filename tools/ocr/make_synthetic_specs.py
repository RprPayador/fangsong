#!/usr/bin/env python3
"""Generate local-only stroke specs for offline OCR alignment verification.
Reads assets/glyphs.txt (committed glyph skeleton asset) and writes specs to the
output directory. The sample renders stay outside the repository/APK.
"""
import gzip, json, os, sys

root_path, out_dir = sys.argv[1], sys.argv[2]
os.makedirs(out_dir, exist_ok=True)
root = json.load(gzip.open(os.path.join(root_path, 'assets/glyphs.txt'), 'rt', encoding='utf-8'))

def make(name, render, hwr):
    strokes, ranges = [], []
    for i, ch in enumerate(render):
        g = root[ch]
        start = len(strokes)
        cx0 = i * 125.0
        for st in g:
            pts = []
            for p in st:
                if isinstance(p, (int, float)):
                    continue
                x, y = float(p[0]), float(p[1])
                pts.append((cx0 + 10.0 + (x / 1000.0) * 100.0,
                            20.0 + (1000.0 - y) / 1000.0 * 100.0))
            if len(pts) >= 2:
                strokes.append(pts)
        ranges.append((start, len(strokes) - 1))
    lines = ['NAME ' + name, 'RENDER ' + render, 'HWR ' + hwr, 'STROKES ' + str(len(strokes))]
    for st in strokes:
        lines.append('STROKE ' + ';'.join('%.2f,%.2f' % p for p in st))
    for s, e in ranges:
        lines.append('RANGE %d %d' % (s, e))
    open(os.path.join(out_dir, name + '.spec'), 'w', encoding='utf-8').write('\n'.join(lines) + '\n')

make('luyuqian_qian', '卢玉倩', '卢玉清')
make('luyuqing_qing', '卢玉情', '卢玉清')
make('qing_single', '情', '清')
make('qian_single', '倩', '清')
make('shiqing', '事情', '事清')
make('ganqing', '感情', '感清')
make('qianying', '倩影', '清影')
make('qing_confirm', '情', '情')
