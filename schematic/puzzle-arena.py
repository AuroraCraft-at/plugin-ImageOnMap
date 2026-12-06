#!/usr/bin/env python3
"""Weihnachtliche Bildpuzzle-Arena: 6×6 Raster, 32 Spielerfelder (8×8 smooth_quartz), Mitte = Bühne mit Buzzer.
Schematic (Sponge v3) mit Offset: Einfügen mittig, Boden = Block unter den Füßen."""
import gzip, math, struct, sys
import numpy as np

C = 12            # Zellgröße: Rand(1)+Rahmen(1)+Feld(8)+Rahmen(1)+Rand(1)
G = 6             # 6×6 Zellen
M = 7             # Außenrand Deko
W = L = G * C + 2 * M
H = 22
rng = np.random.default_rng(2612)

pal = {"minecraft:air": 0}
def pid(n):
    if n not in pal: pal[n] = len(pal)
    return pal[n]
blocks = np.zeros((H, L, W), dtype=np.int32)   # y, z, x
def setb(x, y, z, n):
    if 0 <= x < W and 0 <= z < L and 0 <= y < H: blocks[y, z, x] = pid(n)
def getb(x, y, z):
    if 0 <= x < W and 0 <= z < L and 0 <= y < H: return blocks[y, z, x]
    return -1

FENCE = "minecraft:spruce_fence[east=false,north=false,south=false,waterlogged=false,west=false]"
LEAF = "minecraft:spruce_leaves[distance=7,persistent=true,waterlogged=false]"
LOG = "minecraft:spruce_log[axis=y]"
SNOW = "minecraft:snow[layers=1]"

# Untergrund
for x in range(W):
    for z in range(L):
        setb(x, 0, z, "minecraft:snow_block")

def ist_buehne(i, j): return i in (2, 3) and j in (2, 3)

felder = []
for j in range(G):
    for i in range(G):
        if ist_buehne(i, j): continue
        x0, z0 = M + i * C, M + j * C
        # Zuckerstangen-Rahmen (Offset 1 und 10)
        for a in range(1, 11):
            for (x, z) in ((x0 + a, z0 + 1), (x0 + a, z0 + 10), (x0 + 1, z0 + a), (x0 + 10, z0 + a)):
                farbe = "red" if (x + z) % 2 == 0 else "white"
                setb(x, 0, z, f"minecraft:{farbe}_concrete")
        # Spielfeld 8×8 – einziger smooth_quartz im ganzen Bau (Plugin erkennt die Felder daran)
        for a in range(8):
            for b in range(8):
                setb(x0 + 2 + a, 0, z0 + 2 + b, "minecraft:smooth_quartz")
        felder.append((x0 + 2, z0 + 2))

# Laternen an den Wegkreuzungen
def laterne(x, z, hoehe=3):
    for i in range(hoehe): setb(x, 1 + i, z, FENCE)
    setb(x, 1 + hoehe, z, "minecraft:lantern[hanging=false,waterlogged=false]")
for i in range(G + 1):
    for j in range(G + 1):
        if 2 < i < 4 and 2 < j < 4: continue   # Bühnenmitte
        laterne(M + i * C - (1 if i == G else 0), M + j * C - (1 if j == G else 0))

# ---- Bühne (Zellen 2..3) ----
bx0, bz0 = M + 2 * C, M + 2 * C
bx1, bz1 = bx0 + 2 * C - 1, bz0 + 2 * C - 1
cx, cz = (bx0 + bx1) // 2, (bz0 + bz1) // 2
for x in range(bx0 + 1, bx1):
    for z in range(bz0 + 1, bz1):
        rand = x in (bx0 + 1, bx1 - 1) or z in (bz0 + 1, bz1 - 1)
        setb(x, 0, z, "minecraft:gold_block" if rand else ("minecraft:red_concrete" if (x // 2 + z // 2) % 2 else "minecraft:green_concrete"))

# Podest + Buzzer in der Mitte
for dx in range(-2, 3):
    for dz in range(-2, 3):
        setb(cx + dx, 1, cz + dz, "minecraft:white_concrete" if max(abs(dx), abs(dz)) == 2 else "minecraft:gold_block")
for dx in range(-1, 2):
    for dz in range(-1, 2):
        setb(cx + dx, 2, cz + dz, "minecraft:gold_block")
setb(cx, 3, cz, "minecraft:red_concrete")
setb(cx, 4, cz, "minecraft:crimson_button[face=floor,facing=north,powered=false]")
# Treppen zum Podest auf allen vier Seiten
for d, f in ((( 0, -3), "south"), ((0, 3), "north"), ((-3, 0), "east"), ((3, 0), "west")):
    setb(cx + d[0], 1, cz + d[1], f"minecraft:spruce_stairs[facing={f},half=bottom,shape=straight,waterlogged=false]")

def fichte(x0, z0, hoehe, schmuck=True):
    for y in range(1, hoehe): setb(x0, y, z0, LOG)
    for i in range(hoehe - 2):
        y = 3 + i
        frac = 1 - i / (hoehe - 2)
        rad = max(0.6, frac * (hoehe / 3.2)) * (0.85 if i % 2 else 1.0)
        R = int(math.ceil(rad))
        for dx in range(-R, R + 1):
            for dz in range(-R, R + 1):
                if dx * dx + dz * dz <= rad * rad + 0.3 and getb(x0 + dx, y, z0 + dz) == 0:
                    b = LEAF
                    if schmuck and dx * dx + dz * dz >= (rad - 1) ** 2 and rng.random() < 0.18:
                        b = ["minecraft:red_concrete", "minecraft:gold_block", "minecraft:light_blue_concrete",
                             "minecraft:glowstone", "minecraft:shroomlight"][rng.integers(5)]
                    setb(x0 + dx, y, z0 + dz, b)
    top = hoehe + 1
    setb(x0, top - 1, z0, LEAF)
    if schmuck:
        setb(x0, top, z0, "minecraft:gold_block"); setb(x0, top + 1, z0, "minecraft:glowstone")
        for d in (-1, 1):
            setb(x0 + d, top + 1, z0, "minecraft:gold_block"); setb(x0, top + 1, z0 + d, "minecraft:gold_block")
        setb(x0, top + 2, z0, "minecraft:gold_block")

FARBEN = [("red", "white"), ("green", "red"), ("blue", "white"), ("white", "red"), ("purple", "yellow"), ("yellow", "red")]
def geschenk(x0, z0, w, d, hh):
    box, band = FARBEN[rng.integers(len(FARBEN))]
    mx, mz = x0 + w // 2, z0 + d // 2
    for x in range(x0, x0 + w):
        for z in range(z0, z0 + d):
            for y in range(1, 1 + hh):
                setb(x, y, z, f"minecraft:{band}_wool" if (x == mx or z == mz) else f"minecraft:{box}_wool")
    setb(mx, 1 + hh, mz, f"minecraft:{band}_carpet")

# Bäume in den Bühnenecken + Geschenke
for (tx, tz) in ((bx0 + 5, bz0 + 5), (bx1 - 5, bz0 + 5), (bx0 + 5, bz1 - 5), (bx1 - 5, bz1 - 5)):
    fichte(tx, tz, 14)
    sx, sz = (1 if tx < cx else -1), (1 if tz < cz else -1)
    geschenk(tx + sx * 3, tz + sz * 1, 2, 2, 1)
    geschenk(tx + sx * 1, tz + sz * 3, 2, 2, 2)

# ---- Außenrand: Tannen, Zuckerstangen an den Eingängen, Schnee ----
def zuckerstange(x, z, d):
    for i in range(6): setb(x, 1 + i, z, "minecraft:red_concrete" if i % 2 else "minecraft:white_concrete")
    setb(x, 7, z, "minecraft:red_concrete"); setb(x + d[0], 7, z + d[1], "minecraft:white_concrete")
    setb(x + 2 * d[0], 6, z + 2 * d[1], "minecraft:red_concrete")

mitte = W // 2
for (x, z, d) in ((mitte - 3, 2, (1, 0)), (mitte + 2, 2, (-1, 0)), (mitte - 3, L - 3, (1, 0)), (mitte + 2, L - 3, (-1, 0)),
                  (2, mitte - 3, (0, 1)), (2, mitte + 2, (0, -1)), (W - 3, mitte - 3, (0, 1)), (W - 3, mitte + 2, (0, -1))):
    zuckerstange(x, z, d)
for k in range(5, W - 4, 9):
    for (x, z) in ((k, 3), (k, L - 4), (3, k), (W - 4, k)):
        if abs(x - mitte) < 6 or abs(z - mitte) < 6: continue
        fichte(x, z, int(rng.integers(8, 11)), schmuck=rng.random() < 0.4)

# Schneeschicht auf Wegen/Außenrand (nicht auf Feldern, Rahmen, Bühne)
for x in range(W):
    for z in range(L):
        if blocks[0, z, x] == pal["minecraft:snow_block"] and blocks[1, z, x] == 0 and rng.random() < 0.35:
            setb(x, 1, z, SNOW)
# Schnee auf Baumspitzen/Blättern
leaf = pal[LEAF]
for x in range(W):
    for z in range(L):
        for y in range(H - 2, 0, -1):
            b = blocks[y, z, x]
            if b == leaf and blocks[y + 1, z, x] == 0 and rng.random() < 0.7:
                blocks[y + 1, z, x] = pid(SNOW); break
            if b != 0: break

# ---------- NBT (Sponge v3) ----------
def s_(t):
    b = t.encode(); return struct.pack(">H", len(b)) + b
def tag(tid, n, p): return bytes([tid]) + s_(n) + p
def t_short(n, v): return tag(2, n, struct.pack(">h", v))
def t_int(n, v): return tag(3, n, struct.pack(">i", v))
def t_bytes(n, v): return tag(7, n, struct.pack(">i", len(v)) + bytes(v))
def t_ints(n, v): return tag(11, n, struct.pack(">i", len(v)) + b"".join(struct.pack(">i", i) for i in v))
def t_comp(n, items): return tag(10, n, b"".join(items) + b"\x00")
def t_list_empty(n): return tag(9, n, bytes([10]) + struct.pack(">i", 0))
def varints(arr):
    out = bytearray()
    for v in arr:
        v = int(v)
        while v >= 0x80: out.append((v & 0x7F) | 0x80); v >>= 7
        out.append(v)
    return out

off = [-(W // 2), -1, -(L // 2)]   # Mitte; Boden = Block unter den Füßen
schem = t_comp("Schematic", [
    t_int("Version", 3), t_int("DataVersion", 4189),
    t_short("Width", W), t_short("Height", H), t_short("Length", L),
    t_ints("Offset", off),
    t_comp("Metadata", [t_int("WEOffsetX", off[0]), t_int("WEOffsetY", off[1]), t_int("WEOffsetZ", off[2])]),
    t_comp("Blocks", [t_comp("Palette", [t_int(k, v) for k, v in pal.items()]),
                      t_bytes("Data", varints(blocks.reshape(-1))), t_list_empty("BlockEntities")]),
])
out = sys.argv[1] if len(sys.argv) > 1 else "puzzle-arena.schem"
with gzip.open(out, "wb") as f: f.write(t_comp("", [schem]))

# ---------- Vorschau (Draufsicht) ----------
from PIL import Image
COL = {"snow_block": (238, 244, 250), "snow": (250, 252, 255), "smooth_quartz": (228, 222, 212), "red_concrete": (160, 35, 35),
       "white_concrete": (225, 228, 230), "green_concrete": (75, 95, 35), "gold_block": (246, 208, 61), "spruce_leaves": (40, 80, 48),
       "spruce_log": (58, 38, 22), "glowstone": (255, 230, 140), "shroomlight": (240, 146, 70), "light_blue_concrete": (60, 140, 200),
       "lantern": (255, 200, 90), "spruce_fence": (110, 80, 50), "crimson_button": (220, 20, 20), "spruce_stairs": (115, 85, 50)}
WOOL = {"red": (170, 40, 40), "white": (235, 235, 235), "green": (60, 110, 30), "blue": (50, 60, 160), "purple": (120, 50, 170), "yellow": (245, 200, 40)}
def col_of(n):
    n = n.split("[")[0].split(":")[1]
    if n in COL: return COL[n]
    for k, v in WOOL.items():
        if n in (k + "_wool", k + "_carpet"): return v
    return (255, 0, 255)
inv = {v: k for k, v in pal.items()}
img = np.zeros((L, W, 3))
for x in range(W):
    for z in range(L):
        y = H - 1
        while y > 0 and (blocks[y, z, x] == 0 or inv[blocks[y, z, x]].startswith("minecraft:snow[")): y -= 1
        c = np.array(col_of(inv[blocks[y, z, x]]), float)
        img[z, x] = np.clip(c * (0.75 + 0.25 * y / 12), 0, 255)
Image.fromarray(img.astype(np.uint8)).resize((W * 6, L * 6), Image.NEAREST).save(out.replace(".schem", "-vorschau.png"))
print(out, "Größe", W, "x", L, "x", H, "Felder:", len(felder), "Palette:", len(pal))
