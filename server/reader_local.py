"""Local reader: a small model on this machine (Ollama). Splits the text into foods, amounts and plates only; the app
matches them to the user's foods. Standard library only.

Giving gemma3:4b the user's foods to choose from was tried (2026-12-21): it invented foods, dropped others and got
slower, so the list is not sent to it.
"""
import base64, json, re, urllib.request

import draft as drafting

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


def read(text, foods, model="gemma3:4b"):
    """The foods in [text] as items (see parse_server.py); [foods] is not used here."""
    return lines(ask(text, model))


def ask(text, model):
    msgs = [{"role": "system", "content": SYSTEM}]
    for _, q, a in EXAMPLES:
        msgs += [{"role": "user", "content": q}, {"role": "assistant", "content": a}]
    msgs.append({"role": "user", "content": text})
    body = json.dumps({"model": model, "stream": False, "keep_alive": "24h", "options": {"temperature": 0}, "messages": msgs}).encode()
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


def draft(text, image, kind, foods, model="gemma3:4b"):
    """A recipe draft (see draft.py). gemma3 reads photos too, but guesses weights poorly; [foods] is not used."""
    user = {"role": "user", "content": drafting.prompt(text, kind)}
    if image:
        user["images"] = [base64.b64encode(image).decode()]
    body = json.dumps({"model": model, "stream": False, "keep_alive": "24h", "options": {"temperature": 0},
                       "format": drafting.SCHEMA, "messages": [{"role": "system", "content": drafting.SYSTEM}, user]}).encode()
    req = urllib.request.Request(OLLAMA, body, {"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=300) as r:
        d = drafting.clean(json.loads(json.load(r)["message"]["content"]))
    for it in d["items"]:
        it["match"] = ""   # the app matches the names itself
    return d
