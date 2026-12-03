"""Share of JFR execution samples whose stack contains each frame. Usage: frames.py before.txt after.txt"""
import sys
FRAMES = [
    ("EnvironmentController (any method)", "config.server.environment.EnvironmentController."),
    ("EnvironmentController.hasDottedKeys", "EnvironmentController.hasDottedKeys("),
    ("EnvironmentController.dottedKey", "EnvironmentController.dottedKey("),
    ("java.util.TreeMap (any method)", "java.util.TreeMap."),
    ("EnvironmentPropertySource.resolveMapPlaceholders", "resolveMapPlaceholders("),
    ("Jackson (any)", "jackson."),
    ("Lettuce / Redis (any)", "lettuce"),
]

def stacks(path):
    cur, inside = [], False
    for line in open(path, errors="replace"):
        if "stackTrace = [" in line:
            inside, cur = True, []
        elif inside and line.strip() == "]":
            inside = False
            yield "\n".join(cur)
        elif inside:
            cur.append(line.strip())

res = []
for p in sys.argv[1:3]:
    n, hits = 0, [0] * len(FRAMES)
    for st in stacks(p):
        n += 1
        for i, (_, pat) in enumerate(FRAMES):
            if pat in st:
                hits[i] += 1
    res.append((n, hits))
print(f"| Frame | 5.0.6 ({res[0][0]} samples) | 5.0.7 ({res[1][0]} samples) |\n|---|---|---|")
for i, (name, _) in enumerate(FRAMES):
    print(f"| {name} | {100*res[0][1][i]/res[0][0]:.1f}% | {100*res[1][1][i]/res[1][0]:.1f}% |")
