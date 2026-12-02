#!/usr/bin/env bash
set -u
cd "$(dirname "$0")"
test_root="$PWD"
if [ "${ACCEPT_MINECRAFT_EULA:-}" != true ]; then echo "Set ACCEPT_MINECRAFT_EULA=true only after accepting the Minecraft EULA for this test."; exit 1; fi
: "${TAIYITIST_JAR:?Set TAIYITIST_JAR to the 90b0060e server JAR}"
: "${FABRIC_API_JAR:?Set FABRIC_API_JAR to Fabric API 0.116.1+1.21.1}"
: "${FLOWERSTONE_JAR:?Set FLOWERSTONE_JAR to the development mod JAR}"
mkdir -p server/mods
cp "$TAIYITIST_JAR" server/taiyitist.jar
cp "$FABRIC_API_JAR" server/mods/fabric-api.jar
cp "$FLOWERSTONE_JAR" server/mods/flowerstone.jar
printf 'eula=true\n' > server/eula.txt
printf 'server-ip=127.0.0.1\nserver-port=25578\nonline-mode=false\nview-distance=3\nsimulation-distance=3\nmax-players=2\nspawn-protection=0\n' > server/server.properties
cd server
rm -f control.pipe
mkfifo control.pipe
exec 3<>control.pipe
proxy_port=$(python3 -c 'import os,urllib.parse;print(urllib.parse.urlparse(os.environ["HTTPS_PROXY"]).port)')
java -Xmx2G -Dhttps.proxyHost=127.0.0.1 -Dhttps.proxyPort="$proxy_port" -Dhttp.proxyHost=127.0.0.1 -Dhttp.proxyPort="$proxy_port" -Dhttp.nonProxyHosts='localhost|127.*' -Djavax.net.ssl.trustStore=/etc/ssl/certs/java/cacerts -jar taiyitist.jar nogui < control.pipe > "$test_root/server.log" 2>&1 &
server_pid=$!
trap 'echo stop >&3 2>/dev/null || true; kill "$server_pid" 2>/dev/null || true; wait "$server_pid" 2>/dev/null || true; exec 3>&-' EXIT
ready=0
for _ in $(seq 1 180); do
  if grep -q 'Done (' "$test_root/server.log"; then ready=1; break; fi
  if ! kill -0 "$server_pid" 2>/dev/null; then break; fi
  sleep 2
done
if [ "$ready" != 1 ]; then echo SERVER_NOT_READY; tail -60 "$test_root/server.log"; exit 1; fi
echo SERVER_READY
node "$test_root/bots/${BOT_SCRIPT:-connect.js}"
status=$?
echo stop >&3
for _ in $(seq 1 20); do kill -0 "$server_pid" 2>/dev/null || break; sleep 1; done
tail -45 "$test_root/server.log"
exit "$status"
