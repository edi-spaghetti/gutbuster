"""Gutbuster text reader: turns "what I ate" in plain words into food items, for the app's "Read with AI".

Runs on the home server, listening on localhost only; the phone reaches it over the private network.
    POST /parse  {"text": "...", "foods": ["lindt chocolate [product, Lindt]", "pancakes [recipe; variations: banana]", ...]}
              -> {"items": [{"food", "amount", "unit", "meal", "dish", "match", "variation", "new_variation", "brand",
                             "unit_grams", "save_as", "kind", "kcal_per_100g"}],
                  "secs": 3.1, "reader": "cloud", "model": "..."}
    POST /draft  {"text": "chicken wings, daikon, ginger, soy sauce", "image": "<base64 JPEG>", "kind": "recipe", "foods": [...]}
              -> {"draft": {"name", "items": [{"food", "grams", "estimated", "note", "match", "kcal_per_100g"}],
                  "cooked_grams", "portions"}, "secs", "reader", "model"}     (text, image or both; see draft.py)
    POST /published {"dish": "chicken bake", "place": "<chain>"}
              -> {"published": {"found", "name", "kcal", "grams", "source", "website", "note"}, "secs", "model"}
                 (cloud only: the model searches the web for the chain's own figures; see published.py)
    GET  /health -> {"ok": true, "reader": "...", "model": "..."}
The app sends all the user's saved foods. Only "food", "amount", "unit", "meal" and "dish" are always there: the local
reader leaves out the rest and the app then matches the names itself.

Which reader runs is set in config.json next to this file, read again on every request, so it can be switched without
a restart or an app update:
    {"reader": "cloud", "cloud_model": "claude-opus-5-5", "cloud_effort": "low",
     "local_model": "gemma3:4b", "fall_back_to_local": true}
"reader": "cloud" or "local". When the cloud fails (no network, no credit) and fall_back_to_local is on, the local
reader answers instead.
Usage: python3 parse_server.py [port]      Test: python3 parse_server.py --test cases.json  ([{"text", "foods"}, ...])
"""
import base64, binascii, json, os, sys, time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import reader_local

HERE = os.path.dirname(os.path.abspath(__file__))
DEFAULTS = {"reader": "local", "cloud_model": "claude-opus-5-5", "cloud_effort": "low", "draft_effort": "medium", "lookup_effort": "medium", "local_model": "gemma3:4b",
            "fall_back_to_local": True}


def config():
    try:
        with open(os.path.join(HERE, "config.json"), encoding="utf-8") as f:
            return {**DEFAULTS, **json.load(f)}
    except FileNotFoundError:
        return dict(DEFAULTS)


def read(text, foods):
    """Items for [text] from the configured reader, and which reader and model gave them."""
    c = config()
    if c["reader"] == "cloud":
        try:
            import reader_cloud  # only needed, and only installed, for the cloud
            return reader_cloud.read(text, foods, c["cloud_model"], c["cloud_effort"]), "cloud", c["cloud_model"]
        except Exception as e:
            if not c["fall_back_to_local"]:
                raise
            sys.stderr.write(f"cloud reader failed, using local: {type(e).__name__}: {e}\n")
    return reader_local.read(text, foods, c["local_model"]), "local", c["local_model"]


def draft(text, image, kind, foods):
    """A recipe draft from the configured reader, and which reader and model gave it."""
    c = config()
    if c["reader"] == "cloud":
        try:
            import reader_cloud
            return reader_cloud.draft(text, image, kind, foods, c["cloud_model"], c["draft_effort"]), "cloud", c["cloud_model"]
        except Exception as e:
            if not c["fall_back_to_local"]:
                raise
            sys.stderr.write(f"cloud draft failed, using local: {type(e).__name__}: {e}\n")
    return reader_local.draft(text, image, kind, foods, c["local_model"]), "local", c["local_model"]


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
            c = config()
            self.reply(200, {"ok": True, "reader": c["reader"], "model": c[c["reader"] + "_model"]})
        else:
            self.reply(404, {"error": "not found"})

    def do_POST(self):
        if self.path == "/draft":
            return self.do_draft()
        if self.path == "/published":
            return self.do_published()
        if self.path != "/parse":
            return self.reply(404, {"error": "not found"})
        try:
            n = int(self.headers.get("Content-Length", "0"))
            body = json.loads(self.rfile.read(min(n, 1_000_000)) or b"{}")
            text = body.get("text", "").strip()
            foods = [str(f) for f in body.get("foods", [])][:3000]
        except (ValueError, AttributeError):
            return self.reply(400, {"error": "send JSON {\"text\": ...}"})
        if not text:
            return self.reply(400, {"error": "no text"})
        t = time.time()
        try:
            items, reader, model = read(text[:4000], foods)
        except Exception as e:
            return self.reply(502, {"error": f"reader: {type(e).__name__}: {e}"})
        self.reply(200, {"items": items, "secs": round(time.time() - t, 1), "reader": reader, "model": model})

    def do_draft(self):
        try:
            n = int(self.headers.get("Content-Length", "0"))
            if n > 12_000_000:
                return self.reply(413, {"error": "photo too big"})
            body = json.loads(self.rfile.read(n) or b"{}")
            text = str(body.get("text", "")).strip()[:4000]
            image = base64.b64decode(body["image"]) if body.get("image") else None
            kind = body.get("kind", "recipe") if body.get("kind") in ("recipe", "dish", "restaurant") else "recipe"
            foods = [str(f) for f in body.get("foods", [])][:3000]
        except (ValueError, AttributeError, binascii.Error):
            return self.reply(400, {"error": "send JSON {\"text\": ..., \"image\": base64}"})
        if not text and not image:
            return self.reply(400, {"error": "no text or photo"})
        t = time.time()
        try:
            d, reader, model = draft(text, image, kind, foods)
        except Exception as e:
            return self.reply(502, {"error": f"reader: {type(e).__name__}: {e}"})
        self.reply(200, {"draft": d, "secs": round(time.time() - t, 1), "reader": reader, "model": model})

    def do_published(self):
        try:
            n = int(self.headers.get("Content-Length", "0"))
            body = json.loads(self.rfile.read(min(n, 100_000)) or b"{}")
            dish = str(body.get("dish", "")).strip()[:200]
            place = str(body.get("place", "")).strip()[:200]
        except (ValueError, AttributeError):
            return self.reply(400, {"error": "send JSON {\"dish\": ..., \"place\": ...}"})
        if not dish or not place:
            return self.reply(400, {"error": "needs the dish and where it's from"})
        c = config()
        if c["reader"] != "cloud":
            return self.reply(503, {"error": "looking up published figures needs the cloud reader"})
        t = time.time()
        try:
            import published, reader_cloud
            d = published.lookup(reader_cloud.client(), dish, place, c["cloud_model"], c["lookup_effort"])
        except Exception as e:
            return self.reply(502, {"error": f"lookup: {type(e).__name__}: {e}"})
        self.reply(200, {"published": d, "secs": round(time.time() - t, 1), "model": c["cloud_model"]})

    def log_message(self, fmt, *args):  # no request text in the logs
        sys.stderr.write("%s %s\n" % (self.command, self.path))


if __name__ == "__main__":
    if "--test" in sys.argv:
        for case in json.load(open(sys.argv[sys.argv.index("--test") + 1], encoding="utf-8")):
            t = time.time()
            items, reader, model = read(case["text"], case.get("foods", []))
            print(f"[{time.time() - t:.1f}s {reader} {model}] {case['text']}")
            for it in items:
                print("  ", json.dumps(it, ensure_ascii=False))
        sys.exit()
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8773
    ThreadingHTTPServer(("127.0.0.1", port), Handler).serve_forever()
