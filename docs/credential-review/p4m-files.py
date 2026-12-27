"""Index tracked Java coupling separately from inventory.py method reachability."""
import csv
import sys
import re
import subprocess
from collections import Counter
from pathlib import Path

signals = {
    "JDBC type": r"\b(?:java|javax)\.sql\.|com\.microsoft\.sqlserver\.",
    "pool": r"com\.zaxxer\.|\bDataSources\b",
    "connection": r"\b(?:getConnection|requireConnection|prepareStatement|prepareCall)\s*\(",
    "legacy runtime": r"\b(?:DesktopConfig|DbSessionProvider|DesktopRuntimeSessionProvider|RuntimeSessionService|JdbcLease)\b",
    "legacy startup": r"shale\.desktop\.legacySql|application\.properties",
    "data module": r"com\.shale\.data\.",
}
files = subprocess.check_output(["git", "ls-files", "--", "*.java"], text=True).splitlines()
rows = []
for name in sorted(files):
    text = Path(name).read_text(encoding="utf8")
    module = name.partition("/")[0]
    if "/src/test/" in name or "/src/main/" not in name:
        area = "test or development"
    elif module in {"shale-desktop", "shale-ui", "shale-updater"}:
        area = "client source"
    elif module == "shale-server":
        area = "server"
    else:
        area = "shared"
    hits = []
    for label, pattern in signals.items():
        if label == "data module" and area != "client source":
            continue
        match = re.search(pattern, text)
        if match:
            hits.append(label + ":" + str(text.count("\n", 0, match.start()) + 1))
    if hits:
        rows.append((area, name, " | ".join(hits)))

output = "p5-files.csv" if "--p5" in sys.argv else "p4m-files.csv"
with Path(__file__).with_name(output).open("w", encoding="utf8", newline="") as out:
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(("category", "file", "signal and first line"))
    writer.writerows(rows)
print(Counter(row[0] for row in rows))
