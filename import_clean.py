import pathlib, re
root = pathlib.Path("app/src/main/java")
KEEP = {"getValue", "setValue"}  # delegation operators: used implicitly by `by`, never named
removed = []
for p in root.rglob("*.kt"):
    text = p.read_text(encoding="utf8")
    lines = text.splitlines()
    body = "\n".join(l for l in lines if not l.startswith("import "))
    dead = []
    for l in lines:
        m = re.match(r"import\s+([\w.]+)(?:\s+as\s+(\w+))?\s*$", l.strip())
        if not m:
            continue
        name = m.group(2) or m.group(1).split(".")[-1]
        if name == "*" or name in KEEP:
            continue
        if not re.search(r"\b" + re.escape(name) + r"\b", body):
            dead.append(l.strip())
    if dead:
        s = text
        for d in dead:
            s = s.replace(d + "\n", "", 1)
        p.write_text(s, encoding="utf8", newline="\n")
        removed += [f"{p}: {d}" for d in dead]
print("\n".join(removed))
print("removed:", len(removed))
