"""SQL Server OUTPUT compatibility check for Shale source and schema scripts."""
import argparse
from pathlib import Path
import re
import subprocess

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
NAME = r"(?:dbo\s*\.\s*)?([\w#@]+)"
DDL = re.compile(r"\b(?:create(?:\s+or\s+alter)?|alter)\s+trigger\s+" + NAME
                 + r"\s+on\s+" + NAME + r"\s+(?:after|for|instead\s+of)\s+"
                 + r"((?:insert|update|delete)(?:\s*,\s*(?:insert|update|delete))*)\b", re.I)
DML = re.compile(r"\b(insert|update|delete|merge)\s+(?:top\s*\([^)]*\)\s*)?"
                 r"(?:(?:into|from)\s+)?" + NAME, re.I)
OUTPUT = re.compile(r"(?<![@\w])output\s+(?:(?:inserted|deleted)\s*\.|\$action\b|(?:cast|convert|coalesce|isnull)\s*\(|\d+\b)", re.I)
METHOD = re.compile(r"(?m)^[ \t]*(?!(?:return|else|throw|new|case)\b)"
                    r"(?:(?:public|private|protected|static|final|synchronized)[ \t]+)*"
                    r"[\w<>,.\[\]?]+[ \t]+(\w+)\s*\([^;{}]*?\)\s*(?:throws [^{]+)?\{")
# Reviewed finite table selectors. Unknown selectors require explicit review.
CONTACT = "ContactAddresses ContactEmailAddresses ContactPhoneNumbers"
DYNAMIC = {
    ("CaseDao", "table"): CONTACT,
    ("ContactDao", "table"): CONTACT,
    ("OrganizationStructuredContactMutationDao", "s.table"): CONTACT.replace("Contact", "Organization"),
    ("ContactMutationDao", "table(c.category())"): "ContactTypes Specialties CredentialDefinitions",
    ("ContactMutationDao", "at"): "ContactContactTypes ContactSpecialties ContactCredentials",
    ("ContactMutationDao", "assignmentTable(k)"): "ContactContactTypes ContactSpecialties ContactCredentials",
}


def flatten(source):
    # Preserve offsets for source references and dynamic table selectors.
    def blank(m):
        return re.sub(r"[^\n]", " ", m[0])
    text = re.sub(r"/\*.*?\*/|(?m:^\s*//[^\n]*)|--[^\n]*", blank, source, flags=re.S)
    text = re.sub(r'"\s*\+\s*"|"\s*\)\s*\.\s*append\(\s*"|[\[\]]', blank, text)
    return re.sub(r'"\s*\+\s*([\w.()]+)\s*\+\s*"', lambda m: "DYN".ljust(len(m[0])), text)


def occurrences(path, source):
    text = flatten(source)
    if not OUTPUT.search(text):
        return
    methods = list(METHOD.finditer(source))
    for output in OUTPUT.finditer(text):
        pos = output.start()
        start = text.rfind(";", 0, pos) + 1
        candidates = list(DML.finditer(text, start, pos))
        owner = next((m for m in reversed(methods) if m.start() < pos), None)
        method = owner[1] if owner else "SQL"
        if path.stem == "ContactMutationDao" and method == "SQL":
            method = "createAggregate (CREATE_CONTACT_SQL)"
        if path.suffix == ".sql":
            owners = list(DDL.finditer(text, 0, pos))
            method = owners[-1][1] if owners else "SQL"
        operation, targets = "?", ["?"]
        # A builder may append the OUTPUT clause in the next Java statement.
        if not candidates and path.suffix == ".java":
            builder = re.match(r'\s*(\w+)\.append\(', text[start:pos])
            if builder:
                prefix = re.escape(builder[1]) + r'\.append\('
                parts = list(re.finditer(prefix, text[:start]))
                if parts:
                    candidates = list(DML.finditer(text, parts[-1].start(), start))
        tail = text[pos:].split(";", 1)[0]
        if candidates:
            match = next((m for m in candidates if m[1].lower() == "merge"), candidates[-1])
            operation, target = match[1].upper(), match[2]
            if target.lower() in {"dbo", "set", "values"}:
                targets = ["?"]
            elif target == "DYN":
                selector = source[match.start(2):].split('"')[1].strip(" +\t\n")
                targets = DYNAMIC.get((path.stem, selector), "?").split()
                if targets == ["?"] and selector.isidentifier():
                    # A local ternary with two literal table names (e.g. catalog selectors).
                    choices = re.findall(r'\bString\s+' + re.escape(selector)
                                         + r'\s*=\s*\w+\s*\?\s*"(?:(?:dbo)\.)?(\w+)"\s*:\s*"(?:(?:dbo)\.)?(\w+)"',
                                         source[owner.start() if owner else 0:pos], re.I)
                    if len(choices) == 1:
                        targets = list(choices[0])
            else:
                alias = re.search(r"\b(?:from|join)\s+" + NAME + r"\s+(?:as\s+)?"
                                  + re.escape(target) + r"\b", tail, re.I)
                targets = [alias[1] if alias else target]
                if operation == "UPDATE" and not re.search(r"\bSET\b", text[match.end():pos], re.I):
                    targets = ["?"]
        end = re.search(r"\b(into|values|where|from|select|output)\b", tail[6:], re.I)
        captured = bool(end and end[1].lower() == "into")
        yield source.count("\n", 0, pos)+1, method, operation, targets, captured


def review(files, triggers):
    known = set(triggers)
    for path, source in files:
        if path.suffix == ".sql":
            for trigger, table, events in DDL.findall(flatten(source)):
                for event in events.split(","):
                    known.add((table.lower(), trigger, event.strip().upper()))
    rows, issues = [], []
    for path, source in files:
        for line, method, op, targets, captured in occurrences(path, source):
            applicable = sorted({name for table, name, event in known
                                 if table in [t.lower() for t in targets] and op in (event, "MERGE")})
            status = "Compatible"
            if "?" in targets:
                status = "Review target"
            elif applicable and not captured:
                status = "Use OUTPUT INTO"
            if status != "Compatible":
                issues.append(f"{path}:{line} {op} {targets}: {status}")
            rows.append(f"| {path.as_posix()}:{line} | {method} | {op} | {', '.join(targets)} | "
                        f"{', '.join(applicable) or '—'} | {'Yes' if captured else 'No'} | {status} |")
    return rows, issues


def main(argv=None):
    parser = argparse.ArgumentParser()
    parser.add_argument("--write", action="store_true", help="refresh the Markdown inventory")
    args = parser.parse_args(argv)
    paths = subprocess.check_output(["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
                                    cwd=ROOT).decode().split("\0")
    files = []
    for path in sorted(map(Path, paths)):
        if path.suffix.lower() != ".sql" and not (path.suffix == ".java" and "/src/main/" in path.as_posix()):
            continue
        if not (ROOT/path).is_file():
            continue
        source = (ROOT/path).read_text(encoding="utf-8-sig")
        if "output" in source.lower() or "trigger" in source.lower():
            files.append((path, source))
    triggers = [(table.lower(), name, event) for row in (HERE/"triggers.txt").read_text().splitlines()
                for table, name, events in [row.split()] for event in events.split(",")]
    rows, issues = review(files, triggers)
    if args.write:
        header = ["# SQL Server OUTPUT inventory", "", "Generated by python -B build/sql-output/check.py --write.",
                  "See [scope and limitations](README.md). Compatible sites require no SQL change.", "",
                  "| File and line | Method or trigger | DML | Target | Matching triggers | INTO | Result |",
                  "|---|---|---|---|---|---|---|"]
        (HERE/"inventory.md").write_text("\n".join(header + rows) + "\n", encoding="utf-8")
    print(f"{len(rows)} OUTPUT sites, {len(issues)} findings")
    for issue in issues:
        print(issue)
    return int(bool(issues))


if __name__ == "__main__":
    raise SystemExit(main())
