"""Cloud reader: Claude through the Anthropic API. Gets the user's saved foods with the text, so it also says which saved
food each one is, which variation, a variation not saved yet, a brand, and the plate it was part of.

Needs the API key in ANTHROPIC_API_KEY (the service's environment file; never in this repo).
"""
import json

import anthropic

import draft as drafting

UNITS = ["g", "ml", "piece", "slice", "portion", "-"]
MEALS = ["breakfast", "lunch", "dinner", "snack", "-"]

SYSTEM = """You read what someone ate, in their own words, and list each food they ate.

You also get YOUR FOODS: the foods they have saved, one per line, as: name [what it is]. "product, Lindt" is a named
product of that brand; "produce" is a generic ingredient; a recipe or dish may list its variations.

For each food they ate, one item:
- food: their own words for that food, lower case, without amounts or words like "grams of" or "some".
- amount and unit: the number they said and its unit (g, ml, piece, slice, portion); null and "-" when they gave none.
  "two sausages" is 2 piece. Never invent an amount.
- meal: breakfast, lunch, dinner or snack when they said it for this food or for the foods listed before it; else "-".
- match: the saved food it is, exactly as written before the bracket, when it is clearly the same thing; else "".
  Prefer the named product when they named its brand ("Lindt truffles" is the Lindt product, not generic truffles).
  Choose the recipe when they named a kind of it ("blueberry pancakes" is pancakes).
- variation: one of the match's listed variations, exactly as written, when that is what they had; else "".
- new_variation: when they named a kind of a saved recipe that has no such variation, that kind in a few words
  ("blueberry", "bacon and mussels"); else "".
- brand: the brand or shop they named; else "".
- dish: foods eaten together on one plate ("pancakes with maple syrup") all get the same short dish name; a food on
  its own gets "". When a saved dish is that whole plate, give one item matching the dish instead.
- unit_grams: when the unit is piece, slice or portion (or "-" with a count, like "two sausages"), the weight in grams
  of ONE of them as eaten, typical for that food and size ("large" or "small" said counts): one Cadbury Roses sweet
  is about 8.5 g, one slice of bread about 36 g. Else null.
For a food with match "" (not one of their saved foods), it will be saved for them, so also give:
- save_as: the name to save it under, in the style of their saved foods: lower case, singular, no amount or size words;
  for a named product, the product as sold, brand included ("cadbury roses"). Else "".
- kind: "product" for a packaged product of a brand, "produce" for a generic food or ingredient, "dish" for something
  cooked or put together (a curry, a sandwich). Else "".
- kcal_per_100g: its energy in kcal per 100 g, from the pack for a product, else a typical figure. Null when matched.

Split foods that were listed together into separate items unless they are one saved food or clearly one cooked dish
("beef shin ramen with egg"). Only foods they said; never add one."""

SCHEMA = {
    "type": "object",
    "properties": {
        "items": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "food": {"type": "string"},
                    "amount": {"type": ["number", "null"]},
                    "unit": {"type": "string", "enum": UNITS},
                    "meal": {"type": "string", "enum": MEALS},
                    "match": {"type": "string"},
                    "variation": {"type": "string"},
                    "new_variation": {"type": "string"},
                    "brand": {"type": "string"},
                    "dish": {"type": "string"},
                    "unit_grams": {"type": ["number", "null"]},
                    "save_as": {"type": "string"},
                    "kind": {"type": "string", "enum": ["product", "produce", "dish", ""]},
                    "kcal_per_100g": {"type": ["number", "null"]},
                },
                "required": ["food", "amount", "unit", "meal", "match", "variation", "new_variation", "brand", "dish",
                             "unit_grams", "save_as", "kind", "kcal_per_100g"],
                "additionalProperties": False,
            },
        }
    },
    "required": ["items"],
    "additionalProperties": False,
}

_client = None


def client():
    global _client
    if _client is None:
        _client = anthropic.Anthropic(timeout=90.0)  # key from ANTHROPIC_API_KEY
    return _client


def read(text, foods, model, effort="low"):
    """The foods in [text] as items (see parse_server.py), matched to [foods] where the model can tell."""
    listed = "\n".join(foods) if foods else "(none saved)"
    request = dict(
        model=model,
        max_tokens=16000,
        # the saved foods change rarely: cache them with the instructions, the text comes after
        system=[{"type": "text", "text": SYSTEM + "\n\nYOUR FOODS:\n" + listed, "cache_control": {"type": "ephemeral"}}],
        messages=[{"role": "user", "content": text}],
        output_config={"effort": effort, "format": {"type": "json_schema", "schema": SCHEMA}},
    )
    if model.startswith(("claude-opus-5", "claude-sonnet-5-5", "claude-fable")):
        # a declined request is re-run on Anthropic's recommended fallback model instead of failing
        r = client().beta.messages.create(betas=["server-side-fallback-2026-07-01"], fallbacks="default", **request)
    else:
        r = client().messages.create(**request)
    if r.stop_reason == "refusal":
        raise RuntimeError("the model declined to read it")
    if r.stop_reason == "max_tokens":
        raise RuntimeError("the answer was cut off")
    text_out = next(b.text for b in r.content if b.type == "text")
    items = json.loads(text_out)["items"]
    for it in items:
        it["meal"] = it["meal"] if it["meal"] in MEALS else "-"
        it["dish"] = it["dish"].strip().lower()
    return items


def draft(text, image, kind, foods, model, effort="medium"):
    """A recipe draft (see draft.py) from [text] and/or [image] (JPEG bytes), matched to [foods] where the model can tell."""
    listed = "\n".join(foods) if foods else "(none saved)"
    content = []
    if image:
        import base64
        content.append({"type": "image", "source": {"type": "base64", "media_type": "image/jpeg", "data": base64.b64encode(image).decode()}})
    content.append({"type": "text", "text": drafting.prompt(text, kind)})
    request = dict(
        model=model,
        max_tokens=16000,
        system=[{"type": "text", "text": drafting.SYSTEM + "\n\nYOUR FOODS:\n" + listed, "cache_control": {"type": "ephemeral"}}],
        messages=[{"role": "user", "content": content}],
        output_config={"effort": effort, "format": {"type": "json_schema", "schema": drafting.SCHEMA}},
    )
    if model.startswith(("claude-opus-5", "claude-sonnet-5-5", "claude-fable")):
        r = client().beta.messages.create(betas=["server-side-fallback-2026-07-01"], fallbacks="default", **request)
    else:
        r = client().messages.create(**request)
    if r.stop_reason == "refusal":
        raise RuntimeError("the model declined")
    if r.stop_reason == "max_tokens":
        raise RuntimeError("the answer was cut off")
    return drafting.clean(json.loads(next(b.text for b in r.content if b.type == "text")))
