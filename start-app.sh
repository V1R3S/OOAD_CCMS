#!/usr/bin/env sh
# Builds Arena and opens it with the demo data. Another data file can be given: ./start-app.sh data/other.bin
set -eu
cd "$(dirname "$0")"
if [ -n "${JAVA_HOME:-}" ]; then
  PATH="$JAVA_HOME/bin:$PATH"
  export PATH
fi
data="${1:-}"
if [ -z "$data" ]; then
  if [ -f data/campus.bin ]; then data=data/campus.bin; else data=data/arena.bin; fi
fi
./build-app.sh
exec java -jar build/arena.jar --data "$data" --demo
