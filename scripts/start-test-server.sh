#!/bin/sh
set -eu

if [ "$#" -gt 1 ]; then
    echo "Usage: $0 [server-directory]" >&2
    exit 2
fi
cd "$(dirname "$0")/.."
repo_root=$(pwd -P)
. "$repo_root/scripts/java-env.sh"
plotmarkers_select_test_java

cd "${1:-servers/Paper-26.3}"
if [ ! -f Paper-26.3-41.jar ]; then
    echo "Required server jar is missing: $PWD/Paper-26.3-41.jar" >&2
    exit 1
fi
printf '%s  %s\n' \
    2b77166ee61886a9bc9ab33dc9e4847fa3538b36d9ba6e5f2fa7ed90973aa748 \
    Paper-26.3-41.jar | shasum -a 256 -c -
"$JAVA_HOME/bin/java" -version
exec "$JAVA_HOME/bin/java" -Xms512M -Xmx2G -Dfile.encoding=UTF-8 -Djava.awt.headless=true \
    --enable-native-access=ALL-UNNAMED --sun-misc-unsafe-memory-access=allow \
    -Dterminal.ansi=false -Dplotmarkers.test-session=plotmarkers-paper-26-3-032 \
    -jar Paper-26.3-41.jar --nogui
