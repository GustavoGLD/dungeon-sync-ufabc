# Funções do teste ao vivo, carregadas por rodar.sh e roteiro.sh.
AQUI="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RAIZ_JOGO="$(dirname "$AQUI")"
EXEC="$RAIZ_JOGO/.local/ao-vivo"
PORTA="${PORTA:-8765}"
URL="http://127.0.0.1:$PORTA"
S="$EXEC/sessao"
R="$EXEC/roteiro.jsonl"
PASSO=1.2
OK=0
FALHAS=0

preparar_classpath() {
  mkdir -p "$EXEC"
  (cd "$RAIZ_JOGO" && ./mvnw -q compile dependency:build-classpath -Dmdep.outputFile="$EXEC/cp.txt" > /dev/null) || return 1
  CP="$RAIZ_JOGO/target/classes:$(cat "$EXEC/cp.txt")"
}

# Cada linha de roteiro.jsonl é um passo que a página mostra: cena, comando, processo, check, nota ou fim.
registra() {
  jq -nc --arg tipo "$1" --arg quem "${2:-}" --arg texto "${3:-}" --arg ok "${4:-}" \
    '{t: (now * 1000 | floor), tipo: $tipo, quem: $quem, texto: $texto, ok: $ok}' >> "$R"
}
post() { curl -s -X POST -H 'X-Teste-Ao-Vivo: 1' "$URL/$1"; }

nome() { case $1 in A) echo Ana ;; B) echo Bruno ;; C) echo Carla ;; esac; }
q() { curl -s "$URL/estado" | jq -r "$1"; }
campo() { q ".estado[\"$1\"] // \"\""; }
fase() { [ "$(campo fase)" = "$1" ]; }
pj() {  # pj <nome> <campo>: campo do personagem em /state (hp, hpMax, ataque, classe)
  curl -s "$URL/estado" | jq -r --arg n "$1" --arg c "$2" '(.estado // {}) as $e
    | ([$e | to_entries[] | select((.key | test("^p\\..*\\.nome$")) and .value == $n) | .key | sub("nome$"; "")][0]) as $k
    | if $k then $e[$k + $c] else "" end'
}
tem() { grep -qF -- "$2" "$S/out$1.log" 2>/dev/null; }
nos3() { tem A "$1" && tem B "$1" && tem C "$1"; }
conta() { grep -cF -- "$2" "$S/out$1.log" 2>/dev/null || true; }

ate() {  # ate <segundos> <descrição> <condição...>: espera a condição e registra a verificação
  local fim=$((SECONDS + $1)) d=$2
  shift 2
  until "$@" > /dev/null 2>&1; do
    if ((SECONDS >= fim)); then registra check "" "$d" nao; FALHAS=$((FALHAS + 1)); return 1; fi
    sleep 0.3
  done
  registra check "" "$d" sim
  OK=$((OK + 1))
}
nunca() {  # nunca <segundos> <descrição> <condição...>: a condição não pode ficar verdadeira
  local fim=$((SECONDS + $1)) d=$2
  shift 2
  while ((SECONDS < fim)); do
    if "$@" > /dev/null 2>&1; then registra check "" "$d" nao; FALHAS=$((FALHAS + 1)); return 1; fi
    sleep 0.3
  done
  registra check "" "$d" sim
  OK=$((OK + 1))
}
espera() {  # espera <segundos> <condição...>: como ate, sem registrar
  local fim=$((SECONDS + $1))
  shift
  until "$@" > /dev/null 2>&1; do ((SECONDS >= fim)) && return 1; sleep 0.2; done
}

# Cada jogador é um processo do jogo lendo de um FIFO; o "hold" mantém o FIFO aberto entre comandos.
vivo() { kill -0 "$(cat "$S/pid$1" 2> /dev/null)" 2> /dev/null; }
sobe() {
  for p in "$@"; do
    rm -f "$S/in$p" "$S/out$p.log"
    mkfifo "$S/in$p"
    java -cp "$CP" dungeonsync.Main < "$S/in$p" > "$S/out$p.log" 2>&1 &
    echo $! > "$S/pid$p"
    sleep 100000 > "$S/in$p" &
    echo $! > "$S/hold$p"
    registra processo "$p" iniciado
  done
}
manda() {
  registra comando "$1" "$2"
  vivo "$1" && echo "$2" > "$S/in$1"
  sleep "$PASSO"
}
juntos() {  # juntos A 'cmd' B 'cmd': os dois comandos no mesmo instante
  registra comando "$1" "$2"
  registra comando "$3" "$4"
  echo "$2" > "$S/in$1" & local x=$!
  echo "$4" > "$S/in$3" & local y=$!
  wait $x $y
  sleep "$PASSO"
}
derruba() {
  registra processo "$1" "kill -9"
  kill -9 "$(cat "$S/pid$1")" 2> /dev/null
  kill "$(cat "$S/hold$1")" 2> /dev/null
}
encerra() {
  for p in A B C; do vivo $p && echo sair > "$S/in$p"; done
  sleep 1
  for p in A B C; do
    kill "$(cat "$S/hold$p" 2> /dev/null)" 2> /dev/null
    vivo $p && kill -9 "$(cat "$S/pid$p")"
  done
}

cena() { registra cena "" "$1"; sleep 0.8; }
novo_jogo() {
  encerra
  post limpar > /dev/null
  rm -rf "$S"
  mkdir -p "$S"
  registra jogo "" "$1"
  sleep 1
}
lobby() {  # A Guerreiro, B Mago e C Clérigo, até o início da partida
  sobe A B C
  sleep 3
  manda A Ana; manda B Bruno; manda C Carla
  manda A 'escolher guerreiro'; manda B 'escolher mago'; manda C 'escolher clérigo'
  ate 8 "Partida iniciada nos três terminais" nos3 "Partida iniciada"
}
prontos3() {
  manda A pronto; manda B pronto; manda C pronto
  ate 8 "Todos prontos: rodada 1 aberta" eval 'fase TURNO_JOGADORES && [ "$(campo rodada)" = 1 ]'
}
