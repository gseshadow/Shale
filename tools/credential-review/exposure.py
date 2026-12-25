"""Summarize a sanitized operator worksheet. No cloud access, logs or configuration inputs."""
import csv
from datetime import date
import re
import sys


def summarize(stream):
    fields = ["kind", "label", "identity", "public", "downloads", "history_start", "first_release"]
    reader = csv.DictReader(stream)
    if reader.fieldnames != fields:
        raise ValueError
    seen, client, server = set(), set(), set()
    artifacts = public = downloads = unknown = gaps = 0
    for row in reader:
        if len(seen) >= 10000 or None in row or not re.fullmatch(r"[A-Z][0-9]{1,6}", row["label"]):
            raise ValueError
        if row["label"] in seen:
            raise ValueError
        seen.add(row["label"])
        kind = row["kind"]
        if kind in ("desktop", "server", "job"):
            if any(row[k] for k in fields[3:]):
                raise ValueError
            if row["identity"] == "?":
                unknown += 1
            elif re.fullmatch(r"I[0-9]{1,6}", row["identity"]):
                (client if kind == "desktop" else server).add(row["identity"])
            else:
                raise ValueError
        elif kind == "artifact":
            if row["identity"] or row["public"] not in ("yes", "no", "?"):
                raise ValueError
            artifacts += 1
            public += row["public"] == "yes"
            unknown += row["public"] == "?"
            if row["downloads"] == "?":
                unknown += 1
            elif re.fullmatch(r"[0-9]{1,15}", row["downloads"]):
                downloads += int(row["downloads"])
            else:
                raise ValueError
            first = date.fromisoformat(row["first_release"])
            gaps += row["history_start"] == "?" or date.fromisoformat(row["history_start"]) > first
        else:
            raise ValueError
    return dict(desktop_ids=len(client), service_ids=len(server), shared_ids=len(client & server),
                artifacts=artifacts, public=public, recorded_downloads=downloads,
                unknown_fields=unknown, history_gaps=gaps,
                missing_categories=int(not client)+int(not server)+int(not artifacts))


if __name__ == "__main__":
    try:
        result = summarize(sys.stdin)
        print(" ".join(f"{k}={v}" for k, v in result.items()))
    except Exception:
        sys.exit("Invalid sanitized worksheet")
    sys.exit(2 if any(result[k] for k in ("shared_ids", "public", "unknown_fields", "history_gaps",
                                        "missing_categories")) else 0)
