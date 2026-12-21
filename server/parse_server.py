"""Gutbuster text reader: turns "what I ate" in plain words into food lines with a local model (Ollama).

Runs on the home server next to Ollama, listening on localhost only; reached by the phone over the private network.
    POST /parse  {"text": "...", "foods": ["pancakes", "lindt chocolate", ...]}
              -> {"items": [{"food", "amount", "unit", "meal", "dish"}], "secs": 12.3}
    foods: the user's own foods that share a word with the text (the app picks them), so the model can say which one is meant.
    GET  /health                  ->  {"ok": true, "model": "..."}
The model splits the text into foods and amounts and groups foods eaten as one plate; the app matches them to the
user's foods and decides the rest (products, variations, new dishes).
Standard library only. Usage: python3 parse_server.py [port] [model]
"""
import json, re, sys, time, urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ARGS = sys.argv[1:sys.argv.index("--test")] if "--test" in sys.argv else sys.argv[1:]
PORT = int(ARGS[0]) if ARGS else 8773
MODEL = ARGS[1] if len(ARGS) > 1 else "gemma3:4b"
OLLAMA = "http://127.0.0.1:11434/api/chat"
UNITS = {"g", "ml", "piece", "slice", "portion", "-"}
MEALS = {"breakfast", "lunch", "dinner", "snack", "-"}

SYSTEM = (
    "You list each food a person ate, one per line, as: food | amount | unit | meal | dish\n"
    "- food: lower case, the person's own words for that food only. Never put amounts or words like 'grams of', 'some', "
    "'a bit of' in it.\n"
    "- Split foods that were listed together (\"pancakes with maple syrup\" -> pancakes, maple syrup). "
    "Keep a cooked dish whole (\"beef shin ramen with egg\", \"bibimbap with bacon\").\n"
    "- amount: the number they said, else -. unit: g, ml, piece, slice, portion, or - when none. "
    "\"two sausages\" -> 2 | piece. Never invent an amount.\n"
    "- meal: breakfast, lunch, dinner, snack, or - when they did not say.\n"
    "- dish: when foods were eaten together on one plate (pancakes with maple syrup), the same short dish name on each of "
    "their lines; else -.\n"
    "No other text."
)
EXAMPLES = [
    ([], "53 grams of seahorses and a bit of streaky bacon, then chicken garam masala with white rice for dinner",
     "seahorses | 53 | g | - | -\nstreaky bacon | - | - | - | -\nchicken garam masala | - | - | dinner | chicken garam masala with rice\n"
     "white rice | - | - | dinner | chicken garam masala with rice"),
    ([], "jam on toast for breakfast, two sausages and a glass of apple juice. 200g pasta with 250g tomato sauce and 10g parmesan for lunch",
     "jam on toast | - | - | breakfast | -\nsausages | 2 | piece | - | -\napple juice | 1 | portion | - | -\n"
     "pasta | 200 | g | lunch | pasta with tomato sauce\ntomato sauce | 250 | g | lunch | pasta with tomato sauce\n"
     "parmesan | 10 | g | lunch | pasta with tomato sauce"),
]
COLUMNS = ["food", "amount", "unit", "meal", "dish"]


def prompt(text, foods):
    # The user's own food names were tried as a list to pick from (2026-12-21): gemma3:4b then invented foods, dropped
    # others and got slower, so it only splits; the app does the matching. foods is accepted and ignored for now.
    return text


def ask(text, foods=()):
    msgs = [{"role": "system", "content": SYSTEM}]
    for fs, q, a in EXAMPLES:
        msgs += [{"role": "user", "content": prompt(q, fs)}, {"role": "assistant", "content": a}]
    msgs.append({"role": "user", "content": prompt(text, list(foods)[:60])})
    body = json.dumps({"model": MODEL, "stream": False, "keep_alive": "24h", "options": {"temperature": 0}, "messages": msgs}).encode()
    req = urllib.request.Request(OLLAMA, body, {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.load(r)["message"]["content"]


def dash(v):
    v = v.strip()
    return "" if v in ("-", "", "none", "n/a") else v


def lines(out):
    items = []
    for line in out.splitlines():
        parts = [p.strip() for p in line.strip().strip("*• ").split("|")]
        if len(parts) < 2 or not parts[0] or parts[0].lower() == "food":
            continue
        parts += ["-"] * (len(COLUMNS) - len(parts))
        food = re.sub(r"^\d+(?:\.\d+)?\s*(?:g|grams?|ml)\s+(?:of\s+)?", "", parts[0].lower()).strip()
        try:
            amount = float(parts[1].replace(",", "."))
        except ValueError:
            amount = None
        unit = parts[2].lower().rstrip("s") if parts[2].lower().rstrip("s") in UNITS else "-"
        meal = parts[3].lower() if parts[3].lower() in MEALS else "-"
        items.append({"food": food, "amount": amount, "unit": unit, "meal": meal, "dish": dash(parts[4]).lower()})
    return items


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, obj):
        b = json.dumps(obj, ensure_ascii=False).encode()
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(b)))
        self.end_headers()
        self.wfile.write(b)

    def do_GET(self):
        if self.path == "/health":
            self.reply(200, {"ok": True, "model": MODEL})
        else:
            self.reply(404, {"error": "not found"})

    def do_POST(self):
        if self.path != "/parse":
            return self.reply(404, {"error": "not found"})
        try:
            n = int(self.headers.get("Content-Length", "0"))
            body = json.loads(self.rfile.read(min(n, 50000)) or b"{}")
            text = body.get("text", "").strip()
            foods = [str(f) for f in body.get("foods", [])]
        except (ValueError, AttributeError):
            return self.reply(400, {"error": "send JSON {\"text\": ...}"})
        if not text:
            return self.reply(400, {"error": "no text"})
        t = time.time()
        try:
            out = ask(text[:4000], foods)
        except Exception as e:  # Ollama down or too slow
            return self.reply(502, {"error": f"model: {e}"})
        self.reply(200, {"items": lines(out), "secs": round(time.time() - t, 1), "model": MODEL})

    def log_message(self, fmt, *args):  # no request text in the logs
        sys.stderr.write("%s %s\n" % (self.command, self.path))


if __name__ == "__main__":
    if "--test" in sys.argv:  # --test cases.json: [{"text": ..., "foods": [...]}, ...]
        for c in json.load(open(sys.argv[sys.argv.index("--test") + 1], encoding="utf-8")):
            t = time.time(); out = ask(c["text"], c.get("foods", []))
            print(f"[{time.time() - t:.1f}s, {len(c.get('foods', []))} foods] {c['text']}\n{out}\n")
        sys.exit()
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
