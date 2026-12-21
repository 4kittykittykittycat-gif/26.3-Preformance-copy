"""Writes client/.../mission/MissionMapData.java from blocks.gz and palette.json (node build.cjs)."""
import base64, json, pathlib

here = pathlib.Path(__file__).parent
data = base64.b64encode((here / "blocks.gz").read_bytes()).decode()
palette = json.loads((here / "palette.json").read_text())
parts = [data[i:i + 60000] for i in range(0, len(data), 60000)]
lines = ["package incari.client.mission;", "", "/**",
         " * The mission map, generated from the handoff's {@code Prison-Record.schem} (the draped-flag outpost; tools/mission/convert.py):",
         " * 500 x 500 columns, local y -14..57 (world 50..121), x fastest, then z, then y, one palette",
         " * index a block, gzipped and in Base64. Regenerate with {@code tools/mission/encode.py}; don't edit.",
         " */", "final class MissionMapData {", "", "    static final String[] PALETTE = {"]
lines += ['        "%s",' % p for p in palette]
lines += ["    };", "", "    static final String[] DATA = {"]
lines += ['        "%s",' % x for x in parts]
lines += ["    };", "", "    private MissionMapData() {}", "}", ""]
out = here.parent.parent / "client/src/main/java/incari/client/mission/MissionMapData.java"
out.write_text("\n".join(lines))
