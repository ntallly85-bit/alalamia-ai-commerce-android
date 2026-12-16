#!/usr/bin/env bash
# Tests production command components on a JVM without installing Android SDK.
# Full app compilation still runs in the existing Android Gradle/CI workflow.
set -euo pipefail
cd "$(dirname "$0")/.."
cache="${XDG_CACHE_HOME:-$HOME/.cache}/alalamia-command-tests"
mkdir -p "$cache"
gradle_lib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/gradle-8.10.2-bin" -path '*/gradle-8.10.2/lib' -type d -print -quit 2>/dev/null || true)
if [[ -z "$gradle_lib" ]]; then
  bash ./gradlew --version >/dev/null
  gradle_lib=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper/dists/gradle-8.10.2-bin" -path '*/gradle-8.10.2/lib' -type d -print -quit)
fi
fetch() {
  local target="$cache/${1##*/}"
  if [[ ! -s "$target" ]]; then
    curl --fail --silent --show-error --location "https://repo.maven.apache.org/maven2/$1" -o "$target.tmp"
    mv "$target.tmp" "$target"
  fi
  printf '%s' "$target"
}
json=$(fetch org/json/json/20240303/json-20240303.jar)
junit=$(fetch junit/junit/4.13.2/junit-4.13.2.jar)
hamcrest=$(fetch org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar)
stdlib=$(find "$gradle_lib" -maxdepth 1 -name 'kotlin-stdlib-*.jar' -print -quit)
annotations=$(find "$gradle_lib" -maxdepth 1 -name 'annotations-*.jar' -print -quit)
classpath="$json:$junit:$hamcrest:$stdlib:$annotations"
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
main=app/src/main/java/com/alalamia/aicommerce
suite=app/src/test/java/com/alalamia/aicommerce
case "${1:-all}" in
  signature) components=(SignedCommandVerifier) ;;
  journal) components=(CommandExecutionJournal) ;;
  all) components=(SignedCommandVerifier CommandExecutionJournal) ;;
  *) echo 'Usage: test-command-jvm.sh [signature|journal|all]' >&2; exit 2 ;;
esac
sources=()
tests=()
for component in "${components[@]}"; do
  sources+=("$main/$component.kt" "$suite/${component}Test.kt")
  tests+=("com.alalamia.aicommerce.${component}Test")
done
java -cp "$gradle_lib/*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -jvm-target 17 -classpath "$classpath" -d "$build/classes" \
  "${sources[@]}"
java -cp "$build/classes:app/src/test/resources:$classpath" org.junit.runner.JUnitCore "${tests[@]}"
