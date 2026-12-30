#!/bin/sh
# Exercise the exact packaged code, without compiling the plugin or starting Paper.
set -eu
umask 077
if [ "$#" -ne 1 ] || [ ! -f "$1" ] || [ ! -f "$1.sha256" ]; then
    echo "Usage: $0 PATH/TO/PLUGIN.jar (with adjacent .jar.sha256)" >&2
    exit 2
fi
root=$(CDPATH= cd -P "$(dirname "$0")/.." && pwd -P)
. "$root/scripts/java-env.sh"
plotmarkers_build_environment "$root"

# Use only the API and math libraries already cached by the verified Gradle build.
classpath=$(python3 -B - "$root" "$1" <<'PY'
from pathlib import Path
import hashlib
import os
import sys
import xml.etree.ElementTree as ET

root, jar = map(Path, sys.argv[1:])
digest = hashlib.sha256(jar.read_bytes()).hexdigest()
if digest != Path(str(jar) + ".sha256").read_text().split()[0]:
    raise SystemExit(f"Checksum mismatch for {jar}")
print(f"{jar.name}  {digest}", file=sys.stderr)
cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
metadata = ET.parse(root / "gradle/verification-metadata.xml")
libs = [jar.resolve()]
for name in ("bluemap-api", "flow-math"):
    component = metadata.find(f".//{{*}}component[@name='{name}']")
    group, version = component.get("group"), component.get("version")
    filename = f"{name}-{version}.jar"
    checksum = component.find(f"{{*}}artifact[@name='{filename}']/{{*}}sha256").get("value")
    for path in (cache / group / name / version).glob("*/" + filename):
        if hashlib.sha256(path.read_bytes()).hexdigest() == checksum:
            libs.append(path)
            break
    else:
        raise SystemExit(f"Missing verified copy of {filename} in {cache}")
print(os.pathsep.join(map(str, libs)))
PY
)
mkdir -p "$root/servers"
classes=$(mktemp -d "$root/servers/scale-micro.XXXXXXXX")
trap 'rm -rf "$classes"' EXIT
"$JAVA_HOME/bin/javac" --release 25 -proc:none -Xlint:deprecation -Werror -cp "$classpath" -d "$classes" \
    "$root/src/test/java/com/bobcat00/plotmarkers/ScaleBenchmark.java"
JAVA_HOME=$PLOTMARKERS_TEST_JAVA_HOME
PATH="$JAVA_HOME/bin:$PATH"
"$JAVA_HOME/bin/java" -Xms128m -Xmx384m -XX:ActiveProcessorCount=2 -cp "$classes:$classpath" \
    com.bobcat00.plotmarkers.ScaleBenchmark
