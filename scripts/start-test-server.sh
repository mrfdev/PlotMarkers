#!/bin/sh
set -eu
umask 077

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
cd "${1:-servers/Paper-${paper_target}-${paper_channel}-${release_build}-${paper_build}-populated}"
case "$(pwd -P)" in
    "$repo_root"/servers/Paper-26.4.1-beta-"$release_build"-*) ;;
    *) echo "Only current, isolated test fixtures are allowed." >&2; exit 1 ;;
esac
fixture_build=$(sed -n '1p' .plotmarkers-fixture)
fixture_mode=$(sed -n '2p' .plotmarkers-fixture)
if [ "$fixture_build" = "$(release_property paperCompatibilityBuild)" ]; then
    paper_build=$fixture_build
    paper_sha256=$(release_property paperCompatibilitySha256)
fi
[ "$paper_target:$paper_channel:$paper_build" = "26.4.1:beta:$fixture_build" ] || exit 1
python3 -B "$repo_root/scripts/fixture.py" "$(pwd -P)" --verify --paper-build "$paper_build" --mode "$fixture_mode"
case "$paper_build" in ''|*[!0-9]*) echo "Invalid Paper build" >&2; exit 1 ;; esac
case "$release_build" in ''|*[!0-9]*) echo "Invalid release build" >&2; exit 1 ;; esac
case "$paper_sha256" in ''|*[!0-9a-f]*) echo "Invalid Paper SHA-256" >&2; exit 1 ;; esac
[ "${#paper_sha256}" -eq 64 ] || { echo "Invalid Paper SHA-256" >&2; exit 1; }

server_jar="Paper-${paper_target}-${paper_build}.jar"
if [ ! -f "$server_jar" ]; then
    echo "Required server jar is missing: $PWD/$server_jar" >&2
    exit 1
fi
printf '%s  %s\n' "$paper_sha256" "$server_jar" | shasum -a 256 -c -
test_session="plotmarkers-paper-$(printf '%s' "$paper_target" | tr '.' '-')-${paper_build}-${release_build}-${fixture_mode}"
"$JAVA_HOME/bin/java" -version
# Clients initiate connections to the fixture. The server itself needs no
# outbound connections, even to loopback. Prove denial against our own local
# listener before replacing the probe with Java in the same sandbox.
exec /usr/bin/sandbox-exec -p '(version 1)
    (allow default)
    (deny network-outbound)
    (deny network-bind)
    (allow network-bind (local ip "localhost:*"))' \
    python3 -I -S -B -c '
import errno, os, socket, sys
with socket.socket() as listener, socket.socket() as probe:
    listener.bind(("127.0.0.1", 0))
    listener.listen(1)
    probe.settimeout(1)
    if probe.connect_ex(listener.getsockname()) not in (errno.EPERM, errno.EACCES):
        raise SystemExit("Cannot verify outbound denial. Refusing to start Paper.")
print("Verified outbound denial. Java uses the local fixture hosts file.", flush=True)
os.execv(sys.argv[1], sys.argv[1:])
' "$JAVA_HOME/bin/java" "-Djdk.net.hosts.file=$repo_root/scripts/fixture.hosts" \
    -Xms512M -Xmx2G -Dfile.encoding=UTF-8 -Djava.awt.headless=true \
    -XX:ActiveProcessorCount=4 -Dterminal.jline=false -Dapple.awt.UIElement=true \
    --enable-native-access=ALL-UNNAMED \
    -Dterminal.ansi=false "-Dplotmarkers.test-session=$test_session" \
    -jar "$server_jar" --nogui
