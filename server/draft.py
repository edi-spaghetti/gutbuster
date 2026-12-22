"""Draft with AI: the ingredients of a recipe, a dish or a restaurant plate, with raw weights, from a description
(an ingredient list, maybe with amounts), a photo, or both. Shared by the cloud and local readers.

The app shows every estimated weight as a guess to check; a weighed or label amount always beats it.
"""

KINDS = {"recipe": "a whole home-cooked batch (a pot, a tray, a baking dish), all of it",
         "dish": "one plate put together from foods",
         "restaurant": "one plate as served in a restaurant"}

SYSTEM = """You draft a recipe for someone's food log: the ingredients that went into a dish and the raw weight of each,
so that its calories can be worked out. You get KIND (what the whole thing is), and their description, a photo, or both.

- Ingredients: when they gave a list, use exactly those ingredients; never add one and never drop one. With only a
  photo, list what you can see, plus the cooking liquid when there clearly is some (water or stock), and oil only
  when the food is clearly fried. Never add seasonings or sauces you cannot see or infer from the colour.
- grams: the raw weight that went into the whole thing (for a restaurant plate or a dish: that one plate). Use their
  amounts, converted to grams (1 tbsp soy sauce 18 g, 1 tbsp oil 14 g, 1 tsp sugar 4 g, 1 egg 50 g, 1 onion 150 g,
  1 clove garlic 5 g, 1 ml water 1 g). Otherwise estimate from the photo (the size of the dish, how many pieces) or a
  typical home recipe for the amount you see. Bone-in meat: the weight with the bone.
- estimated: false only when they gave the amount; true when you estimated it.
- note: a few words on how you estimated it ("about 12 pieces of ~100 g"), "" when they gave the amount.
- match: the saved food it is, from YOUR FOODS, exactly as written before the bracket, when it is clearly the same
  ingredient; else "".
- kcal_per_100g: typical kcal per 100 g of the ingredient as weighed (with the bone for bone-in meat; raw).
- name: their name for it when they gave one, else a short plain name for what it is ("chicken and daikon braise").
- cooked_grams: for a recipe, the finished weight you expect (raw weight minus water lost in cooking); else null.
- portions: how many portions it makes when that is clear; else null."""

SCHEMA = {
    "type": "object",
    "properties": {
        "name": {"type": "string"},
        "items": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "food": {"type": "string"},
                    "grams": {"type": "number"},
                    "estimated": {"type": "boolean"},
                    "note": {"type": "string"},
                    "match": {"type": "string"},
                    "kcal_per_100g": {"type": ["number", "null"]},
                },
                "required": ["food", "grams", "estimated", "note", "match", "kcal_per_100g"],
                "additionalProperties": False,
            },
        },
        "cooked_grams": {"type": ["number", "null"]},
        "portions": {"type": ["number", "null"]},
    },
    "required": ["name", "items", "cooked_grams", "portions"],
    "additionalProperties": False,
}


def prompt(text, kind):
    """The user turn's text: what it is, and what they said."""
    what = KINDS.get(kind, KINDS["recipe"])
    said = text.strip() or "(nothing: use the photo)"
    return f"KIND: {kind} ({what})\n\nTHEIR DESCRIPTION:\n{said}"


def clean(d):
    """The model's draft, tidied: no empty or weightless items, sensible numbers."""
    items = []
    for it in d.get("items", []):
        food = str(it.get("food", "")).strip()
        try:
            g = float(it.get("grams") or 0)
        except (TypeError, ValueError):
            g = 0
        if not food or g <= 0:
            continue
        k = it.get("kcal_per_100g")
        items.append({"food": food, "grams": round(g, 1), "estimated": bool(it.get("estimated", True)),
                      "note": str(it.get("note", "")).strip(), "match": str(it.get("match", "")).split(" [")[0].strip(),
                      "kcal_per_100g": float(k) if isinstance(k, (int, float)) and 0 <= k <= 900 else None})
    def pos(v):
        return float(v) if isinstance(v, (int, float)) and v > 0 else None
    return {"name": str(d.get("name", "")).strip(), "items": items, "cooked_grams": pos(d.get("cooked_grams")),
            "portions": pos(d.get("portions"))}
