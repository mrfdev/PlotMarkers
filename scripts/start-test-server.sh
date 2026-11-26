#!/bin/sh
set -eu

if [ "$#" -gt 1 ]; then
    echo "Usage: $0 [server-directory-under-servers]" >&2
    exit 2
fi
cd "$(dirname "$0")/.."
repo_root=$(pwd -P)
. "$repo_root/scripts/java-env.sh"
plotmarkers_select_test_java

release_property() {
    sed -n "s/^$1=//p" "$repo_root/gradle.properties"
}
paper_target=$(release_property paperTarget)
paper_build=$(release_property paperApiBuild)
paper_channel=$(release_property paperChannel)
paper_sha256=$(release_property paperServerSha256)
release_build=$(release_property releaseBuild)
if [ "$paper_target" != 26.3 ] || [ "$paper_channel" != stable ]; then
    echo "The test server must use the pinned Paper 26.3 STABLE release." >&2
    exit 1
fi
case "$paper_build" in ''|*[!0-9]*) echo "Invalid Paper build" >&2; exit 1 ;; esac
case "$release_build" in ''|*[!0-9]*) echo "Invalid release build" >&2; exit 1 ;; esac
case "$paper_sha256" in ''|*[!0-9a-f]*) echo "Invalid Paper SHA-256" >&2; exit 1 ;; esac
[ "${#paper_sha256}" -eq 64 ] || { echo "Invalid Paper SHA-256" >&2; exit 1; }

cd "${1:-servers/Paper-26.3-stable-034}"
case "$(pwd -P)" in
    "$repo_root"/servers/*) ;;
    *) echo "Only isolated directories under $repo_root/servers are allowed." >&2; exit 1 ;;
esac
server_jar="Paper-${paper_target}-${paper_build}.jar"
if [ ! -f "$server_jar" ]; then
    echo "Required server jar is missing: $PWD/$server_jar" >&2
    exit 1
fi
printf '%s  %s\n' "$paper_sha256" "$server_jar" | shasum -a 256 -c -
"$JAVA_HOME/bin/java" -version
exec "$JAVA_HOME/bin/java" -Xms512M -Xmx2G -Dfile.encoding=UTF-8 -Djava.awt.headless=true \
    --enable-native-access=ALL-UNNAMED \
    -Dterminal.ansi=false "-Dplotmarkers.test-session=plotmarkers-paper-26-3-${release_build}" \
    -jar "$server_jar" --nogui
