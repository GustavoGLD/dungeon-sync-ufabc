#!/usr/bin/env bash
# Carregue com: source scripts/ambiente-local.sh

DUNGEONSYNC_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
export DUNGEONSYNC_ROOT

if [ -x "$DUNGEONSYNC_ROOT/.tools/jdk-25/bin/javac" ]; then
  export JAVA_HOME="$DUNGEONSYNC_ROOT/.tools/jdk-25"
  export PATH="$JAVA_HOME/bin:$PATH"
fi

if [ -x "$DUNGEONSYNC_ROOT/.tools/apache-maven-3.9.16/bin/mvn" ]; then
  export PATH="$DUNGEONSYNC_ROOT/.tools/apache-maven-3.9.16/bin:$PATH"
fi

mkdir -p "$DUNGEONSYNC_ROOT/.tools/maven-repository" "$DUNGEONSYNC_ROOT/.tools/maven-user"
export MAVEN_USER_HOME="$DUNGEONSYNC_ROOT/.tools/maven-user"
export MAVEN_OPTS="${MAVEN_OPTS:+$MAVEN_OPTS }-Dmaven.repo.local=$DUNGEONSYNC_ROOT/.tools/maven-repository"

printf 'DungeonSync: %s\n' "$DUNGEONSYNC_ROOT"
java -version 2>&1 | head -n 1
if command -v mvn >/dev/null 2>&1; then
  mvn -version 2>&1 | head -n 1
else
  printf 'Maven não encontrado; instale Maven ou use ./mvnw.\n' >&2
fi
