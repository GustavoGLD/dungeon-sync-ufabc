#!/usr/bin/env bash
# Teste funcional do DungeonSync com três jogadores reais (Ana, Bruno e Carla) e o ZooKeeper local.
# Roda pelo Observador (rodar.sh), porque as verificações leem o estado por ele.
set -u
source "$(dirname "${BASH_SOURCE[0]}")/funcoes.sh"

lobby_e_eleicao() {
  cena "Lobby e eleição"
  sobe A B C
  sleep 3
  manda A Ana; manda B Bruno; manda C Carla
  ate 6 "Os três terminais mostram Ana como líder" nos3 "[ELECTION] Líder: Ana"
  ate 3 "Um único coordenador: o menor nó de /players é o de Ana" \
    eval '[ "$(q ".jogadores[0].nome")" = Ana ] && [ "$(q ".jogadores | length")" = 3 ]'

  cena "Comandos antes da partida"
  manda A pronto
  ate 3 "pronto sem partida é recusado" tem A "Ainda não há partida"
  manda B abrir
  ate 3 "abrir sem partida não encontra baú" tem B "Não há baú para abrir agora"
}

lock_de_classe() {
  cena "Lock de classe"
  juntos A 'escolher mago' B 'escolher mago'
  ate 5 "Só um jogador reserva o Mago" \
    eval '[ $(( $(conta A "Você escolheu Mago") + $(conta B "Você escolheu Mago") )) = 1 ]'
  ate 3 "O outro recebe a recusa" eval 'tem A "Mago já foi escolhido" || tem B "Mago já foi escolhido"'
  if tem A "Você escolheu Mago"; then manda B 'escolher guerreiro'; else manda A 'escolher guerreiro'; fi
  manda C 'escolher clérigo'
  ate 8 "Partida iniciada nos três terminais" nos3 "Partida iniciada"
  ate 3 "/state em PREPARACAO com três personagens e /ready/andar-1 criado" \
    eval 'fase PREPARACAO && [ "$(q ".estado.personagens | split(\",\") | length")" = 3 ] && [ "$(q ".prontos | has(\"andar-1\")")" = true ]'
  manda C 'escolher mago'
  ate 3 "escolher depois do início é recusado" tem C "As classes estão travadas"
}

barreira() {
  cena "Barreira de prontidão"
  manda A pronto; manda B pronto
  nunca 3 "Com 2 de 3 prontos a barreira continua fechada" eval '! fase PREPARACAO'
  manda B pronto
  ate 3 "Um segundo pronto responde que já está pronto" tem B "Você já está pronto"
  manda C pronto
  ate 6 "Os três terminais recebem Todos prontos" nos3 "[BARRIER] Todos prontos"
  ate 3 "/state passa a TURNO_JOGADORES, rodada 1" eval 'fase TURNO_JOGADORES && [ "$(campo rodada)" = 1 ]'
}

controle_de_rodada() {
  cena "Controle de rodada"
  ATK_A=$(pj Ana ataque); ATK_B=$(pj Bruno ataque); ATK_C=$(pj Carla ataque)
  local hp_a hp_b
  hp_a=$(pj Ana hpMax); hp_b=$(pj Bruno hpMax)
  manda A atacar
  manda A atacar
  ate 4 "A segunda ação de Ana é descartada" tem A "Ação de Ana descartada: já agiu nesta rodada"
  ate 3 "O Goblin tem 80 HP iniciais e perde HP uma única vez" \
    eval '[ "$(campo inimigo.hpMax)" = 80 ] && [ "$(campo inimigo.hp)" = $((80 - ATK_A)) ]'
  manda B defender
  manda C "curar $(pj Bruno classe | tr '[:upper:]' '[:lower:]')"
  ate 6 "O inimigo ataca e abre a rodada 2" eval '[ "$(campo rodada)" = 2 ]'
  ate 3 "Dano do inimigo: Ana -12, Bruno defendendo -6, Carla -12" \
    eval '[ "$(pj Ana hp)" = $((hp_a - 12)) ] && [ "$(pj Bruno hp)" = $((hp_b - 6)) ] && [ "$(pj Carla hp)" = 88 ]'
}

fila_fifo() {
  cena "Fila FIFO"
  local hp_g ordem
  hp_g=$(campo inimigo.hp)
  juntos B atacar C atacar
  ate 5 "Os dois ataques simultâneos são aplicados uma vez cada" \
    eval '[ "$(campo inimigo.hp)" = $((hp_g - ATK_B - ATK_C)) ]'
  ate 3 "O líder consome a fila em ordem crescente" eval 'grep -o "Processada acao-[0-9]*" "$S/outA.log" | tail -2 | sort -c'
  ordem=$(grep -o 'Processada acao-[0-9]* ([^)]*)' "$S/outA.log" | tail -2 | sed 's/Processada //' | paste -sd ' ' -)
  registra nota "" "Ordem no líder: ${ordem/ acao/, depois acao}"
  manda A atacar
  ate 5 "O Goblin cai na rodada 2 e o grupo chega ao baú" \
    eval 'fase BAU && [ "$(campo rodada)" = 2 ] && [ "$(campo derrotados)" = 1 ] && [ "$(campo inimigo.hp)" = 0 ]'
  ate 3 "Os três terminais anunciam o baú" nos3 "Um baú apareceu"
  manda B defender
  ate 4 "Ação depois da morte do inimigo é descartada" tem B "descartada: fora do turno dos jogadores"
}

#versao antes de eu mexer...
#lock_do_bau() {
#  cena "Lock do baú"
#  local antes
#  juntos A abrir B abrir
#  ate 6 "Só um jogador abre o baú" \
#    eval '[ $(( $(conta A "Você abriu o baú") + $(conta B "Você abriu o baú") )) = 1 ]'
#  ate 3 "O outro vê que o baú já foi aberto" eval 'tem A "O baú já foi aberto por" || tem B "O baú já foi aberto por"'
#  if tem A "Você abriu o baú"; then DONO=Ana; antes=$ATK_A; else DONO=Bruno; antes=$ATK_B; fi
#  ate 3 "/state registra um único dono e a Espada: +10 de ataque" \
#    eval '[ -n "$(campo bau.dono)" ] && [ "$(pj $DONO ataque)" = $((antes + 10)) ]'
#  ate 3 "O prêmio é anunciado uma vez em cada terminal" \
#    eval '[ "$(conta A "abriu o baú e recebeu")" = 1 ] && [ "$(conta B "abriu o baú e recebeu")" = 1 ] && [ "$(conta C "abriu o baú e recebeu")" = 1 ]'
#  manda C abrir
#  ate 4 "O terceiro abrir encontra o baú já aberto" tem C "O baú já foi aberto por $DONO"
#  ate 3 "Andar 1 concluído nos três terminais" nos3 "Andar 1 concluído"
#}



lock_do_bau() {
  cena "Lock do baú"
  local antes hp_a hp_b hp_c sem_bau_a sem_bau_b
  hp_a=$(pj Ana hp); hp_b=$(pj Bruno hp); hp_c=$(pj Carla hp)
  sem_bau_a=$(conta A "Não há baú para abrir agora")
  sem_bau_b=$(conta B "Não há baú para abrir agora")
  juntos A abrir B abrir
  ate 6 "Só um jogador abre o baú" \
    eval '[ $(( $(conta A "Você abriu o baú") + $(conta B "Você abriu o baú") )) = 1 ]'
  ate 3 "O outro encontra o baú aberto ou o próximo andar" \
    eval 'tem A "O baú já foi aberto por" || tem B "O baú já foi aberto por" ||
          [ "$(conta A "Não há baú para abrir agora")" -gt "$sem_bau_a" ] ||
          [ "$(conta B "Não há baú para abrir agora")" -gt "$sem_bau_b" ]'
  if tem A "Você abriu o baú"; then DONO=Ana; antes=$ATK_A; else DONO=Bruno; antes=$ATK_B; fi
<<<<<<< HEAD
=======
  ate 3 "O vencedor fica com +10 de ataque" eval '[ "$(pj "$DONO" ataque)" = $((antes + 10)) ]'
>>>>>>> ee207a24c1389f4e7ae4c2d74e645d8be27c6ebe
  ate 3 "O prêmio é anunciado uma vez em cada terminal" \
    eval '[ "$(conta A "abriu o baú e recebeu")" = 1 ] && [ "$(conta B "abriu o baú e recebeu")" = 1 ] && [ "$(conta C "abriu o baú e recebeu")" = 1 ]'
  ate 3 "O vencedor recebe o bônus da Espada (+10 ATK)" \
    eval '[ "$(pj $DONO ataque)" = $((antes + 10)) ]'
  manda C abrir
<<<<<<< HEAD
  ate 4 "O terceiro abrir encontra o baú fora de hora" tem C "Não há baú para abrir agora"
}

#adicao minha
progressao_de_andar() {
  cena "Progressão de andar"
  ate 6 "O líder avança para o Andar 2 (Orc, HP 150) em PREPARACAO" \
    eval 'fase PREPARACAO && [ "$(campo andar)" = 2 ] && [ "$(campo inimigo.nome)" = Orc ] && [ "$(campo inimigo.hp)" = 150 ]'
  ate 3 "Barreira /ready/andar-2 criada e bônus preservados" \
    eval '[ "$(q ".prontos | has(\"andar-2\")")" = true ] && [ "$(campo derrotados)" = 1 ]'
  ate 3 "Os três terminais anunciam o Andar 2" nos3 "Andar 2: Orc (HP 150)"
=======
  ate 4 "O terceiro abrir não repete a coleta" \
    eval 'tem C "O baú já foi aberto por" || tem C "Não há baú para abrir agora"'
  ate 3 "Andar 1 concluído nos três terminais" nos3 "Andar 1 concluído"

  cena "Próximo desafio"
  ate 5 "Andar 2 em preparação com Orc de 150 HP, dano 17 e placar 1" \
    eval 'fase PREPARACAO && [ "$(campo andar)" = 2 ] && [ "$(campo rodada)" = 0 ] && [ "$(campo derrotados)" = 1 ] &&
          [ "$(campo inimigo.nome)" = Orc ] && [ "$(campo inimigo.hp)" = 150 ] && [ "$(campo inimigo.dano)" = 17 ]'
  ate 3 "Vida restante e bônus são preservados" \
    eval '[ "$(pj Ana hp)" = "$hp_a" ] && [ "$(pj Bruno hp)" = "$hp_b" ] && [ "$(pj Carla hp)" = "$hp_c" ] &&
          [ "$(pj "$DONO" ataque)" = $((antes + 10)) ]'
  ate 3 "A barreira do andar 2 começa vazia" eval '[ "$(q ".prontos[\"andar-2\"]")" = "[]" ]'
  manda B pronto; manda C pronto
  nunca 3 "O andar 2 espera a prontidão de Ana" eval 'fase TURNO_JOGADORES'
>>>>>>> ee207a24c1389f4e7ae4c2d74e645d8be27c6ebe
}

falha_do_lider() {
  cena "Falha do líder"
  derruba A
  registra nota "" "Esperando a sessão de Ana expirar no ZooKeeper"
  ate 30 "Bruno assume a liderança em B e C" eval 'tem B "[ELECTION] Líder: Bruno" && tem C "[ELECTION] Líder: Bruno"'
<<<<<<< HEAD
  ate 3 "O estado sobrevive à troca no Andar 2: PREPARACAO e derrotados=1" \
    eval 'fase PREPARACAO && [ "$(campo andar)" = 2 ] && [ "$(campo derrotados)" = 1 ]'
=======
  ate 3 "O sucessor libera a barreira do andar 2 após a saída de Ana" \
    eval 'fase TURNO_JOGADORES && [ "$(campo andar)" = 2 ] && [ "$(campo rodada)" = 1 ] &&
          [ "$(campo derrotados)" = 1 ] && [ "$(campo inimigo.hp)" = 150 ]'
>>>>>>> ee207a24c1389f4e7ae4c2d74e645d8be27c6ebe
}

#versão antes de mexer
#falha_do_lider() {
#  cena "Falha do líder"
#  local dono_id
#  dono_id=$(campo bau.dono)
#  derruba A
#  registra nota "" "Esperando a sessão de Ana expirar no ZooKeeper"
#  ate 30 "Bruno assume a liderança em B e C" eval 'tem B "[ELECTION] Líder: Bruno" && tem C "[ELECTION] Líder: Bruno"'
#  ate 3 "O estado sobrevive à troca: BAU, derrotados=1 e o mesmo dono do baú" \
#    eval 'fase BAU && [ "$(campo derrotados)" = 1 ] && [ "$(campo bau.dono)" = "$dono_id" ]'
#}

nova_partida() {
  cena "Nova partida"
  manda B sair; manda C sair
  ate 10 "O lobby esvazia" eval '[ "$(q ".jogadores | length")" = 0 ]'
  ate 3 "A partida anterior continua em /state" eval '[ "$(q ".estado != null")" = true ]'
  sobe A
  sleep 3
  manda A Ana
  ate 6 "Quem entra no lobby vazio apaga /state, /ready e /queue" \
    eval '[ "$(q "(.estado == null) and (.prontos | length) == 0 and (.fila | length) == 0 and (.jogadores | length) == 1")" = true ]'
}

falha_no_consumo() {
  cena "Preparação rápida"
  PASSO=0.7; lobby; prontos3; PASSO=1.2
  cena "Falha durante o consumo"
  registra comando B atacar
  echo atacar > "$S/inB"
  derruba A
  registra nota "" "A líder caiu logo depois do envio. Esperando a sessão expirar"
  ate 30 "Bruno assume a liderança" eval 'tem B "[ELECTION] Líder: Bruno" && tem C "[ELECTION] Líder: Bruno"'
  ate 5 "A ação de Bruno é aplicada uma única vez" \
    eval '[ "$(campo inimigo.hp)" = 45 ] && [ "$(conta C "Bruno causou")" = 1 ] && [ "$(q ".fila | length")" = 0 ]'
  manda C defender
  ate 6 "A rodada fecha sem esperar Ana" eval '[ "$(campo rodada)" = 2 ]'
  ate 3 "Ana, desconectada, não sofre dano" eval '[ "$(pj Ana hp)" = 120 ]'
}

falha_na_barreira() {
  cena "Preparação rápida"
  PASSO=0.7; lobby; PASSO=1.2
  cena "Falha na barreira"
  manda A pronto; manda B pronto
  derruba C
  nunca 2 "Logo após a queda, a barreira continua fechada" eval '! fase PREPARACAO'
  registra nota "" "Esperando a sessão de Carla expirar no ZooKeeper"
  ate 30 "Quando a sessão de Carla expira, a barreira é liberada" fase TURNO_JOGADORES
  ate 4 "Ana e Bruno recebem Todos prontos" eval 'tem A "[BARRIER] Todos prontos" && tem B "[BARRIER] Todos prontos"'
  manda A estado
  ate 3 "estado marca Carla como desconectada" tem A "desconectado"
}

fim_de_jogo() {
  cena "Preparação rápida"
  PASSO=0.7; lobby; prontos3
  cena "Todos defendem até o grupo cair"
  PASSO=0.3
  local rodada p
  for _ in $(seq 1 30); do
    fase TURNO_JOGADORES || break
    rodada=$(campo rodada)
    for p in A B C; do
      [ "$(pj "$(nome $p)" hp)" -gt 0 ] 2> /dev/null && manda $p defender
    done
    espera 6 eval '[ "$(campo rodada)" != '"$rodada"' ] || ! fase TURNO_JOGADORES'
  done
  PASSO=1.2
  ate 5 "O último personagem cai e /state passa a FIM" fase FIM
  ate 5 "Os três terminais mostram o mesmo placar final" nos3 "Fim de jogo. Inimigos derrotados: 0"
}

mkdir -p "$S"
: > "$R"
registra inicio "" "Teste funcional do DungeonSync"
registra nota "" "Compilando o jogo"
preparar_classpath || { registra fim "" "O jogo não compilou" nao; exit 1; }
cd "$RAIZ_JOGO" || exit 1

novo_jogo "Jogo 1 · Partida de ponta a ponta"
lobby_e_eleicao
lock_de_classe
barreira
controle_de_rodada
fila_fifo
lock_do_bau
#####################
#minha adicao
progressao_de_andar
######################
falha_do_lider
nova_partida
novo_jogo "Jogo 2 · Falha durante o consumo"
falha_no_consumo
novo_jogo "Jogo 3 · Falha na barreira"
falha_na_barreira
novo_jogo "Jogo 4 · Fim de jogo"
fim_de_jogo
encerra

registra fim "" "$OK verificações passaram, $FALHAS falharam" "$([ "$FALHAS" = 0 ] && echo sim || echo nao)"
[ "$FALHAS" = 0 ]
