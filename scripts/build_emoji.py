import json, sys, unicodedata, re, os
src, out = sys.argv[1], sys.argv[2]
en = json.load(open(os.path.join(src, "en/compact.json"), encoding="utf-8"))
fr = {e["hexcode"]: e for e in json.load(open(os.path.join(src, "fr/compact.json"), encoding="utf-8"))}

# Darija (Arabizi) keywords, written for this keyboard
DARIJA = {
 "😂": "dhk mdhk nedhak hhh hhhh", "🤣": "dhk mdhk hhh hhhh", "😅": "hhh", "😊": "farhan fer7an", "🙂": "mlih",
 "😍": "zina chaba nhabek n7abek", "😘": "bousa", "❤️": "9albi qalbi hob 7ob nhabek n7abek habibi 7bibi",
 "💔": "9albi mjrouh 7zin", "😢": "7zin hzin nbki", "😭": "nbki 7zin", "😡": "za3fan m9ele9 mqalaq", "😤": "za3fan",
 "😴": "n3ass r9od ragued", "👍": "saha mlih wah", "👌": "mlih nichan", "🙏": "saha sahit ya3tik nchallah inchallah",
 "👋": "salam slm bslama besslama", "🎉": "mabrouk mbrouk", "🥳": "mabrouk 3id", "🌙": "ramdan ramadan 3id",
 "🍵": "atay tay kas", "☕": "kahwa 9ahwa qahwa", "🔥": "nar", "😱": "khle3t khalt", "🤔": "nkhamem",
 "😎": "chaba", "💪": "9wi qwi", "🐑": "kebch 3id", "🇩🇿": "dzayer djazair dzair bled lbled khadra lkhadra",
 "⚽": "koura match khadra lkhadra", "🤲": "du3a", "🍞": "khobz kesra", "☀️": "chems", "🌧️": "chta", "🏠": "dar ddar",
 "🚗": "tonobil tomobil loto", "💰": "drahem dra7em", "😋": "bnin bnina", "🙈": "7echma hechma", "🤗": "3ne9",
 "🤦": "yarabi", "😳": "7echma hechma", "🥰": "nhabek n7abek", "💯": "mlih", "🙄": "yezzi barka berk", "✅": "saha",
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
🌙 🍵 ☕ 🇩🇿 🤲 ⚽ 😪 😮 😛 😝 🤑 🤐 😶 😷 🤒 🤕 🤢 🤮 🥶 😵 🤯 🤠 😕 😟 😲 😖 😣 😫 🥱 😠 🤬 👿 👻 👽 🤖 😺""".split()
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
