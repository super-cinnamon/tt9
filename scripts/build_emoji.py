import json, sys, unicodedata, re, os
src, out = sys.argv[1], sys.argv[2]
en = json.load(open(os.path.join(src, "en/compact.json"), encoding="utf-8"))
fr = {e["hexcode"]: e for e in json.load(open(os.path.join(src, "fr/compact.json"), encoding="utf-8"))}

# Darija (Arabizi) keywords, written for this keyboard
DARIJA = {
 "😂": "dhk dahk mdhk hhh hhhh", "🤣": "dhk dahk hhh hhhh", "😅": "hhh", "😊": "farhan fer7an", "🙂": "mzyan",
 "😍": "zwin zwina kanbghik 3jbni", "😘": "bousa bosa", "❤️": "9alb qalb hob 7ob kanbghik habibi 7bibi",
 "💔": "9alb mjrouh 7zin", "😢": "7zin hzin bka", "😭": "kanbki bka 7zin", "😡": "m9l9 mqlq ghadab", "😤": "m9l9",
 "😴": "n3as n3ass", "👍": "wakha wa5a mzyan safi", "👌": "safi mzyan nadi", "🙏": "chokran choukran 3afak inchallah",
 "👋": "salam slm bslama beslama", "🎉": "mbrok mabrouk", "🥳": "mbrok 3id", "🌙": "ramadan ramdan 3id",
 "🍵": "atay ataye kas", "☕": "9ahwa qahwa kahwa", "🔥": "nari nar wa3r wa3er", "😱": "nari 5ayf khayf",
 "🤔": "kanfker fkr", "😎": "wa3r", "💪": "9wi qwi", "🐑": "7awli hawli 3id", "🇲🇦": "lmghrib maghrib mghrib",
 "⚽": "kora", "🤲": "du3a dua", "🍞": "khobz 5obz", "☀️": "chms chams", "🌧️": "chta", "🏠": "dar ddar",
 "🚗": "tomobil tonobil", "💰": "flous flouss", "😋": "bnin bnina", "🙈": "7chma 7chouma", "🤗": "3n9a 3naq",
 "🤦": "yarbi", "😳": "7chma", "🥰": "kanbghik", "🤍": "9alb", "💯": "mzyan", "🙄": "safi",
}

def fold(s):
    s = unicodedata.normalize("NFKD", s.lower())
    return "".join(c for c in s if not unicodedata.combining(c))

STOP = set("with of the and in on for de la le les et avec du des un une aux au en sur par pour".split())

def words(text):
    text = text.lower().replace("œ", "oe").replace("æ", "ae")
    return [w for w in re.split(r"[^a-z0-9]+", fold(text)) if len(w) >= 2 and not w.isdigit() and w not in STOP]

def norm(u):  # compare emoji without variation selectors
    return u.replace("\ufe0f", "")

# The most used emoji, roughly in order (based on Unicode's emoji frequency data). They come first.
POPULAR = """😂 ❤️ 🤣 👍 😭 🙏 😘 🥰 😍 😊 🎉 😁 💕 🥺 😅 🔥 ☺️ 🤦 ♥️ 🤷 🙄 😆 🤗 😉 🎂 🤔 👏 🙂 😳 🥳 😎 👌
💜 😔 💪 ✨ 💖 👀 😋 😏 😢 👉 💗 😩 💯 🌹 💞 🎈 💙 😃 😡 💐 😜 🙈 🤞 😄 🤤 🙌 🤪 ❣️ 😀 💋 💀 👇 💔 😌 💓 🤩 🙃
😬 😱 😴 🤭 😐 🌞 😒 😇 🌸 😈 🎶 ✌️ 🎊 🥵 😞 💚 ☀️ 🖤 💰 😚 👑 🎁 💥 🙋 ☹️ 😑 🥴 👈 💩 ✅ 👋 🌷 😤 🤍 🤝 😥 😓
🌙 🍵 ☕ 🇲🇦 🤲 ⚽ 😪 😮 😛 😝 🤑 🤐 😶 😷 🤒 🤕 🤢 🤮 🥶 😵 🤯 🤠 😕 😟 😲 😖 😣 😫 🥱 😠 🤬 👿 👻 👽 🤖 😺""".split()
pop_rank = {}
for i, u in enumerate(POPULAR):
    pop_rank.setdefault(norm(u), i)

darija = {norm(k): v for k, v in DARIJA.items()}
used = set()
rows = []
for e in en:
    if "group" not in e or e["group"] == 2 or "order" not in e:  # skip components (skin tone swatches) & regional letters
        continue
    kws = []
    def add(ws):
        for w in ws:
            if w not in kws:
                kws.append(w)
    add(words(e["label"]))
    f = fr.get(e["hexcode"], {})
    add(words(f.get("label", "")))
    d = darija.get(norm(e["unicode"]))
    if d:
        used.add(norm(e["unicode"]))
        add(d.split())
    add(w for t in e.get("tags", []) for w in words(t))
    add(w for t in f.get("tags", []) for w in words(t))
    rank = pop_rank.get(norm(e["unicode"]), -1)
    rows.append(((rank if rank >= 0 else 10000), e["order"], e["group"], e["unicode"], kws, rank))

missing = set(darija) - used
if missing: print("WARNING: Darija keys not found:", missing)
rows.sort()
with open(out, "w", encoding="utf-8") as fo:
    fo.write("# emoji\tgroup\tkeywords\tpopularity. Source: emojibase-data 18 (MIT), CLDR annotations (Unicode License) + Darija keywords\n")
    for _, order, group, uni, kws, rank in rows:
        fo.write(f"{uni}\t{group}\t{' '.join(kws)}\t{rank}\n")
    print("popular found:", sum(1 for r in rows if r[5] >= 0), "of", len(set(pop_rank)))
print(len(rows), "emojis,", os.path.getsize(out), "bytes")
