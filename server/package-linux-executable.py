from pathlib import Path

target = Path("target")
jar = target / "Lychee-Arena-Server-1.0.0-SNAPSHOT.jar"
out = target / "lychee-arena-server"

script = """#!/bin/sh
set -eu
if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
  JAVA_CMD="$JAVA_HOME/bin/java"
else
  JAVA_CMD=java
fi
exec "$JAVA_CMD" ${JAVA_OPTS:-} -Dfile.encoding=UTF-8 -jar "$0" "$@"
"""

out.write_bytes(script.encode("utf-8") + jar.read_bytes())
print("generated:", out)