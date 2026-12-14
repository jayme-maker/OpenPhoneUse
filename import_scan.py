import pathlib, re
root = pathlib.Path("app/src/main/java")
out = []
for p in root.rglob("*.kt"):
    text = p.read_text(encoding="utf8")
    lines = text.splitlines()
    body = "\n".join(l for l in lines if not l.startswith("import "))
    for l in lines:
        m = re.match(r"import\s+([\w.]+)(?:\s+as\s+(\w+))?\s*$", l.strip())
        if not m:
            continue
        name = m.group(2) or m.group(1).split(".")[-1]
        if name == "*":
            continue
        if not re.search(r"\b" + re.escape(name) + r"\b", body):
            out.append(f"{p}: {l.strip()}")
print("\n".join(out) if out else "none")
print("total:", len(out))
