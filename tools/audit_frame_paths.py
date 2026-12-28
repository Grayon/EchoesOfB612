"""Run with python3 tools/audit_frame_paths.py before the remote build.

Check scene and audio callbacks and their named Kotlin helpers. The scan follows
calls within each source directory by name. Inspect overloads, dynamic dispatch,
property getters and deferred callbacks by hand. Only on-device profiling can
establish draw calls, FPS or actual blocking inside SDK calls.
"""

from collections import defaultdict, deque
from pathlib import Path
import re


ROOT = Path(__file__).resolve().parents[1] / "app/src/main/java/com/b612/echoes"
SKIP = re.compile(r"""//[^\n]*|/\*.*?\*/|"{3}.*?"{3}|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'""", re.S)
FUNCTION = re.compile(
    r"(?:(@Synchronized)\s+(?:(?:public|private|internal|protected|override|final)\s+)*)?"
    r"\bfun\s+(?:<[^>]+>\s+)?(?:\w+\.)?(\w+)\s*\("
)
CALL = re.compile(r"\b(\w+)\s*(?:<[\w.,? ]+>)?\s*[(\{]")
ENTRY = re.compile(r"draw\w*|startUpdates|update\w*")
ID_GUARD = re.compile(
    r"^\{\s*if\s*\(\s*(\w+)\s*==\s*(\w+Id)\s*\)\s*return\s+"
    r".*\b\2\s*=\s*\1\s*}$", re.S
)
CHECKS = {
    "opacity animation": re.compile(r"\bsetOpacity\s*\(|\bopacity\s*=(?!=)"),
    "material write": re.compile(
        r"\bset(?:BaseColor|Metallic|Roughness|Normal|EmissiveColor|Occlusion|Specular|"
        r"DepthWrite|CullingMode|ApplyToneMapping|BlendMode|Material)\w*\s*\("
        r"|\.(?:baseColor|emissiveColor|roughness|metallic|materials)\s*=(?!=)"
    ),
    "render resource creation": re.compile(
        r"\b(?:UnlitMaterial|PhysicallyBasedMaterial|MeshResource|TextureResource)\s*\.\s*(?:create\w*|load)\s*\("
        r"|\b(?:Entity|ModelEntity|MeshModel|Facets|LightMesh)\s*\("
    ),
    "blocking operation": re.compile(
        r"@Synchronized\b|\b(?:synchronized|runBlocking|Thread\s*\.\s*sleep|lock|withLock|wait|join|await"
        r"|LockSupport\s*\.\s*park\w*)\s*[({]"
        r"|\bWRITE_BLOCKING\b|\b(?:openRawResource|readBytes)\s*\("
    ),
}


def end_of_group(source, start):
    marker = source[start]
    closing = {"(": ")", "{": "}"}[marker]
    depth = 1
    for i in range(start + 1, len(source)):
        if source[i] == marker:
            depth += 1
        elif source[i] == closing:
            depth -= 1
            if not depth:
                return i + 1
    raise ValueError(f"Unclosed {marker} near line {source.count(chr(10), 0, start) + 1}")


def methods(source):
    # Keep source line numbers intact when ignoring comments and string literals.
    def mask(match):
        token = " " if match[0].startswith("/") else "0"
        return token + "\n" * match[0].count("\n")

    source = SKIP.sub(mask, source)
    for match in FUNCTION.finditer(source):
        params = end_of_group(source, match.end() - 1)
        body = re.match(r"\s*(?::[^={\n]+)?([={])", source[params:])
        if not body:  # abstract declaration
            continue
        start = params + body.end() - 1
        if body[1] == "{":
            end = end_of_group(source, start)
        else:
            # Expression bodies may include nested lambdas or a multiline when.
            end = start + 1
            while end < len(source):
                char = source[end]
                if char in "({":
                    end = end_of_group(source, end)
                elif (char == "\n" and source[start:end].rstrip()[-1] not in "=.+-*/|&?:"
                      and not source[end:].lstrip().startswith((".", "?."))):
                    break
                else:
                    end += 1
        if match[1]:
            start = match.start()
        yield match[2], source.count("\n", 0, start) + 1, source[start:end]


def audit(files):
    definitions = defaultdict(list)
    queue = deque()
    for path in files:
        package = path.parent
        for name, line, body in methods(path.read_text(encoding="utf-8")):
            definitions[package, name].append((path, line, body))
            if ENTRY.fullmatch(name):
                queue.append((package, (name,)))
    if not queue:
        raise ValueError("No frame entry points found")

    visited = set()
    hits = {}
    guarded = set()
    while queue:
        package, chain = queue.popleft()
        key = package, chain[-1]
        if key in visited:
            continue
        visited.add(key)
        for path, line, body in definitions[key]:
            for label, pattern in CHECKS.items():
                for match in pattern.finditer(body):
                    at = line + body.count("\n", 0, match.start())
                    # Permitted on a landmark ID transition. Keep these locations
                    # visible so a reviewer can verify the ID really is discrete.
                    if match[0].startswith("setBaseColor(") and ID_GUARD.match(body):
                        guarded.add((path, at))
                        continue
                    hits.setdefault((path, at, label), " → ".join(chain))
            for call in CALL.finditer(body):
                if (package, call[1]) in definitions:
                    queue.append((package, (*chain, call[1])))
    return sum(len(definitions[key]) for key in visited), hits, guarded


if __name__ == "__main__":
    paths = sorted(path for area in ("scene", "audio") for path in (ROOT / area).rglob("*.kt"))
    count, violations, guarded = audit(paths)
    for file, number in sorted(guarded):
        print(f"{file.relative_to(ROOT)}:{number}: ID-guarded palette write, review when changed")
    for (file, number, issue), trace in sorted(violations.items()):
        print(f"{file.relative_to(ROOT)}:{number}: {issue} ({trace})")
    print(f"Checked {count} Kotlin functions in {len(paths)} files, {len(violations)} issues.")
    raise SystemExit(1 if violations else 0)
