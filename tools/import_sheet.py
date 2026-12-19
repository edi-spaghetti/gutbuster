"""Convert the old Gutbuster Google Sheet (xlsx export) into a Gutbuster backup file the app can import.

    python tools/import_sheet.py private/gutbuster.xlsx private/gutbuster-import.json [--fixes private/fixes.json]

The sheet keeps formulas, so the script reads it twice: once for formulas (to see links between
food log, ingredients and recipes) and once for the values Sheets last computed (to check its own sums).

fixes.json (optional, private) corrects known data-entry slips, e.g.
    {"weights": [{"date": "2026-02-30", "kg": 80.1, "newDate": "2026-01-30"}]}  (a weigh-in typed with the wrong month)

Prints a report of everything that needs a human decision.
"""
import argparse, base64, datetime as dt, json, re, sys, uuid
from collections import Counter, defaultdict

import openpyxl

NS = uuid.UUID("6f1c3a52-6a51-4f6e-9a0c-6d4b0d1f7a11")


def uid(*parts):
    """Stable ids, so importing the same sheet twice never duplicates anything."""
    return str(uuid.uuid5(NS, "|".join(str(p) for p in parts)))


def text(v):
    return v.text if hasattr(v, "text") else v


def num(v):
    return float(v) if isinstance(v, (int, float)) and not isinstance(v, bool) else None


def day(v):
    return v.date().isoformat() if isinstance(v, dt.datetime) else None


def tidy(x):
    return round(x, 2) if isinstance(x, float) else x


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("xlsx")
    ap.add_argument("out")
    ap.add_argument("--fixes")
    ap.add_argument("--extra", action="append", default=[], help="more backup files to merge in (e.g. a sample recipe)")
    a = ap.parse_args()
    fixes = json.load(open(a.fixes, encoding="utf-8")) if a.fixes else {}

    wf = openpyxl.load_workbook(a.xlsx)
    wv = openpyxl.load_workbook(a.xlsx, data_only=True)
    issues = []

    # ---- ingredients (calories tab). Sheets' MATCH uses the first row with a name, so later duplicates never counted.
    foods, by_name = [], {}
    cal = wv["calories"]
    for r in range(2, cal.max_row + 1):
        name, kcal, note = cal.cell(r, 1).value, num(cal.cell(r, 2).value), cal.cell(r, 3).value
        if not name:
            continue
        name = str(name).strip()
        if name in by_name:
            first = by_name[name]
            issues.append(f"Duplicate ingredient '{name}': kept {first['kcalPer100']:g} kcal/100g (the one the sheet used), "
                          f"other row said {kcal:g}. Noted on the food.")
            first["notes"] = (first["notes"] + "; " if first["notes"] else "") + f"sheet also had {kcal:g} kcal/100g"
            continue
        f = {"id": uid("food", name), "name": name, "kcalPer100": kcal, "notes": str(note or ""), "items": [],
             "finishedWeight": None, "steps": [], "source": "", "archived": False}
        foods.append(f)
        by_name[name] = f

    # ---- recipes. A recipe row's kcal formula sums a block of ingredient rows; that block is its ingredient list.
    rf, rv = wf["recipes"], wv["recipes"]
    recipes = []  # (row, food, ranges)
    rec_by_name = {}
    for r in range(2, rf.max_row + 1):
        name = rf.cell(r, 1).value
        formula = str(text(rf.cell(r, 3).value) or "")
        if not name or rv.cell(r, 4).value != "recipe":
            continue
        m = re.search(r"sum\(C(\d+):C(\d+)\)", formula, re.I)
        if not m:
            issues.append(f"Recipe row {r} '{name}': could not read its formula {formula!r}; skipped")
            continue
        lo, hi = int(m.group(1)), int(m.group(2))
        denom = re.search(r"sum\(([BE])(\d+):[BE](\d+)\)", formula, re.I)
        name = str(name).strip()
        shown = name
        if name in by_name:  # the sheet's food log looked in calories first, so the recipe was never used under this name
            shown = name + " (recipe)"
            issues.append(f"'{name}' is both an ingredient and a recipe; the sheet always used the ingredient. "
                          f"Recipe imported as '{shown}'.")
        f = {"id": uid("recipe", name), "name": shown, "kcalPer100": None, "notes": "", "items": [], "finishedWeight": None,
             "steps": [], "source": "", "archived": False}
        recipes.append((r, f, lo, hi, denom.group(1).upper() if denom else "B"))
        rec_by_name[name] = f

    def resolve(name):
        return by_name.get(name) or rec_by_name.get(name)

    for r, f, lo, hi, dcol in recipes:
        total_w, total_e = 0.0, 0.0
        for i in range(lo, hi + 1):
            iname = rf.cell(i, 1).value
            if not iname:
                continue
            iname = str(iname).strip()
            g = num(rv.cell(i, 2).value) or 0.0
            e = num(rv.cell(i, 5).value)
            total_w += g
            total_e += e or 0.0
            g_formula = text(rf.cell(i, 2).value)
            g_text = g_formula[1:] if isinstance(g_formula, str) and g_formula.startswith("=") else ""
            if iname == "water" and g < 0:
                continue  # weight lost in cooking: folded into finishedWeight below
            target = resolve(iname)
            item = {"foodId": target["id"] if target else None, "name": iname, "grams": tidy(g), "gramsText": g_text, "kcal": None}
            c_val = num(rv.cell(i, 3).value)
            if not target:
                item["kcal"] = c_val
                if c_val is None:
                    issues.append(f"Recipe '{f['name']}': ingredient '{iname}' is not in the ingredient list and has no kcal")
            f["items"].append(item)
        items_w = sum(it["grams"] for it in f["items"])
        finished = total_e if dcol == "E" else total_w
        if abs(finished - items_w) > 0.5:
            f["finishedWeight"] = tidy(finished)
        note = rf.cell(r, 5).value
        if note not in (None, ""):
            f["notes"] = f"sheet note: {note}"

    # Check our recipe maths against what Sheets computed.
    per100 = {}

    def kcal_per100(f, seen=()):
        if f["id"] in per100:
            return per100[f["id"]]
        if not f["items"]:
            return f["kcalPer100"]
        if f["id"] in seen:
            return None
        tot = 0.0
        for it in f["items"]:
            if it["foodId"]:
                t = next(x for x in foods + [x[1] for x in recipes] if x["id"] == it["foodId"])
                k = kcal_per100(t, seen + (f["id"],))
                if k is None:
                    return None
                tot += k * it["grams"] / 100
            elif it["kcal"] is not None:
                tot += it["kcal"]
            else:
                return None
        w = f["finishedWeight"] or sum(it["grams"] for it in f["items"])
        per100[f["id"]] = tot * 100 / w if w else None
        return per100[f["id"]]

    for r, f, *_ in recipes:
        mine = kcal_per100(f)
        sheet_c, sheet_b = num(rv.cell(r, 3).value), num(rv.cell(r, 2).value)
        theirs = sheet_c * 100 / sheet_b if sheet_c is not None and sheet_b else None
        if mine is None:
            issues.append(f"Recipe '{f['name']}' is incomplete (an ingredient has no kcal)")
        elif theirs is None:
            issues.append(f"Recipe '{f['name']}': the sheet showed #N/A; the app works it out as {mine:.0f} kcal/100g")
        elif abs(mine - theirs) > max(2, theirs * 0.03):
            issues.append(f"Recipe '{f['name']}': app {mine:.0f} vs sheet {theirs:.0f} kcal/100g")

    # ---- food log. The sheet looks a name up in calories, then recipes. Literal kcal = estimate / restaurant meal.
    fl, fv = wf["food"], wv["food"]
    entries, unlinked = [], Counter()
    rows = [r for r in range(2, fl.max_row + 1) if fl.cell(r, 2).value]
    day_pos = Counter()
    for r in reversed(rows):  # oldest first, so createdAt keeps the order things were added
        d = day(fl.cell(r, 1).value)
        name = str(fl.cell(r, 2).value).strip()
        g = num(fv.cell(r, 3).value)
        g_formula = text(fl.cell(r, 3).value)
        k_formula = text(fl.cell(r, 4).value)
        kcal = num(fv.cell(r, 4).value)
        standard = isinstance(k_formula, str) and "calories!" in k_formula
        target = resolve(name)
        if not standard and target is None:
            unlinked[name] += 1
        day_pos[d] += 1
        created = int(dt.datetime.fromisoformat(d + "T12:00").timestamp() * 1000) + day_pos[d] * 1000
        entries.append({
            "id": uid("entry", r, d, name), "date": d, "name": name,
            "foodId": target["id"] if target else None,
            "grams": tidy(g) if g is not None else None,
            "gramsText": g_formula[1:] if isinstance(g_formula, str) and g_formula.startswith("=") else "",
            "kcal": kcal, "kcalSource": "food" if standard else ("given" if kcal is not None else "pending"),
            "notes": str(fl.cell(r, 5).value or ""), "createdAt": created,
        })
    pending = [e for e in entries if e["kcal"] is None]
    if pending:
        issues.append(f"{len(pending)} log entries have no kcal yet (to fill in): " +
                      ", ".join(f"{e['date']} {e['name']}" for e in pending))

    # Day totals must match the sheet's daily tab.
    dv = wv["daily"]
    sheet_tot = {day(dv.cell(r, 1).value): num(dv.cell(r, 2).value) for r in range(2, dv.max_row + 1) if day(dv.cell(r, 1).value)}
    mine_tot = defaultdict(float)
    for e in entries:
        mine_tot[e["date"]] += e["kcal"] or 0
    bad = [(d, mine_tot[d], sheet_tot.get(d)) for d in mine_tot if sheet_tot.get(d) is not None and abs(mine_tot[d] - sheet_tot[d]) > 1]
    if bad:
        issues.append(f"Day totals differ from the sheet on {len(bad)} days: {bad[:5]}")

    day_notes = [{"id": uid("daynote", day(dv.cell(r, 1).value)), "date": day(dv.cell(r, 1).value), "text": str(dv.cell(r, 4).value)}
                 for r in range(2, dv.max_row + 1) if day(dv.cell(r, 1).value) and dv.cell(r, 4).value]

    # ---- weights, with optional private fixes
    wt = wv["weight"]
    weights = []
    for r in range(2, wt.max_row + 1):
        d, kg = day(wt.cell(r, 1).value), num(wt.cell(r, 2).value)
        if not d or kg is None:
            continue
        for fx in fixes.get("weights", []):
            if fx["date"] == d and abs(fx["kg"] - kg) < 1e-6:
                issues.append(f"Weight {d} {kg} moved to {fx['newDate']} (fixes file)")
                d = fx["newDate"]
        weights.append({"id": uid("weight", d, kg), "date": d, "kg": kg})
    weights.sort(key=lambda w: w["date"])
    for a_, b_ in zip(weights, weights[1:]):
        if a_["date"] == b_["date"]:
            issues.append(f"Two weights on {a_['date']}: {a_['kg']} and {b_['kg']}")

    # ---- exercise
    ex = wv["exercise"]
    exercises = []
    for r in range(2, ex.max_row + 1):
        d = day(ex.cell(r, 1).value)
        if not d:
            continue
        note = str(ex.cell(r, 6).value or "").strip()
        kind = "walk" if note.startswith("walk") else "run" if note.startswith("run") else "other"
        exercises.append({"id": uid("exercise", r, d), "date": d, "kind": kind,
                          "intensity": int(num(ex.cell(r, 2).value) or 1), "minutes": num(ex.cell(r, 3).value),
                          "kcal": num(ex.cell(r, 4).value), "km": num(ex.cell(r, 5).value),
                          "notes": "" if note in ("walk", "run", "walking") else note})

    # ---- profile
    cur = wv["current"]
    dob = day(cur["A3"].value)
    profile = {"id": "profile", "heightCm": num(cur["A2"].value), "birthDate": dob, "sex": "male",
               "activityFactor": num(cur["A6"].value) or 1.2, "targetMode": "adaptive", "goalKcalPerDay": 0}

    out = {"format": "gutbuster-backup", "version": 1, "source": "sheet import " + dt.date.today().isoformat(),
           "profile": [profile], "foods": foods + [x[1] for x in recipes], "entries": entries,
           "weights": weights, "exercises": exercises, "dayNotes": day_notes, "images": {}}

    for path in a.extra:
        extra = json.load(open(path, encoding="utf-8"))
        for k in ("foods", "entries", "weights", "exercises", "dayNotes"):
            out[k] += extra.get(k, [])
        out["images"].update(extra.get("images", {}))

    json.dump(out, open(a.out, "w", encoding="utf-8"), ensure_ascii=False, indent=1)

    print(f"Wrote {a.out}")
    print(f"  {len(foods)} ingredients, {len(recipes)} recipes, {len(entries)} log entries over {len(set(e['date'] for e in entries))} days,")
    print(f"  {len(weights)} weights, {len(exercises)} exercise sessions, {len(day_notes)} day notes")
    print(f"  {sum(unlinked.values())} entries are one-offs with their own kcal (restaurant meals etc.), {len(unlinked)} distinct names")
    print(f"\nNeeds a look ({len(issues)}):")
    for i in issues:
        print(" -", i)


if __name__ == "__main__":
    sys.exit(main())
