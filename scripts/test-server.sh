#!/usr/bin/env bash
# Local Paper 26.3 test server for PlayerManager-Free.
# Everything it creates lives in the git-ignored .server/ directory.
#
#   scripts/test-server.sh prepare   download Paper and install the current plugin jar
#   scripts/test-server.sh run       prepare, then start the server in the foreground
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
SERVER_DIR="$ROOT/.server"
PAPER_VERSION="26.3"
PAPER_BUILD="278"
PAPER_FILE="$SERVER_DIR/paper-${PAPER_VERSION}-${PAPER_BUILD}.jar"
PAPER_SHA256="4f241ca112ac83c862ef6ccb06fa9b6f89a2e65a3ca20d0d3e0ab90815683a80"
PAPER_URL="https://fill-data.papermc.io/v1/objects/${PAPER_SHA256}/paper-${PAPER_VERSION}-${PAPER_BUILD}.jar"
PLUGIN_DIR="$SERVER_DIR/plugins"
PANEL_PORT="${PANEL_PORT:-18080}"
GAME_PORT="${GAME_PORT:-25575}"
MEMORY="${MEMORY:-1536M}"
ASSETS_ACCEPT_DOWNLOAD="${ASSETS_ACCEPT_DOWNLOAD:-true}"
PLUGIN_VERSION="$(sed -n 's/^version=//p' "$ROOT/gradle.properties" | tr -d '\r')"
USER_AGENT="PlayerManager-Free/${PLUGIN_VERSION:-dev} (local test server; aloramia)"

prepare() {
  mkdir -p "$SERVER_DIR" "$PLUGIN_DIR"

  if [ ! -f "$PAPER_FILE" ] || ! echo "${PAPER_SHA256}  ${PAPER_FILE}" | sha256sum -c - >/dev/null 2>&1; then
    echo "Downloading Paper ${PAPER_VERSION} build ${PAPER_BUILD}..."
    curl --fail --location --retry 3 --user-agent "$USER_AGENT" --output "$PAPER_FILE.tmp" "$PAPER_URL"
    echo "${PAPER_SHA256}  ${PAPER_FILE}.tmp" | sha256sum -c -
    mv "$PAPER_FILE.tmp" "$PAPER_FILE"
  fi

  printf 'eula=true\n' > "$SERVER_DIR/eula.txt"

  cat > "$SERVER_DIR/server.properties" <<EOF
server-port=${GAME_PORT}
online-mode=false
motd=PlayerManager-Free test server
max-players=20
view-distance=2
simulation-distance=2
spawn-protection=0
enable-command-block=false
allow-nether=false
level-type=minecraft\:flat
generate-structures=false
white-list=false
enforce-whitelist=false
broadcast-console-to-ops=false
enable-status=true
EOF

  echo "Building plugin jar..."
  (cd "$ROOT" && ./gradlew --quiet shadowJar)

  local jar
  jar="$(ls -t "$ROOT"/build/libs/PlayerManager-Free-*.jar | head -n 1)"
  rm -f "$PLUGIN_DIR"/PlayerManager-Free-*.jar
  cp "$jar" "$PLUGIN_DIR/"

  local data_dir="$PLUGIN_DIR/PlayerManager-Free"
  mkdir -p "$data_dir"
  if [ ! -f "$data_dir/config.yml" ]; then
    cat > "$data_dir/config.yml" <<EOF
web:
  bind: "127.0.0.1"
  port: ${PANEL_PORT}
  session-hours: 12
  secure-cookies: false
  public-url: ""
assets:
  accept-download: ${ASSETS_ACCEPT_DOWNLOAD}
skins:
  enabled: true
  cache-hours: 24
playtime-checkpoint-seconds: 10
EOF
  fi

  echo "Prepared $(basename "$jar") for Paper ${PAPER_VERSION} build ${PAPER_BUILD}."
}

run() {
  prepare
  cd "$SERVER_DIR"
  exec java -Xms512M -Xmx"$MEMORY" -jar "$PAPER_FILE" --nogui
}

case "${1:-run}" in
  prepare) prepare ;;
  run) run ;;
  *) echo "Usage: $0 [prepare|run]" >&2; exit 2 ;;
esac
