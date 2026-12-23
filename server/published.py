"""Published nutrition for a chain's dish: "chicken bake" from a bakery chain -> the kcal and weight the chain publishes.

Cloud only: the model searches the web (the chain's own nutrition page or PDF first) and says where the figure came from.
    lookup(client, "chicken bake", "<chain>", model) -> {"found", "name", "kcal", "grams", "source", "website", "note"}
"""
import json

SYSTEM = """You find the nutrition a restaurant, cafe or shop chain publishes for one of its items, for a calorie log.

Search the web for it, and open the chain's own product, nutrition or allergen page or PDF to read the figure there
(search snippets often leave it out). Else use a reliable copy of the chain's figures (a supermarket listing, a
nutrition database quoting the chain). Never estimate: when you can't find a published figure, say found = false.

Answer with:
- found: true only when you found a published kcal figure for this item.
- name: the item's name as the chain writes it.
- kcal: kcal for one item or one standard portion as sold (not per 100 g); null when not found.
- grams: the weight of that portion when published (or worked out from the per-100 g figure); else null.
- source: the URL you took the figure from; "" when not found.
- website: the chain's own website domain, like "example.co.uk", even when the item was not found; "" if it has none or
  it is not a chain.
- note: anything worth knowing in a few words ("UK menu, 2026", "regular size"); else ""."""

SCHEMA = {
    "type": "object",
    "properties": {
        "found": {"type": "boolean"},
        "name": {"type": "string"},
        "kcal": {"type": ["number", "null"]},
        "grams": {"type": ["number", "null"]},
        "source": {"type": "string"},
        "website": {"type": "string"},
        "note": {"type": "string"},
    },
    "required": ["found", "name", "kcal", "grams", "source", "website", "note"],
    "additionalProperties": False,
}


def clean(d):
    """Drops figures that make no sense, and the protocol and path from the website."""
    k, g = d.get("kcal"), d.get("grams")
    d["kcal"] = k if isinstance(k, (int, float)) and 0 < k < 5000 else None
    d["grams"] = g if isinstance(g, (int, float)) and 0 < g < 5000 else None
    d["found"] = bool(d.get("found")) and d["kcal"] is not None
    w = (d.get("website") or "").strip().lower()
    for p in ("https://", "http://"):
        w = w.removeprefix(p)
    d["website"] = w.removeprefix("www.").split("/")[0]
    return d


def lookup(client, dish, place, model, effort="medium"):
    messages = [{"role": "user", "content": f"Item: {dish}\nChain: {place}\nCountry: United Kingdom"}]
    request = dict(
        model=model,
        max_tokens=16000,
        system=SYSTEM,
        tools=[{"type": "web_search_20260318", "name": "web_search", "max_uses": 5},
               {"type": "web_fetch_20260318", "name": "web_fetch", "max_uses": 4}],
        output_config={"effort": effort, "format": {"type": "json_schema", "schema": SCHEMA}},
    )
    for _ in range(4):  # a long search can pause the turn: send it back to carry on
        r = client.messages.create(messages=messages, **request)
        if r.stop_reason != "pause_turn":
            break
        messages = messages[:1] + [{"role": "assistant", "content": r.content}]
    if r.stop_reason == "refusal":
        raise RuntimeError("the model declined")
    if r.stop_reason == "max_tokens":
        raise RuntimeError("the answer was cut off")
    text = [b.text for b in r.content if b.type == "text"]
    if not text:
        raise RuntimeError(f"no answer ({r.stop_reason})")
    return clean(json.loads(text[-1]))
