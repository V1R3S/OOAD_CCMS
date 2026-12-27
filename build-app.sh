#!/usr/bin/env sh
set -eu
cd "$(dirname "$0")"
if [ -n "${JAVA_HOME:-}" ]; then
  PATH="$JAVA_HOME/bin:$PATH"
  export PATH
fi
if ! command -v javac >/dev/null 2>&1; then
  echo "Arena needs JDK 17 or newer. Set JAVA_HOME or add the JDK bin directory to PATH." >&2
  exit 1
fi
# A generated directory relative to the project root.
rm -rf build/app-classes
mkdir -p build/app-classes
find src/main/java -name '*.java' > build/sources.txt
javac -encoding UTF-8 --release 17 -d build/app-classes @build/sources.txt
jar --create --file build/arena.jar --main-class edu.aau.arena.ui.ArenaApp -C build/app-classes . -C . aau.png
# The tests are JUnit tests, so Maven runs them. "ui-test" adds the tests that open windows.
case "${1:-}" in
  '') exit 0 ;;
  test) set -- test ;;
  ui-test) set -- -Pui-tests test ;;
  *) echo "Usage: ./build-app.sh [test | ui-test]" >&2; exit 2 ;;
esac
if ! command -v mvn >/dev/null 2>&1; then
  echo "The tests need Maven 3.9 or newer on the PATH." >&2
  exit 1
fi
mvn -B "$@"
