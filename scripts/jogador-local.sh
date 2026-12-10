#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(dirname "$SCRIPT_DIR")"
source "$SCRIPT_DIR/ambiente-local.sh"

ZK_LIB="$ROOT/.tools/apache-zookeeper-3.9.7-bin/lib"
if [ ! -f "$ZK_LIB/zookeeper-3.9.7.jar" ]; then
  printf 'ZooKeeper local não encontrado em %s. Consulte a seção 2 do README.\n' "$ZK_LIB" >&2
  exit 1
fi
if [ ! -d "$ROOT/target/classes" ]; then
  mvn -q compile
fi

exec java -Dlogback.configurationFile="$ROOT/src/main/resources/logback.xml" \
  -cp "$ROOT/target/classes:$ZK_LIB/*" dungeonsync.Main
