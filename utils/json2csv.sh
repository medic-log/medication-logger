#!/usr/bin/env bash
# Turns a Medication logger export (JSON) into one CSV per table, easier to edit in a spreadsheet.
# Usage: json2csv.sh export.json out_dir
# Writes out_dir/prescriptions.csv, boxes.csv, refills.csv and misses.csv.
# Empty cells are missing values; booleans are true/false. csv2json.sh joins them back.
# Fields the app works out from others (older exports have them) are left out, so they can't be edited out of step.
set -euo pipefail
if [[ $# -ne 2 ]]; then
  echo "Usage: $0 export.json out_dir" >&2
  exit 1
fi
exec python3 -I - "$@" <<'PY'
import csv, json, os, sys

COLUMNS = {
    "prescriptions": ["id", "medication", "prescribedDate", "prescribedBy", "pharmacy", "pillsPerBox",
        "boxesPerRepetition", "boxesTotal", "orderedDate", "notes"],
    "boxes": ["id", "prescriptionId", "boxNumber", "boughtDate", "pillsLeft", "pillsTotal", "isExtra",
        "openDate", "expiryDate", "notes"],
    "refills": ["id", "boxId", "prescriptionId", "date", "time", "amount", "amountRemaining", "notes"],
    "misses": ["id", "date", "kind", "time"],
}
COMPUTED = {
    "prescriptions": {"status", "boughtFirstDate", "boughtLastDate", "boxesBought", "repetitionsBought"},
    "refills": {"isPartial"},
}

def cell(value):
    if value is None:
        return ""
    if isinstance(value, bool):
        return "true" if value else "false"
    return str(value)

source, out_dir = sys.argv[1:]
with open(source, encoding="utf-8") as f:
    data = json.load(f)
os.makedirs(out_dir, exist_ok=True)
for table, columns in COLUMNS.items():
    with open(os.path.join(out_dir, f"{table}.csv"), "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f, lineterminator="\n")
        writer.writerow(columns)
        for record in data.get(table, []):
            if table == "prescriptions" and "boxesTotal" not in record and "repetitionsTotal" in record:
                # Files saved before boxes were counted have whole repetitions instead, read as the app does
                record = dict(record, boxesTotal=record.pop("repetitionsTotal") * record["boxesPerRepetition"])
            unknown = set(record) - set(columns) - COMPUTED.get(table, set())
            if unknown:
                sys.exit(f"Unknown {table} fields: {sorted(unknown)}")
            writer.writerow([cell(record.get(column)) for column in columns])
PY
