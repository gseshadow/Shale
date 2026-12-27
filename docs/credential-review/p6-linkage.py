"""After Maven compile run with a reactor root to inventory client bytecode coupling."""
import csv
from collections import defaultdict
from pathlib import Path
import subprocess
import sys

root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(".")
edges = defaultdict(set)
for module in ("desktop", "ui", "core", "contracts", "updater"):
    classes = root / ("shale-" + module) / "target/classes"
    if not classes.is_dir():
        raise SystemExit(f"Missing {classes}")
    report = subprocess.check_output(
        ["jdeps", "-verbose:class", "-filter:none", "--ignore-missing-deps", str(classes)],
        text=True)
    for line in report.splitlines():
        parts = line.split()
        if len(parts) < 3 or parts[1] != "->":
            continue
        owner, target = parts[0], parts[2]
        if target.startswith(("com.shale.data.", "java.sql.", "javax.sql.", "com.zaxxer.", "com.microsoft.sqlserver.")):
            edges[module, target].add(owner.partition("$")[0])

with Path(__file__).with_suffix(".csv").open("w", encoding="utf8", newline="") as out:
    writer = csv.writer(out, lineterminator="\n")
    writer.writerow(("module", "referenced class", "consumers (outer classes)"))
    for (module, target), owners in sorted(edges.items()):
        writer.writerow((module, target, " | ".join(sorted(owners))))

if edges:
    raise SystemExit("Forbidden desktop database dependencies")
