#!/usr/bin/env bash
# Sobe o Observador, abre a página ao vivo e roda o teste funcional.
# Com --sem-navegador, não abre a página e sai com o resultado do teste (0 se tudo passou).
set -u
source "$(dirname "${BASH_SOURCE[0]}")/funcoes.sh"

for dep in jq curl java; do
  command -v $dep > /dev/null || { echo "Falta o comando $dep."; exit 1; }
done
preparar_classpath || { echo "O jogo não compilou."; exit 1; }
java -cp "$CP" "$AQUI/Observador.java" "$AQUI" "$EXEC" "$PORTA" > "$EXEC/observador.log" 2>&1 &
OBSERVADOR=$!
trap 'pkill -f "$AQUI/roteiro.sh"; encerra > /dev/null 2>&1; kill $OBSERVADOR 2> /dev/null' EXIT
espera 30 curl -sf -o /dev/null "$URL/estado" || { echo "O Observador não subiu. Veja $EXEC/observador.log."; exit 1; }

echo "Página ao vivo: $URL/"
if [ "${1:-}" != --sem-navegador ]; then
  open "$URL/" 2> /dev/null || xdg-open "$URL/" 2> /dev/null
  sleep 3
fi
: > "$R"
post iniciar > /dev/null
espera 900 grep -q '"tipo":"fim"' "$R"
jq -r 'select(.tipo == "check" and .ok == "nao") | "Falhou: " + .texto' "$R"
jq -r 'select(.tipo == "fim") | .texto' "$R"

if [ "${1:-}" = --sem-navegador ]; then
  grep -q '"tipo":"fim".*"ok":"sim"' "$R"
  exit
fi
echo "A página continua no ar. Use Ctrl+C para encerrar."
wait $OBSERVADOR
