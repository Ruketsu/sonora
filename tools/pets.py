"""Собирает питомцев для shared/cats.json: у каждого один и тот же набор эмоций.

Зверь — карта 20×18 (левая половина зеркалится), место глаз и рта. Эмоции рисуются
по этим точкам, поэтому новый питомец сразу умеет всё. Запуск: python tools/pets.py
"""
import json
import pathlib

FILE = pathlib.Path(__file__).resolve().parents[1] / "shared" / "cats.json"
W, H = 20, 18

EMOTIONS = [
    ("normal", "Обычный"), ("happy", "Радость"), ("love", "Влюблён"), ("wink", "Подмигивает"), ("vibe", "Кайфует"),
    ("sing", "Подпевает"), ("sleep", "Спит"), ("sad", "Грусть"), ("angry", "Злость"), ("wow", "Удивление"),
]


def mirror(half, extra=()):
    """Левые 8 столбцов → 15 симметричных; extra — точки справа (хвост)."""
    rows = []
    for r in half:
        assert len(r) == 8, r
        rows.append(list((r + r[6::-1]).ljust(W, ".")))
    assert len(rows) == H, len(rows)
    for y, x, s in extra:
        for i, c in enumerate(s):
            if c != " ":
                rows[y][x + i] = c
    return ["".join(r) for r in rows]


BODY = ["..OOPPPP", ".OPPWWWW", ".OPPWWWW", ".OPPPWWW", ".OPPPPPP", ".OPDDPPP", "..OOOOOO"]
TAIL = [(12, 18, "OO"), (13, 17, "OPO"), (14, 16, "OPO"), (15, 13, "OOOPO"), (16, 13, "PPPO")]

PETS = [
    dict(id="cat", name="Котик", head=[7, 2], eyes=(3, 10, 6), mouth=(7, 9),
         face=[(7, 8, "N"), (6, 9, "O"), (8, 9, "O"), (7, 10, "O")],
         map=mirror(["..OO....", ".OKPO...", ".OKKPOOO", "OPPPPPPP", "OPLLPPPP", "OPPPPPPP", "OPPPPPPP", "OPPPPPPP", "OKKPPPPP", "OPPPPPPP", ".OPPPPPP"] + BODY, TAIL)),
    dict(id="dog", name="Пёсик", head=[7, 1], eyes=(3, 10, 5), mouth=(7, 9),
         face=[(6, 7, "E"), (7, 7, "E"), (8, 7, "E"), (7, 8, "O"), (6, 9, "O"), (8, 9, "O")],
         map=mirror(["........", "...OOOOO", ".OOPPPPP", "ODDOPPPP", "ODDPPPPP", "ODDPPPPP", "ODDPPPWW", "ODDPPWWW", "ODDPPWWW", ".OOPPWWW", "...OPPWW"] + BODY,
                    [(11, 15, "OO"), (12, 14, "OPPO"), (13, 15, "OPO"), (14, 14, "OPO"), (15, 13, "OPO"), (16, 13, "PO")])),
    dict(id="fox", name="Лисичка", head=[7, 3], eyes=(3, 10, 6), mouth=(7, 9),
         face=[(7, 8, "E"), (6, 9, "O"), (8, 9, "O")],
         map=mirror([".O......", "OPO.....", "OKPO....", "OKKPOOOO", "OPPPPPPP", "OPPPPPPP", "OPPPPPPP", "OPPPPPPP", "OWWPPPWW", ".OWWWWWW", "..OWWWWW"] + BODY,
                    [(9, 17, "OO"), (10, 16, "OWWO"), (11, 15, "OWWWO"), (12, 15, "OPPPO"), (13, 14, "OPPPPO"), (14, 14, "OPPPO"), (15, 13, "OPPPO"), (16, 13, "PPOO")])),
    dict(id="rabbit", name="Зайка", head=[7, 4], eyes=(3, 10, 7), mouth=(7, 10),
         face=[(7, 9, "N"), (6, 10, "O"), (8, 10, "O"), (7, 11, "W")],
         map=mirror(["...OO...", "..OPPO..", "..OKPO..", "..OKPO..", "..OKPOOO", ".OPPPPPP", "OPPPPPPP", "OPPPPPPP", "OPPPPPPP", "OKKPPPPP", "OPPPPPPP", ".OPPPPPP", "..OOPPPP"] + BODY[1:3] + BODY[4:],
                    [(13, 14, "OO"), (14, 14, "WWO"), (15, 14, "WWO"), (16, 14, "OO")])),
    dict(id="panda", name="Панда", head=[7, 2], eyes=(3, 10, 6), mouth=(7, 9),
         face=[(7, 8, "E"), (6, 9, "O"), (8, 9, "O")],
         map=mirror([".OOO....", "OPPPO...", "OPPPOOOO", "OPPWWWWW", "OWWWWWWW", "OWWPPWWW", "OWPPPWWW", "OWPPPWWW", "OWPPWWWW", "OWWWWWWW", ".OWWWWWW", "..OOOOOO", ".OPPPPPP", ".OPPPWWW", ".OPPWWWW", ".OWWWWWW", ".OPPPWWW", "..OOOOOO"])),
    dict(id="penguin", name="Пингвин", head=[7, 1], eyes=(3, 10, 6), mouth=(7, 9), beak=True,
         face=[(6, 8, "Y"), (7, 8, "Y"), (8, 8, "Y"), (7, 9, "G")],
         map=mirror(["........", "....OOOO", "..OOPPPP", ".OPPPPPP", ".OPWWPPP", "OPWWWWPP", "OPWWWWWP", "OPWWWWWW", "OPWWWWWW", "OPWWWWWW", ".OPWWWWW", "..OPPPPP", ".OPPWWWW", "OPPWWWWW", "OPOWWWWW", "OOOWWWWW", "..OPWWWW", "..YYYYOO"])),
    dict(id="owl", name="Совёнок", head=[7, 3], eyes=(3, 10, 6), mouth=(7, 9), beak=True,
         face=[(6, 8, "Y"), (7, 8, "Y"), (8, 8, "Y"), (7, 9, "G")],
         map=mirror([".O......", ".OO.....", ".OPO....", ".OPPOOOO", "OPLLLPPP", "OPWWWWPP", "OPWWWWPP", "OPWWWWPP", "OPWWWWPP", "OPPWWPPP", ".OPPPPPP", "..OPPPPP", ".OPPLWLW", "ODDPWLWL", "ODDPLWLW", "ODDPWLWL", ".OOPPPPP", "...YYYOO"])),
    dict(id="frog", name="Лягушонок", head=[7, 0], eyes=(3, 10, 2), mouth=(7, 6),
         face=[(6, 5, "D"), (8, 5, "D"), (4, 7, "O"), (5, 8, "O"), (6, 8, "O"), (7, 8, "O"), (8, 8, "O"), (9, 8, "O"), (10, 7, "O")], my=7,
         map=mirror(["..OOOO..", ".OPPPPO.", ".OPPPPOO", "OPPPPPPP", "OPPPPPPP", "OPPPPPPP", "OKKPPPPP", "OPPPPPPP", "OPPPPPPP", ".OPPPPPP", "..OOPPPP", ".OPPWWWW", "OPPWWWWW", "OPPWWWWW", "OPPPWWWW", "OPOPPPPP", "OPPOPPPP", ".OOOOOOO"])),
    dict(id="capybara", name="Капибара", head=[7, 3], eyes=(3, 10, 5), mouth=(7, 10),
         face=[(5, 8, "E"), (9, 8, "E"), (6, 10, "O"), (7, 10, "O"), (8, 10, "O")],
         map=mirror(["........", "........", ".OO.....", "OPDOOOOO", "OPPPPPPP", ".OPPPPPP", ".OPPPPPP", ".OPPLLLL", ".OPLLLLL", ".OLLLLLL", ".OLLLLLL", "..OLLLLL", ".OPOOOOO", ".OPPPPPP", ".OPPLLLL", ".OPPLLLL", ".OPDDPPP", "..OOOOOO"])),
    # Нарисованы раньше: карта берётся из файла, рот — из неё же.
    dict(id="dragon", name="Дракон", head=[7, 2], eyes=(3, 10, 6), mouth=(7, 9), keep=True, under="P"),
    dict(id="monkey", name="Обезьянка", head=[7, 0], eyes=(5, 8, 5), mouth=(7, 9), keep=True, clear="T", under="T",
         gone=[(4, 9), (5, 9), (8, 9), (9, 9), (10, 9), (5, 10), (6, 10), (7, 10), (8, 10)],
         face=[(4, 9, "E"), (10, 9, "E"), (5, 10, "E"), (6, 10, "E"), (7, 10, "E"), (8, 10, "E"), (9, 10, "E")]),
    dict(id="griffin", name="Грифончик", head=[7, 2], eyes=(3, 10, 5), mouth=(7, 9), beak=True, keep=True, under="W"),
]

NOTE = [(1, 0, "Z"), (2, 0, "Z"), (3, 0, "Z"), (1, 1, "Z"), (3, 1, "Z"), (0, 2, "Z"), (1, 2, "Z"), (2, 2, "Z"), (3, 2, "Z")]
HEART = [(0, 0, "R"), (2, 0, "R"), (0, 1, "R"), (1, 1, "R"), (2, 1, "R"), (1, 2, "R")]
ZZZ = [(0, 0, "Z"), (1, 0, "Z"), (2, 0, "Z"), (3, 0, "Z"), (2, 1, "Z"), (1, 2, "Z"), (0, 3, "Z"), (1, 3, "Z"), (2, 3, "Z"), (3, 3, "Z")]
ANGER = [(0, 0, "R"), (2, 0, "R"), (1, 1, "R"), (0, 2, "R"), (2, 2, "R")]
BANG = [(1, 0, "Y"), (1, 1, "Y"), (1, 3, "Y")]


def eyes(kind, x, y, left):
    """Глаз 2×2 с левым верхним углом (x, y); рисунки шириной 3 — чуть наружу."""
    a = x - 1 if left else x
    out = {"line": [(0, 1), (1, 1), (2, 1)], "arc": [(0, 1), (1, 0), (2, 1)], "cup": [(0, 0), (1, 1), (2, 0)]}.get(kind)
    if out:
        return [(a + i, y + j, "E") for i, j in out]
    if kind == "heart":
        return [(a + i, y - 1 + j, c) for i, j, c in HEART]
    if kind == "open":
        return [(x, y, "H"), (x + 1, y, "E"), (x, y + 1, "E"), (x + 1, y + 1, "E")]
    if kind == "big":
        return [(x, y - 1, "H"), (x + 1, y - 1, "E"), (x, y, "E"), (x + 1, y, "E"), (x, y + 1, "E"), (x + 1, y + 1, "E")]
    if kind == "sad":
        brow = [(a, y), (a + 1, y - 1)] if left else [(a + 2, y), (a + 1, y - 1)]
        tear = a if left else a + 2
        return [(x, y, "E"), (x + 1, y, "E"), (x, y + 1, "E"), (x + 1, y + 1, "E"), (tear, y + 2, "B"), (tear, y + 3, "B")] + [(i, j - 1, "E") for i, j in brow]
    if kind == "mad":
        brow = [(a, y - 1), (a + 1, y - 1), (a + 2, y)] if left else [(a + 2, y - 1), (a + 1, y - 1), (a, y)]
        return [(x, y + 1, "R"), (x + 1, y + 1, "R")] + [(i, j, "E") for i, j in brow]
    raise ValueError(kind)


def mouth(kind, x, y, beak):
    if beak:  # у клюва рот — раскрытая середина
        return [(x, y, "R")] if kind in ("open", "o") else []
    return {
        "smile": [(x - 2, y, "E"), (x - 1, y + 1, "E"), (x, y + 1, "E"), (x + 1, y + 1, "E"), (x + 2, y, "E")],
        "open": [(x - 1, y, "E"), (x, y, "E"), (x + 1, y, "E"), (x - 1, y + 1, "R"), (x, y + 1, "R"), (x + 1, y + 1, "R")],
        "o": [(x, y, "E"), (x - 1, y, "E"), (x - 1, y + 1, "E"), (x, y + 1, "R"), (x + 1, y, "E"), (x + 1, y + 1, "E")],
        "sad": [(x - 2, y + 1, "E"), (x - 1, y, "E"), (x, y, "E"), (x + 1, y, "E"), (x + 2, y + 1, "E")],
        "flat": [(x - 1, y, "E"), (x, y, "E"), (x + 1, y, "E")],
        "": [],
    }[kind]


# эмоция: левый глаз, правый глаз, рот, значок рядом, румянец
LOOK = {
    "happy": ("arc", "arc", "smile", None, True),
    "love": ("heart", "heart", "smile", HEART, False),
    "wink": ("arc", "open", "smile", None, False),
    "vibe": ("cup", "cup", "smile", NOTE, True),
    "sing": ("arc", "arc", "open", NOTE, False),
    "sleep": ("line", "line", "", ZZZ, False),
    "sad": ("sad", "sad", "sad", None, False),
    "angry": ("mad", "mad", "sad", ANGER, False),
    "wow": ("big", "big", "o", BANG, False),
}


def build(p, old):
    if p.get("keep"):
        src = old[p["id"]]
        base = [list(r) for r in src["map"]]
    else:
        base = [list(r) for r in p["map"]]
    assert len(base) == H and all(len(r) == W for r in base), p["id"]
    lx, rx, ey = p["eyes"]
    mx, my = p["mouth"]
    my = p.get("my", my)
    if p.get("under"):
        for x in (lx, lx + 1, rx, rx + 1):
            base[ey][x] = base[ey + 1][x] = p["under"]
    for x, y in p.get("gone", []):
        base[y][x] = p["clear"]
    clean = [r[:] for r in base]
    face = p.get("face", [])
    for x, y, c in face:
        base[y][x] = c
    nose = {(x, y) for x, y, c in face if c in "NYG" or (c == "E" and p["id"] != "monkey") or c == "D"}

    faces = {}
    for emo, (le, re_, mo, mark, blush) in LOOK.items():
        px = {}
        # Глаза рисуются отдельным слоем — сначала возвращаем под ними шерсть.
        for x0 in (lx, rx):
            for dx in (0, 1):
                for dy in (0, 1):
                    px[(x0 + dx, ey + dy)] = clean[ey + dy][x0 + dx]
        if mo or p.get("beak"):
            if mo and not p.get("beak"):
                for x, y, c in face:
                    if (x, y) not in nose:
                        px[(x, y)] = clean[y][x]
            for x, y, c in mouth(mo, mx, my, p.get("beak")):
                px[(x, y)] = c
        for x, y, c in eyes(le, lx, ey, True) + eyes(re_, rx, ey, False):
            px[(x, y)] = c
        if blush:
            for x in (lx - 1, lx, rx + 1, rx + 2):
                if clean[ey + 2][x] in "PLWTK" and (x, ey + 2) not in px:
                    px[(x, ey + 2)] = "K"
        if mark:
            for x, y, c in mark:
                px[(16 + x, 3 + y)] = c
        faces[emo] = [[x, y, c] for (x, y), c in px.items() if 0 <= x < W and 0 <= y < H and base[y][x] != c or (x, y) in {(a + i, ey + j) for a in (lx, rx) for i in (0, 1) for j in (0, 1)}]
    return dict(
        id=p["id"], name=p["name"], map=["".join(r) for r in base],
        eyes=[[x + dx, ey + dy, "H" if (dx, dy) == (0, 0) else "E"] for x in (lx, rx) for dy in (0, 1) for dx in (0, 1)],
        blink=[[x + dx, ey + 1] for x in (lx, rx) for dx in (0, 1)],
        head=p["head"], faces=faces,
    )


def furry(s):
    """Секретный питомец крупнее остальных — недостающие эмоции собираем на его сетке 25×25."""
    f = s["faces"]
    grid = s["map"]
    cells = [(x, y) for x, y, _ in s["eyes"]]
    clear = [[x, y, "H"] for x, y in dict.fromkeys(cells)]
    line = lambda xs, y: [[x, y, "E"] for x in xs]
    closed = lambda: line(range(7, 10), 12) + line(range(14, 17), 12)
    arc = lambda x: [[x, 12, "E"], [x + 1, 11, "E"], [x + 2, 12, "E"]]
    cup = lambda x: [[x, 11, "E"], [x + 1, 12, "E"], [x + 2, 11, "E"]]
    sing = [[11, 16, "R"], [12, 16, "R"], [11, 17, "E"], [12, 17, "E"], [10, 16, "E"], [13, 16, "E"]]
    at = lambda m: [[21 + x, 18 + y, c] for x, y, c in m]
    right = [[x, y, c] for x, y, c in s["eyes"] if x >= 14]
    f["wink"] = clear + arc(7) + right
    f["vibe"] = clear + cup(7) + cup(14) + at(NOTE)
    f["sing"] = clear + arc(7) + arc(14) + sing + at(NOTE)
    f["sleep"] = clear + closed() + at(ZZZ)
    assert len(grid[0]) == 25
    s["faces"] = {k: f[k] for k, _ in EMOTIONS if k != "normal"}
    s.pop("moods", None)
    return s


def main():
    d = json.loads(FILE.read_text(encoding="utf-8"))
    old = {s["id"]: s for s in d["styles"]}
    d["emotions"] = [{"id": i, "name": n} for i, n in EMOTIONS]
    d["styles"] = [build(p, old) for p in PETS] + [furry(old["furry"])]
    # Старый выбор: виды котика стали одним котиком, а сон, наушники и сердечко — эмоцией и шапкой.
    d["moved"] = {
        "sit": {"style": "cat"}, "face": {"style": "cat"}, "headphones": {"style": "cat", "hat": "phones"},
        "sleep": {"style": "cat", "emotion": "sleep"}, "heart": {"style": "cat", "emotion": "love"},
    }
    d["movedEmotions"] = {
        "purr": "vibe", "sly": "wink", "hiss": "angry", "meow": "sing", "loud": "wow", "chill": "vibe", "dream": "sleep", "snore": "sleep",
        "wake": "wow", "cozy": "sleep", "smile": "happy", "cry": "sad", "shy": "love", "broken": "sad", "send": "love", "fire": "angry",
        "proud": "happy", "rage": "angry", "sleepy": "sleep", "banana": "happy", "giggle": "happy", "ooh": "wow", "prank": "wink",
        "feather": "vibe", "upset": "angry", "wonder": "wow",
    }
    # hours — сколько часов музыки нужно; nights — ночей подряд; secret — название скрыто до награды.
    d["hats"] = [h for h in d["hats"] if h["id"] in ("none", "santa", "crown", "party", "bow", "cap")] + [
        {"id": "phones", "name": "Наушники", "down": 6, "map": [
            "...AAAAAAAAA...", ".AA.........AA.", "A.............A", "A.............A", "BB...........BB", "BB...........BB", "BB...........BB"]},
        {"id": "dj", "name": "Наушники DJ", "hours": 10, "down": 6, "map": [
            "...YYYYYYYYY...", ".YYGGGGGGGGGYY.", "Y.............Y", "G.............G", "RR...........RR", "RY...........YR", "RR...........RR"]},
        {"id": "top", "name": "Цилиндр", "hours": 50, "map": [
            "..AAAAAAA..", "..AWAAAAA..", "..AWAAAAA..", "..RRRRRRR..", "..RRRRRRR..", "AAAAAAAAAAA"]},
        {"id": "halo", "name": "Нимб", "hours": 100, "down": -2, "map": ["..YYYYY..", ".Y.....Y.", "..YYYYY.."]},
        {"id": "space", "name": "Космошлем", "hours": 250, "down": 9, "map": [
            "....WWWWWWW....", "..WW.......WW..", ".W...........W.", "W..HH.........W", "W.H...........W", "W.............W", "W.............W",
            "W.............W", "W.............W", "W.............W", "WB...........BW", ".WAAAAAAAAAAAW."]},
        {"id": "horns", "name": "Рожки", "nights": 7, "map": ["R.......R", "RR.....RR", ".RR...RR.", ".RR...RR."]},
        {"id": "unicorn", "name": "Рог единорога", "hours": 500, "secret": True, "map": [
            "..Y..", "..Y..", "..N..", ".YYY.", ".NNN.", ".YYY."]},
    ]
    n = {len(s["faces"]) for s in d["styles"]}
    assert n == {len(EMOTIONS) - 1}, n
    FILE.write_text(json.dumps(d, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8", newline="\n")
    print("питомцев:", len(d["styles"]), "эмоций:", len(EMOTIONS), "шапок:", len(d["hats"]))


if __name__ == "__main__":
    main()
