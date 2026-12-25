"""Builds the Algerian Darija (Arabizi) word list for TT9.
Sources: curated core list (algerian_core.txt), UD Maghrebi Arabic-French Arabizi treebank
(Algerian, CC BY-SA 4.0; only tokens tagged as Algerian/Arabic), and the unlabeled NArabizi
crawl (Seddah et al. 2020), used only for common words that are not French/English and not
typical of other dialects."""
import re, sys, os, math, collections, glob
core_path, ud_dir, crawl_dir, fr_dict, en_dict, out = sys.argv[1:7]
VALID = re.compile(r"^(?=.*[a-z])[a-z235789]{2,}$")

core = []
for line in open(core_path, encoding="utf-8"):
    w = line.strip().lower()
    if w and not w.startswith("#") and VALID.match(w) and w not in core:
        core.append(w)

tb = collections.Counter()
for f in glob.glob(os.path.join(ud_dir, "*.conllu")):
    for line in open(f, encoding="utf-8"):
        p = line.rstrip("\n").split("\t")
        if len(p) != 10 or "-" in p[0] or "." in p[0]:
            continue
        m = re.search(r"LangO=([^|\s]+)", p[9])
        if m and m.group(1).startswith("ar"):
            w = p[1].lower()
            if VALID.match(w):
                tb[w] += 1

fr = {l.split("\t")[0].strip().lower() for l in open(fr_dict, encoding="utf-8")}
en = {l.split("\t")[0].strip().lower() for l in open(en_dict, encoding="utf-8")}
NOT_ALGERIAN = set("""
bghit bghina bghiti bghit kanbghik kanbghi daba bzaf mzyan mzyana mzyanin wakha wa5a dyal dyali dyalek chno chnou
hadchi ghadi ghan kandir kanmchi kayna kaynin 3lach? safi
barcha brcha chbik behi famma fama chnowa chnia mta3 mte3 brabi yesser 3lech tawa taw nheb? chniya
7aga msh mosh ezay ezzay izay keda kda 3ayz 3ayza awy aawy enta delwa2ty dlw2ty ba2a la2 2ana bta3 elly
shu shou kteer ktir hek hayda halla2 bade baddi
""".split())

crawl = collections.Counter()
for f in glob.glob(os.path.join(crawl_dir, "arabizi_*crawl*.txt")):
    for line in open(f, encoding="utf-8", errors="ignore"):
        for t in re.split(r"[^a-z0-9]+", line.lower()):
            if VALID.match(t):
                crawl[t] += 1

FRENCH_STOP = set("""de et le les est pour que qui avec sur au on si elle une un des du en il je tu nous vous ils
pas plus ce cette ces son ses mes tes par dans sont ans svp lol mp3 xxxx te tout mon ton sa ne se""".split())

def looks_bad(w):
    return (
        w in NOT_ALGERIAN or w in FRENCH_STOP
        or len(w) > 14
        or (re.search(r"([a-z])\1\1", w) and not re.fullmatch(r"h+", w))  # bezaaaaf, 3andiii
        or re.match(r"^(dyal|dyaw|lhadchi|kolchi)", w)  # Moroccan
        or re.match(r"^kan(?!et|ou|t$|$)[a-z0-9]{3,}", w)  # Moroccan present tense: kandir, kanfakar
        or re.match(r"^makayn", w)
    )

score = collections.Counter()
for w, c in tb.items():
    if not looks_bad(w) and (c >= 3 or (w not in fr and w not in en)):
        score[w] += 20 * c + crawl.get(w, 0)
for w, c in crawl.items():
    if c >= 10 and w not in fr and w not in en and not looks_bad(w) and "2" not in w and len(w) >= 3:
        score[w] += c

mx = max(score.values())
freq = {}
for w, s in score.items():
    freq[w] = max(1, int(round(200 * math.log(s + 1) / math.log(mx + 1)))) if s > 1 else 0
# the curated words are the most common ones in everyday writing
for i, w in enumerate(core):
    freq[w] = max(freq.get(w, 0), 250 - min(i // 4, 100))

rows = sorted(freq.items(), key=lambda r: (-r[1], r[0]))
with open(out, "w", encoding="utf-8") as fo:
    for w, f in rows:
        fo.write(f"{w}\t{f}\n" if f else f"{w}\n")
print(len(rows), "words. core:", len(core), "treebank:", len(tb), "crawl-only:", len(set(score) - set(tb) - set(core)))
print([w for w, _ in rows[:60]])
