#!/usr/bin/env bash
# Joins the per-table CSVs of json2csv.sh (or notion2csv.sh) back into a Medication logger export
# (JSON), ready for the app's Import.
# Usage: csv2json.sh in_dir [out.json]   (writes to stdout without out.json)
# Reads in_dir/prescriptions.csv, boxes.csv, refills.csv and misses.csv; a missing file is an empty table.
# A refill's prescriptionId is taken from its box when it has one; the app works out the rest that follows from others.
set -euo pipefail
if [[ $# -lt 1 || $# -gt 2 ]]; then
  echo "Usage: $0 in_dir [out.json]" >&2
  exit 1
fi
exec python3 -I - "$@" <<'PY'
import csv, json, os, sys

# Per table: (field, type) in the order the app writes them.
# int/str/bool are required; "int?"/"str?" are left out when empty, as the app does with nulls;
# "time" is written as null when empty.
FIELDS = {
    "prescriptions": [("id", "int"), ("medication", "str"), ("prescribedDate", "str"),
        ("prescribedBy", "str"), ("pharmacy", "str"), ("pillsPerBox", "int"),
        ("boxesPerRepetition", "int"), ("boxesTotal", "int"), ("orderedDate", "str?"), ("notes", "str")],
    "boxes": [("id", "int"), ("prescriptionId", "int?"), ("boxNumber", "int"), ("boughtDate", "str"),
        ("pillsLeft", "int"), ("pillsTotal", "int"), ("isExtra", "bool"), ("openDate", "str?"),
        ("expiryDate", "str?"), ("notes", "str")],
    "refills": [("id", "int"), ("boxId", "int?"), ("prescriptionId", "int?"), ("date", "str"),
        ("time", "str?"), ("amount", "int"), ("amountRemaining", "int"), ("notes", "str")],
    "misses": [("id", "int"), ("date", "str"), ("kind", "str"), ("time", "time")],
}

def parse(value, kind, where):
    value = value.strip()
    if kind == "str":
        return value
    if value == "":
        if kind in ("str?", "int?", "time"):
            return None
        sys.exit(f"{where}: missing value")
    if kind in ("int", "int?"):
        try:
            return int(value)
        except ValueError:
            sys.exit(f"{where}: not a number: {value!r}")
    if kind == "bool":
        if value.lower() in ("true", "yes", "1"):
            return True
        if value.lower() in ("false", "no", "0"):
            return False
        sys.exit(f"{where}: not true/false: {value!r}")
    return value

in_dir = sys.argv[1]
data = {}
for table, fields in FIELDS.items():
    data[table] = []
    path = os.path.join(in_dir, f"{table}.csv")
    if not os.path.exists(path):
        continue
    with open(path, newline="", encoding="utf-8-sig") as f:
        for line, row in enumerate(csv.DictReader(f), start=2):
            if not any((v or "").strip() for v in row.values()):
                continue
            record = {}
            for field, kind in fields:
                value = parse(row.get(field) or "", kind, f"{table}.csv line {line}, {field}")
                if value is not None or kind == "time":
                    record[field] = value
            data[table].append(record)

prescription_of_box = {box["id"]: box.get("prescriptionId") for box in data["boxes"]}
for refill in data["refills"]:
    if "boxId" in refill:
        refill.pop("prescriptionId", None)
        if prescription_of_box.get(refill["boxId"]) is not None:
            refill["prescriptionId"] = prescription_of_box[refill["boxId"]]
        # Keep the app's field order
        refill.update({k: refill.pop(k) for k in ("date", "time", "amount", "amountRemaining", "notes") if k in refill})

text = json.dumps(data, indent=2, ensure_ascii=False)
if len(sys.argv) > 2:
    with open(sys.argv[2], "w", encoding="utf-8") as f:
        f.write(text)
else:
    print(text)
PY
