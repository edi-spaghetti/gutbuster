# Gutbuster

Android food, exercise and weight log that replaces a Google Sheet. Everything is stored on the phone.

- **Today**: kcal eaten against a target, entries to fill in later, a note for the day.
- **Add food**: search your foods (recent first, last amount pre-filled). Amounts can be sums such as `199-59` (bowl minus tare).
  One-offs (restaurant meals, packets) take a kcal figure, or stay "to fill in".
- **Foods**: ingredients (kcal/100 g) and recipes (ingredients + cooked weight, nested recipes, steps with pictures).
  Scale a recipe ×½/×2 or to the amount of one ingredient you have; cook it step by step.
- **Weight**: weigh-ins, smoothed trend, chart.
- **Exercise**: walks and runs with kcal.
- **Target**: learned from intake vs the weight trend (1 kg ≈ 7,700 kcal), or Mifflin-St Jeor × activity + recent exercise.
- **Backups**: automatic daily copies on the phone, full JSON backup/import, CSV export.

## Build

JDK 17 and Android SDK 34: `./gradlew testDebugUnitTest assembleDebug`.

## Importing the old sheet

Download the sheet as .xlsx, then:

    python tools/import_sheet.py sheet.xlsx gutbuster-import.json [--fixes fixes.json]

and import `gutbuster-import.json` in the app (More > Import). The script lists everything that needs a human decision.
Importing again only adds what is missing.
