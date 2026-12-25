"""Builds the 'Darija Mix' word list: Algerian Darija (Arabizi) + the most common French and English words."""
import re, sys
dz_path, fr_path, en_path, out = sys.argv[1:5]
MAX_FR, MAX_EN = 60000, 50000
LETTERS = "abcdefghijklmnopqrstuvwxyzàâæçéèêëîïôœùûüÿ"
VALID = re.compile("^[" + LETTERS + LETTERS.upper() + "235789'.-]+$")

def read(path):
    rows = []
    for line in open(path, encoding="utf-8"):
        p = line.rstrip("\n").split("\t")
        w = p[0].strip()
        f = int(p[1]) if len(p) > 1 and p[1].strip().isdigit() else 0
        if w and VALID.match(w):
            rows.append((w, f))
    return rows

words = {}
def add(rows, limit=None, scale=1.0):
    rows = sorted(rows, key=lambda r: -r[1])
    if limit:
        rows = [r for r in rows if r[1] > 0][:limit]
    for w, f in rows:
        f = int(round(f * scale))
        if words.get(w, -1) < f:
            words[w] = f

add(read(dz_path))
add(read(fr_path), MAX_FR)
add(read(en_path), MAX_EN)

# a word may exist only once, regardless of the source
with open(out, "w", encoding="utf-8") as fo:
    for w, f in sorted(words.items(), key=lambda r: (-r[1], r[0])):
        fo.write(f"{w}\t{f}\n" if f else f"{w}\n")
print(len(words), "words")
