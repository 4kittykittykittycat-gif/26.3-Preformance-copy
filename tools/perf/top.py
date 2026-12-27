"""What a .cpuprofile's time went to: idle or not, then functions by their own time and with what they call."""
import collections, json, re, sys

for file in sys.argv[1:]:
    p = json.load(open(file))
    nodes = {n["id"]: n for n in p["nodes"]}
    parent = {c: n["id"] for n in p["nodes"] for c in n.get("children", [])}
    own = collections.Counter()
    for s, d in zip(p["samples"], p["timeDeltas"]):
        own[s] += max(d, 0)
    total = sum(own.values()) or 1

    def name(i):
        f = nodes[i]["callFrame"]
        return (f["functionName"] or "?") + ("" if f["url"].startswith("wasm") else " [js]")

    mine, whole = collections.Counter(), collections.Counter()
    for i, t in own.items():
        mine[name(i)] += t
        seen = set()
        while i is not None:
            n = name(i)
            if n not in seen:
                seen.add(n)
                whole[n] += t
            i = parent.get(i)
    label = file.rsplit("/", 1)[-1].split(".")[0]
    print(f"PROF {label} total {total / 1000:.0f} ms, idle {mine['(idle) [js]'] / total:.1%}, program {mine['(program) [js]'] / total:.1%}, gc {mine['(garbage collector) [js]'] / total:.1%}")
    for n, t in mine.most_common(70):
        print(f"PROF {label} own {t / total:6.2%} {n[:170]}")
    for n, t in whole.most_common(170):
        print(f"PROF {label} all {t / total:6.2%} {n[:170]}")
