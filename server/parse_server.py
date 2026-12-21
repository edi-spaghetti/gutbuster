"""Gutbuster text reader: turns "what I ate" in plain words into food lines with a local model (Ollama).

Runs on the home server next to Ollama, listening on localhost only; reached by the phone over the private network.
    POST /parse  {"text": "..."}  ->  {"items": [{"food", "amount", "unit", "meal"}], "secs": 12.3}
    GET  /health                  ->  {"ok": true, "model": "..."}
The model only splits the text into foods and amounts; the app matches them to the user's own foods.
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
    "You list each food a person ate, one per line, as: food | amount | unit | meal\n"
    "- food: lower case, the person's own words for the food only. Never put amounts or words like 'grams of', 'some', "
    "'a bit of' in the food.\n"
    "- Split foods that were eaten separately or listed together (\"chicken curry with rice\" -> chicken curry, rice). "
    "Keep a dish whole when it is one thing (\"jam on toast\", \"beef shin ramen with egg\", \"bibimbap with bacon\").\n"
    "- amount: the number they said, else -. unit: g, ml, piece, slice, portion, or - when none. "
    "\"two sausages\" -> 2 | piece. Never invent an amount.\n"
    "- meal: breakfast, lunch, dinner, snack, or - when they did not say.\n"
    "No other text."
)
EXAMPLES = [
    ("53 grams of seahorses and a bit of streaky bacon, then chicken garam masala with white rice for dinner",
     "seahorses | 53 | g | -\nstreaky bacon | - | - | -\nchicken garam masala | - | - | dinner\nwhite rice | - | - | dinner"),
    ("jam on toast for breakfast, two sausages and a glass of apple juice. 200g pasta with 250g tomato sauce and 10g parmesan for lunch",
     "jam on toast | - | - | breakfast\nsausages | 2 | piece | -\napple juice | 1 | portion | -\n"
     "pasta | 200 | g | lunch\ntomato sauce | 250 | g | lunch\nparmesan | 10 | g | lunch"),
]


def ask(text):
    msgs = [{"role": "system", "content": SYSTEM}]
    for q, a in EXAMPLES:
        msgs += [{"role": "user", "content": q}, {"role": "assistant", "content": a}]
    msgs.append({"role": "user", "content": text})
    body = json.dumps({"model": MODEL, "stream": False, "keep_alive": "24h", "options": {"temperature": 0}, "messages": msgs}).encode()
    req = urllib.request.Request(OLLAMA, body, {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        return json.load(r)["message"]["content"]


def lines(out):
    items = []
    for line in out.splitlines():
        parts = [p.strip() for p in line.strip().strip("-*• ").split("|")]
        if len(parts) < 2 or not parts[0] or parts[0].lower() == "food":
            continue
        parts += ["-"] * (4 - len(parts))
        food = re.sub(r"^\d+(?:\.\d+)?\s*(?:g|grams?|ml)\s+(?:of\s+)?", "", parts[0].lower()).strip()
        try:
            amount = float(parts[1].replace(",", "."))
        except ValueError:
            amount = None
        unit = parts[2].lower().rstrip("s") if parts[2].lower().rstrip("s") in UNITS else "-"
        meal = parts[3].lower() if parts[3].lower() in MEALS else "-"
        items.append({"food": food, "amount": amount, "unit": unit, "meal": meal})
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
            text = json.loads(self.rfile.read(min(n, 20000)) or b"{}").get("text", "").strip()
        except (ValueError, AttributeError):
            return self.reply(400, {"error": "send JSON {\"text\": ...}"})
        if not text:
            return self.reply(400, {"error": "no text"})
        t = time.time()
        try:
            out = ask(text[:4000])
        except Exception as e:  # Ollama down or too slow
            return self.reply(502, {"error": f"model: {e}"})
        self.reply(200, {"items": lines(out), "secs": round(time.time() - t, 1), "model": MODEL})

    def log_message(self, fmt, *args):  # no request text in the logs
        sys.stderr.write("%s %s\n" % (self.command, self.path))


if __name__ == "__main__":
    if "--test" in sys.argv:
        for s in sys.argv[sys.argv.index("--test") + 1:]:
            t = time.time(); out = ask(s)
            print(f"[{time.time() - t:.1f}s] {s}\n{out}\n{json.dumps(lines(out), ensure_ascii=False)}\n")
        sys.exit()
    ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
