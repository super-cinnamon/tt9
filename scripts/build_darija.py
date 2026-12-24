import csv, glob, math, re, sys, collections, os
src = sys.argv[1]; out = sys.argv[2]
TOKEN = re.compile(r"[a-z2-9]+")
VALID = re.compile(r"^(?=.*[a-z])[a-z235789]+$")
counts = collections.Counter()
def toks(text):
    text = text.lower().replace("’", "'")
    for t in re.split(r"[^a-z0-9]+", text):
        if VALID.match(t) and len(t) >= 2:
            yield t
with open(os.path.join(src, "sentences/sentences.csv"), encoding="utf-8") as f:
    for row in csv.DictReader(f):
        for t in toks(row.get("darija", "")):
            counts[t] += 1
vocab = set()
files = glob.glob(os.path.join(src, "syntactic categories/*.csv")) + glob.glob(os.path.join(src, "semantic categories/*.csv"))
for path in files:
    with open(path, encoding="utf-8") as f:
        for row in csv.DictReader(f):
            for k, v in row.items():
                if k is None or v is None or k in ("eng", "darija_ar") or "ar" in k.lower().split("_")[-1:]:
                    continue
                for t in toks(v):
                    vocab.add(t)
# words seen only once in the sentences (and not in the curated vocabulary) are often typos
words = {w for w, c in counts.items() if c >= 2} | vocab
rows = []
mx = max(counts.values())
for w in words:
    c = counts.get(w, 0)
    freq = max(1, int(round(250 * math.log(c + 1) / math.log(mx + 1)))) if c > 1 else 0
    rows.append((w, freq))
rows.sort(key=lambda r: (-r[1], r[0]))
with open(out, "w", encoding="utf-8") as f:
    for w, fr in rows:
        f.write(f"{w}\t{fr}\n" if fr else f"{w}\n")
print(len(rows), "words;", sum(1 for r in rows if r[1]), "with frequency")
print(rows[:40])
