import pathlib, re
root = pathlib.Path("app/src/main/java")
srcs = {str(p): p.read_text(encoding="utf8") for p in root.rglob("*.kt")}
alltext = "\n".join(srcs.values())
testtext = ""
for p in pathlib.Path("app/src/test").rglob("*.kt"):
    testtext += p.read_text(encoding="utf8")
cand = []
for path, text in srcs.items():
    for m in re.finditer(r"^(?:public\s+|internal\s+)?(?:fun|class|object|val|typealias)\s+(?:<[^>]+>\s+)?([A-Za-z_][A-Za-z0-9_]*)", text, re.M):
        name = m.group(1)
        refs = len(re.findall(r"\b" + re.escape(name) + r"\b", alltext))
        trefs = len(re.findall(r"\b" + re.escape(name) + r"\b", testtext))
        if refs <= 1 and trefs == 0:
            line = text[:m.start()].count("\n") + 1
            cand.append(f"{path}:{line}: {name} (main refs={refs})")
print("\n".join(cand) if cand else "none")
print("total candidates:", len(cand))
