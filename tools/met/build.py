import json, sys, os, io, re, time, colorsys, urllib.request
from PIL import Image
"""Builds the ambient set: fetches each pick from The Met, trims frame edges and print margins, and scales it to
cover a 1920 x 1080 screen (the TV pans across the rest). Landscape-shaped works only: portraits would show as a
band across the middle. Usage: python3 -P -E build.py <out-dir>"""
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
PICKS = [435908, 437549, 437053, 435809, 437299, 436535, 437097, 438820, 435882, 437658, 438417, 436528, 436965, 437998, 436530, 436536, 436526, 436524, 435868, 435877, 435878, 435872, 435866, 435883, 437989, 437999, 437433, 437302, 437313, 438738, 437310, 437300, 901617, 437686, 437683, 437680, 437682, 436121, 54305, 36492, 56787, 56216, 49935, 49938, 49941, 36498, 36496, 45294, 36937, 36521, 37027, 36531, 36977, 36932, 49156, 39799, 10154, 11311, 11050, 10481, 10497, 11310, 10796, 11229]
works = [{"id": i} for i in PICKS]
API = "https://collectionapi.metmuseum.org/public/collection/v1/objects/"
def fetch(url, js=False):
    req = urllib.request.Request(url, headers={"User-Agent": "telly-art-curation/1.0"})
    with urllib.request.urlopen(req, timeout=120) as r: data = r.read()
    return json.loads(data) if js else data
try: done = {e["id"]: e for e in json.load(open(out + "/met.json"))}
except Exception: done = {}
Image.MAX_IMAGE_PIXELS = 400_000_000
for e in works:
    oid = e["id"]
    if oid in done: continue
    try:
        o = fetch(API + str(oid), js=True); time.sleep(0.8)
        data = fetch(o["primaryImage"])
    except Exception as ex:
        print("fail", oid, ex, flush=True); time.sleep(20); continue
    if data[:2] != b"\xff\xd8": print("blocked", oid, flush=True); time.sleep(30); continue
    im = Image.open(io.BytesIO(data)).convert("RGB")
    # Trim frame edges, unpainted canvas and print margins so only the image fills the screen.
    inset = .065 if o.get("department") == "Asian Art" else .025
    W, H = im.size
    im = im.crop((int(W * inset), int(H * inset), int(W * (1 - inset)), int(H * (1 - inset))))
    W, H = im.size
    s = max(1920 / W, 1080 / H)
    im = im.resize((round(W * s), round(H * s)), Image.LANCZOS)
    name = f"met_{oid}.webp"
    im.save(f"{out}/{name}", "WEBP", quality=80, method=6)
    # Prints carry their series in the title; the label shows the work's own name.
    title = re.split(r",? from the (?:series|album)\b", o["title"])[0].strip()
    done[oid] = {"id": oid, "file": name, "title": title, "artist": o["artistDisplayName"], "date": o["objectDate"],
                 "w": im.size[0], "h": im.size[1]}
    json.dump(list(done.values()), open(out + "/met.json", "w"), indent=1, ensure_ascii=False)
    print(oid, im.size, os.path.getsize(f"{out}/{name}") // 1024, "KB", flush=True)
    del data
    time.sleep(1.0)
print("done", len(done), "of", len(works), flush=True)
