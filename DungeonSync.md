# DungeonSync — RPG cooperativo distribuído

**Disciplina:** MCTA025 — Sistemas Distribuídos (UFABC)  
**Projeto:** Aplicação distribuída com Apache ZooKeeper  
**Documento:** Especificação do MVP e acompanhamento da implementação  
**Situação:** Lobby, escolha de classes, preparação com barreira, combate por turnos com fila, baú com lock e progressão de andares implementados em Java

## 1. Introdução

O DungeonSync é uma proposta de jogo multiplayer cooperativo de RPG por turnos, executado por meio de uma interface de linha de comando (CLI). Os jogadores exploram uma masmorra, enfrentando inimigos progressivamente mais fortes e disputando recursos exclusivos, como classes de personagens e tesouros.

Cada jogador executa uma instância independente da aplicação. Uma dessas instâncias é eleita dinamicamente para coordenar a partida, enquanto as demais interagem com o estado compartilhado e submetem ações. O Apache ZooKeeper fornece os mecanismos de coordenação entre os processos.

O projeto prioriza a demonstração dos quatro mecanismos exigidos nas aulas práticas 4 e 5 de Sistemas Distribuídos: **Barriers, Queues, Locks e Leader Election**. As mecânicas do RPG foram escolhidas para que cada mecanismo resolva um problema concreto, sem exigir um motor gráfico ou um sistema de combate em tempo real.

## 2. Objetivos

### 2.1. Objetivo geral

Desenvolver um RPG cooperativo distribuído por turnos, com coordenação de processos independentes, acesso concorrente a recursos compartilhados e substituição dinâmica do coordenador em caso de falha.

### 2.2. Objetivos específicos

- Utilizar barreiras para sincronizar os jogadores antes de cada combate.
- Utilizar filas distribuídas para ordenar e processar as ações dos jogadores.
- Utilizar locks distribuídos para proteger a seleção de classes e a coleta de tesouros.
- Eleger dinamicamente um processo responsável por coordenar a partida.
- Preservar o estado necessário para a continuidade da partida após a falha do líder.
- Demonstrar os mecanismos por meio de uma aplicação CLI simples e jogável.

## 3. Conceito do jogo

O jogo segue a estrutura de um RPG de sobrevivência por andares (*roguelike* simplificado). Um grupo de aventureiros enfrenta sucessivos inimigos até que todos os personagens sejam derrotados. Não há necessidade de uma campanha com final predeterminado: o objetivo é derrotar a maior quantidade possível de inimigos.

A experiência combina cooperação durante o combate e competição na escolha de classes e na obtenção de recompensas. Embora os jogadores tenham interesse em fortalecer seus próprios personagens, precisam colaborar para que o grupo sobreviva.

O MVP será planejado para três jogadores. Uma eventual ampliação para quatro jogadores dependerá da inclusão de uma quarta classe e do ajuste do balanceamento.

## 4. Fluxo da partida

1. Os jogadores iniciam suas instâncias sem argumentos, digitam o nome no terminal e entram no lobby único.
2. Os processos participam da eleição de líder.
3. Os jogadores disputam as classes disponíveis. Cada classe pode pertencer a apenas um jogador.
4. O primeiro inimigo é apresentado.
5. Todos os jogadores vivos e participantes da partida confirmam que estão prontos.
6. Inicia-se o turno dos jogadores. Cada participante vivo pode submeter uma ação, processada pelo líder por ordem de inserção na fila.
7. Se o inimigo sobreviver e todos os participantes elegíveis tiverem agido, inicia-se o turno do inimigo.
8. O líder executa o ataque do inimigo e verifica a condição de derrota. Se o grupo sobreviver, inicia-se outro turno dos jogadores.
9. Se o inimigo for derrotado, o combate termina imediatamente e um baú é disponibilizado.
10. Os jogadores sobreviventes disputam o tesouro. Apenas um deles pode recebê-lo.
11. Após a coleta do tesouro, o líder gera um inimigo mais forte e reinicia a fase de preparação.
12. O ciclo continua até que não haja mais jogadores vivos e participantes. O resultado é a quantidade de inimigos derrotados.

### 4.1. Diagrama de estados

```mermaid
flowchart TD
    A[Entrada na sala e eleição do líder] --> B[Seleção exclusiva de classes]
    B --> C[Preparação e barreira de prontidão]
    C --> D[Turno dos jogadores: fila de ações]
    D --> E{Inimigo derrotado?}
    E -- Sim --> F[Disputa pelo baú: lock]
    F --> G[Gerar próximo inimigo]
    G --> C
    E -- Não, todos agiram --> H[Turno do inimigo]
    H --> I{Grupo derrotado?}
    I -- Não --> D
    I -- Sim --> J[Game over e pontuação]
```

Enquanto ainda houver jogadores elegíveis sem ação processada, o jogo permanece no turno dos jogadores. A troca de líder pode ocorrer em qualquer fase, sem reiniciar a máquina de estados.

## 5. Regras do jogo

Os valores numéricos abaixo são sugestões iniciais para implementação e balanceamento, não resultados de testes.

### 5.1. Classes de personagens

Cada jogador escolhe uma classe exclusiva. A primeira seleção efetivada com sucesso tem prioridade; não se utilizam os relógios físicos das máquinas para desempatar solicitações concorrentes.

| Classe | HP inicial/máximo | Ataque | Característica |
|---|---:|---:|---|
| Guerreiro | 120 | 25 | Maior resistência |
| Mago | 80 | 35 | Maior poder ofensivo |
| Clérigo | 100 | 15 | Pode curar um aliado ou a si mesmo |

A classe fica fixa durante a partida. Um jogador não pode possuir duas classes nem escolher uma classe já reservada. No lobby, a reserva é liberada quando a sessão do jogador termina ou expira.

### 5.2. Preparação para o combate

Antes de enfrentar cada inimigo, os jogadores elegíveis devem executar o comando `pronto`. A partida não avança para o combate enquanto algum participante esperado ainda não tiver confirmado sua prontidão.

A confirmação é específica do andar atual e deve ser reiniciada para o próximo inimigo. Não é necessário executar `pronto` novamente a cada rodada interna de um mesmo combate.

### 5.3. Turno dos jogadores

Cada jogador vivo e conectado pode executar uma única ação por rodada. Não há uma ordem fixa entre os personagens: a ordem de processamento corresponde à sequência de inserção das ações no ZooKeeper (FIFO).

| Ação | Disponibilidade | Efeito |
|---|---|---|
| Atacar | Todas as classes | Reduz o HP do inimigo pelo valor do ataque do personagem |
| Defender | Todas as classes | Reduz pela metade o dano recebido no próximo ataque do inimigo |
| Curar | Clérigo | Recupera até 30 HP de um personagem vivo, limitado ao HP máximo |

O líder valida e processa as ações uma de cada vez. Cada ação contém o identificador do jogador, do andar, da rodada e do comando. Ações duplicadas, inválidas ou pertencentes a outra rodada não devem alterar o estado do jogo.

Se o inimigo morrer, as ações restantes daquela rodada são descartadas sem efeito. O inimigo não contra-ataca após ser derrotado.

### 5.4. Turno do inimigo

O inimigo realiza um ataque coletivo contra todos os jogadores vivos e participantes. O valor base do dano é o mesmo para todos, sendo reduzido pela metade para os personagens que escolheram defender (arredondamento para cima).

A defesa é consumida nesse ataque e não é acumulada entre rodadas. O HP nunca fica abaixo de zero. Personagens com HP igual a zero são eliminados do combate e passam à condição de espectadores.

A execução do ataque e a transição de rodada são responsabilidades automáticas do processo líder, não uma ação manual do jogador que possui a liderança.

### 5.5. Baú de tesouros

Ao derrotar um inimigo, o grupo encontra um baú com uma única recompensa. Os jogadores vivos podem tentar abri-lo diretamente, disputando um lock distribuído.

| Recompensa | Efeito imediato |
|---|---|
| Espada encantada | Aumenta permanentemente o ataque em 10 |
| Poção de vida | Recupera até 50 HP |
| Armadura encantada | Aumenta o HP máximo e o HP atual em 20 |

O tesouro é aplicado imediatamente ao personagem que o coletar, sem necessidade de inventário. O líder determina o conteúdo do baú ao criá-lo; para simplificar, pode alternar as recompensas em uma sequência fixa.

O primeiro jogador que adquirir o lock e concluir a coleta recebe o prêmio. Após a coleta registrada no estado compartilhado, o líder atualiza o estado para o próximo andar e cria sua barreira vazia na mesma transação. Os demais encontram o baú já aberto ou o próximo andar em preparação.

### 5.6. Progressão da dificuldade

Para evitar a implementação de comportamentos diferentes para cada monstro, todos os inimigos utilizam a mesma lógica de combate. Seus atributos crescem de acordo com o andar `n`, começando em 1:

```text
HP_inimigo(1)   = 80
HP_inimigo(n)   = 150 + 50 * (n - 2), para n >= 2
Dano_inimigo(n) =  12 +  5 * (n - 1)
```

| Andar | Inimigo (nome ilustrativo) | HP | Dano base por jogador |
|---:|---|---:|---:|
| 1 | Goblin | 80 | 12 |
| 2 | Orc | 150 | 17 |
| 3 | Esqueleto | 200 | 22 |
| 4 | Troll | 250 | 27 |
| 5 | Dragão | 300 | 32 |

O HP restante e os bônus dos personagens são preservados entre os andares. Não há recuperação automática de vida. A dificuldade tende a crescer até que o grupo seja derrotado.

### 5.7. Fim da partida

A partida termina quando todos os personagens participantes estiverem mortos ou não restar nenhum participante ativo. A pontuação coletiva corresponde ao número de inimigos derrotados. Não haverá ranking individual no MVP.

## 6. Aplicação dos conceitos de Sistemas Distribuídos

| Conceito | Problema resolvido | Mecânica |
|---|---|---|
| Barriers | Sincronização de processos | Confirmação de prontidão antes de cada combate |
| Queues | Ordenação e distribuição de trabalho | Fila de ações dos jogadores |
| Locks | Exclusão mútua | Escolha de classes e coleta de tesouros |
| Leader Election | Escolha dinâmica de coordenador | Eleição e substituição do responsável pelo motor da partida |

### 6.1. Barriers — sincronização dos jogadores

Cada jogador elegível registra sua prontidão no ZooKeeper. Os processos aguardam a confirmação de todos os participantes esperados para aquele combate. Quando a condição é atendida, o líder efetiva a transição para o turno dos jogadores.

A barreira pode ser implementada por meio de znodes associados aos jogadores e ao andar atual, utilizando *watches* para detectar mudanças. O conjunto esperado exclui personagens mortos e participantes cuja sessão expirou. A liberação deve ser registrada no estado compartilhado para evitar que processos avancem independentemente.

**Demonstração:** dois de três jogadores confirmam prontidão. O combate permanece bloqueado. Após a confirmação do terceiro, a batalha começa.

### 6.2. Queues — ordenação das ações

Todos os jogadores, inclusive o líder, atuam como produtores de comandos. O processo líder é o único consumidor autorizado da fila de combate.

Uma implementação possível utiliza znodes persistentes e sequenciais para representar comandos. O menor sufixo sequencial pendente é consumido primeiro. A ordem é definida pelo ZooKeeper, não pelo horário local dos jogadores. A persistência permite que comandos ainda não processados sobrevivam à saída do produtor ou à falha do líder, sujeitos à validação de elegibilidade.

Exemplo:

```text
/queue/action-0000000001  -> Mago: atacar
/queue/action-0000000002  -> Clérigo: curar Guerreiro
/queue/action-0000000003  -> Guerreiro: defender
```

A fila desacopla a submissão de ações da sua execução e estabelece uma ordem de processamento. A exclusividade do consumidor e o controle de liderança são necessários para que as ações não sejam executadas simultaneamente por coordenadores diferentes.

**Demonstração:** dois jogadores enviam ações quase simultaneamente. Ambas aparecem na fila e são executadas na ordem dos seus sufixos sequenciais.

### 6.3. Locks — exclusão mútua

Os locks protegem dois recursos compartilhados:

- **Seleção de classes:** impede que dois jogadores obtenham a mesma classe e que um jogador reserve mais de uma classe.
- **Baú:** impede que dois jogadores recebam a mesma recompensa.

Para simplificar, pode ser usado um lock global para seleção de classes e outro para o baú. Cada jogador adquire o lock diretamente pelo ZooKeeper, lê novamente o estado do recurso, verifica a disponibilidade, realiza a atualização e libera o lock.

Uma receita possível utiliza znodes efêmeros e sequenciais sob o caminho do lock. O processo com o menor sufixo adquire a exclusividade, enquanto os demais aguardam a remoção do seu predecessor. O encerramento ou a expiração da sessão remove seus znodes efêmeros.

A abertura do baú não passa pela fila de combate. Isso preserva uma situação real de concorrência entre os próprios jogadores, tornando o lock necessário.

**Demonstração:** dois jogadores disputam a mesma classe ou o mesmo baú. Apenas um obtém o recurso, e o outro identifica que ele já foi utilizado.

### 6.4. Leader Election — coordenação da partida

Cada instância do programa é candidata a coordenar a partida. O líder continua tendo as mesmas possibilidades de jogo que os demais participantes; a liderança pertence ao processo, e não às habilidades do personagem.

O líder atua como um *Game Master* automatizado e é responsável por:

- Inicializar o estado da partida e os inimigos.
- Verificar a liberação da barreira e iniciar os combates.
- Consumir e validar os comandos da fila.
- Atualizar o estado resultante das ações de combate.
- Executar os ataques dos inimigos e controlar os turnos.
- Disponibilizar baús, gerar novos andares e determinar o fim da partida.

Cada instância cria um znode efêmero e sequencial. O mesmo registro indica presença e candidatura. O processo com o menor sufixo ativo é o líder. Os clientes observam a lista de jogadores e reavaliam a liderança quando ela muda.

Se o processo líder falhar, após a expiração da sessão no ZooKeeper outro participante elegível assume a coordenação e recupera o estado persistido. Se apenas o personagem do líder morrer, o processo pode continuar coordenando a partida como espectador.

A eleição da aplicação é distinta da eleição interna de servidores do próprio ZooKeeper. Todos os processos da aplicação podem participar da primeira, independentemente de qual servidor ZooKeeper exerce liderança no ensemble.

**Demonstração:** encerrar o processo líder durante uma partida e verificar que um novo coordenador é eleito, sem reinicializar o estado dos personagens e do inimigo.

## 7. Arquitetura proposta

Cada jogador executa o mesmo programa, composto pela interface CLI, lógica de jogo e funções de coordenação. Não há um servidor de jogo permanentemente designado. Apenas o nó eleito executa a rotina do coordenador. Todos os nós são clientes do ZooKeeper, mesmo quando assumem o papel lógico de servidor da partida.

```mermaid
flowchart TD
    P1[Jogador A: CLI + motor de jogo - líder]
    P2[Jogador B: CLI + motor de jogo]
    P3[Jogador C: CLI + motor de jogo]
    Z[Apache ZooKeeper: estado e coordenação]
    P1 <-->|Estado, fila, eleição, locks e barreira| Z
    P2 <-->|Estado, ações, eleição, locks e barreira| Z
    P3 <-->|Estado, ações, eleição, locks e barreira| Z
```

O fluxo de coordenação ocorre pelo ZooKeeper, sem necessidade de uma API REST, comunicação direta por sockets entre jogadores ou banco de dados adicional. O volume de dados de uma partida CLI é pequeno, permitindo persistir o estado de jogo no ZooKeeper para fins didáticos.

Uma instância ZooKeeper pode ser utilizada no desenvolvimento inicial. Um ensemble de três servidores é uma extensão de infraestrutura recomendável para demonstrar tolerância à falha do próprio serviço de coordenação. Sem ensemble, a falha do servidor ZooKeeper interrompe a partida; a eleição da aplicação não resolve essa limitação.

### 7.1. Organização dos znodes

O MVP tem uma única sala. O lobby usa `/dungeonsync/players` para a presença e a eleição, `/dungeonsync/classes` para as reservas e `/dungeonsync/locks/classes` para a disputa pelas classes. O líder cria `/dungeonsync/state` e `/dungeonsync/ready/andar-1` quando as três classes estão reservadas. A cada avanço, cria `/dungeonsync/ready/andar-N` para o novo andar.

```text
/dungeonsync
├── /players                # Um znode efêmero e sequencial por jogador
├── /classes                # Um znode efêmero por classe reservada, com o ID do jogador
├── /state                  # Estado persistente da partida
├── /ready                  # Confirmações por andar e jogador
├── /queue                  # Comandos persistentes e sequenciais
└── /locks
    ├── /classes            # Exclusão mútua na seleção
    └── /chest              # Exclusão mútua na coleta
```

O znode `state` guarda, no formato `java.util.Properties` em UTF-8, a fase, o andar, a rodada, a pontuação, os atributos dos personagens, o estado do inimigo, as ações já executadas na rodada, os dados do baú (inclusive seu proprietário, se coletado) e os últimos 50 eventos da partida. O formato é legível com `get /dungeonsync/state` no `zkCli` e não exige biblioteca JSON.

Os znodes de presença são separados dos dados persistentes dos personagens: a expiração de uma sessão deve remover a presença, não apagar arbitrariamente o histórico e os atributos do jogo.

### 7.2. Consistência e recuperação após falhas

Como o líder e os jogadores podem atualizar o mesmo znode de estado em fases distintas, as escritas devem utilizar a versão do znode para detectar conflitos. Em caso de conflito, é necessário reler o estado e revalidar a operação antes de tentar novamente.

Para evitar perda ou execução duplicada de comandos durante uma troca de líder, a atualização de estado e a remoção do comando da fila devem ocorrer em uma única transação ZooKeeper (`multi`). Ações devem ser identificáveis e o estado deve registrar quais jogadores já agiram naquela rodada.

A autoridade do líder precisa ser validada nas operações que alteram o estado: suspender a coordenação em caso de perda de conexão ou sessão e usar uma verificação do znode de candidatura único do líder na mesma transação que modifica o estado. Isso reduz o risco de um antigo líder continuar efetuando escritas após perder a liderança. Para o turno do inimigo, a transição de fase e a aplicação do dano também devem ser atômicas e condicionadas à versão do estado.

Para a coleta do baú, verificar a posse do lock (seu znode de solicitação) e a versão do estado na transação que atribui o prêmio. O registro de propriedade do tesouro e os atributos do jogador devem mudar juntos. A seleção de classes segue o mesmo princípio.

No MVP, sugere-se que uma sessão expirada durante a partida elimine o participante ativo daquela execução, sem reconexão ao jogo em andamento. Sua ação pendente pode ser descartada pelo líder se ainda não tiver sido processada. O conjunto esperado nas barreiras e nos turnos deve ser recalculado, impedindo que a partida aguarde indefinidamente um processo ausente. Uma desconexão temporária não equivale imediatamente à expiração da sessão.

## 8. Interface de linha de comando

A CLI atual pergunta `Seu nome?` ao iniciar. No lobby, o comando `estado` exibe os jogadores presentes, o líder e as classes disponíveis ou reservadas. `escolher <classe>` tenta reservar Guerreiro, Mago ou Clérigo. `sair` encerra a sessão. Uma mudança de liderança é anunciada automaticamente no terminal.

Quando a terceira classe é reservada, o líder cria a partida e as classes ficam travadas. Na preparação, `pronto` confirma a prontidão do jogador para o combate do andar atual. No turno dos jogadores, `atacar`, `defender` e `curar <guerreiro|mago|clérigo>` colocam uma ação na fila. O líder valida e aplica cada ação, e o resultado chega a todos os terminais. Depois da morte do inimigo, `abrir` disputa o baú. A partir do início da partida, `estado` mostra o andar, a rodada, a fase, o coordenador, o inimigo e os personagens, marcando quem está morto ou desconectado. Na preparação, mostra também quem já confirmou e quem ainda falta. No combate, mostra quem já agiu e quantas ações estão na fila. Na fase de recompensa, mostra o prêmio do baú e quem o abriu. Os eventos da partida aparecem automaticamente em todos os terminais.

### Interface prevista para o combate

Exemplo de saída planejada:

```text
==================================================
                 DUNGEONSYNC
==================================================
Andar: 2 | Rodada: 1
Coordenador: Arthur (Guerreiro)
Fase: TURNO DOS JOGADORES

INIMIGO: Orc               HP: 150/150

Arthur  [Guerreiro]        HP: 108/120   ATK: 25
Merlin  [Mago]             HP:  68/80    ATK: 35
Robin   [Clerigo]          HP: 100/100   ATK: 15

Fila de acoes: 0 comandos pendentes

[1] Atacar
[2] Defender
[3] Curar (somente Clerigo)
[4] Consultar estado

> 1
[QUEUE] Acao enviada para processamento.
[GAME] Arthur causou 25 de dano ao Orc.
==================================================
```

Os comandos disponíveis dependem da fase da partida. Durante a preparação, o jogador pode confirmar prontidão; durante o combate, enviar ações; e na fase de recompensa, disputar o baú. O processo líder deve continuar executando suas funções em segundo plano, sem ficar bloqueado aguardando a entrada da CLI.

Para facilitar a apresentação acadêmica, a CLI pode incluir mensagens com os prefixos `[BARRIER]`, `[QUEUE]`, `[LOCK]`, `[ELECTION]` e `[GAME]`.

## 9. Escopo de implementação (MVP)

O jogo será implementado em Java. O ambiente de desenvolvimento usa JDK 25, Maven e ZooKeeper 3.9.7.

O [README](README.md) reúne os comandos para iniciar o ZooKeeper, compilar e demonstrar o lobby em três terminais.

### 9.1. Funcionalidades previstas

- [x] Entrada de três jogadores em uma sala.
- [x] Registro de presença e eleição automática de líder, incluindo a substituição do líder no lobby.
- [x] Seleção exclusiva de três classes.
- [x] Estado de jogo compartilhado e visualização pela CLI.
- [x] Barreira de prontidão por combate.
- [x] Fila distribuída de ações com uma ação por jogador a cada rodada.
- [x] Turno dos jogadores e turno coletivo do inimigo.
- [x] Disputa de baú protegido por lock.
- [ ] Progressão de dificuldade e pontuação final.
- [ ] Substituição do líder e recuperação de estado após falha de processo.

### 9.2. Fora do escopo inicial

Interface gráfica, mapas, movimentação, combate em tempo real, PvP, inventário, mana, experiência, revives, inteligência artificial complexa, autenticação, proteção contra jogadores maliciosos, entrada tardia e reconexão de sessões expiradas. Assume-se que os participantes executam o mesmo programa e respeitam seu protocolo.

### 9.3. Ordem sugerida de desenvolvimento

| Etapa | Entrega |
|---:|---|
| 1 | Lobby único com CLI, presença, eleição de líder e seleção exclusiva de classes. Implementado. |
| 2 | Primeiro combate com as classes escolhidas, estado compartilhado, barreira de prontidão e fila de ações. |
| 3 | Partida completa com defesa, cura, baú, progressão e pontuação. |
| 4 | Validação dos quatro mecanismos e preparação da demonstração. |

## 10. Plano de validação e demonstração

Uma execução do lobby com três processos confirmou um registro por jogador e a eleição automática de um sucessor após a expiração da sessão do líder. Também foram observados a sucessão após o comando `sair`, o uso de nomes com espaços e a aceitação de apelidos repetidos. Os ajustes posteriores da eleição compilaram. Em 2026-12-09, o cenário completo foi repetido com três clientes e ZooKeeper 3.10.0: após o `kill -9` do processo de Ana, Bruno e Carla viram `[ELECTION] Líder: Bruno` em cerca de 14 segundos.

Na validação da escolha de classe com três instâncias e ZooKeeper 3.9.7, dois jogadores disputaram Mago e só um conseguiu reservá-lo. A CLI recusou uma segunda classe para o mesmo jogador, os três terminais mostraram as mesmas reservas e Mago voltou a ficar livre tanto após `sair` quanto após a expiração de uma sessão.

Na mesma execução, observou-se o início da partida. Depois da terceira reserva de classe, os três terminais mostraram `[GAME] Partida iniciada! Andar 1: Goblin (HP 100). Digite pronto.`, inclusive os dois que não eram líderes. O `get /dungeonsync/state` mostrou `fase=PREPARACAO` e os três personagens com os atributos da classe, e `ls /dungeonsync/ready` mostrou `andar-1`. Um `escolher` depois do início foi recusado com "A partida já começou". Depois de `sair` nos três terminais, o próximo jogador a entrar apagou `/dungeonsync/state`.

A barreira de prontidão também foi observada. Com Ana e Bruno prontos, o estado continuou em `fase=PREPARACAO`, nenhum terminal mostrou a liberação e `estado` exibiu `Prontos: Ana, Bruno | Aguardando: Carla`. Quando Carla confirmou, os três terminais mostraram `[BARRIER] Todos prontos. Rodada 1: escolham suas ações.` e o estado passou a `fase=TURNO_JOGADORES` com `rodada=1`. Em outra partida, Ana e Bruno confirmaram e o processo de Carla recebeu `kill -9`. A barreira foi liberada cerca de 7 segundos depois, quando a sessão expirou, e `estado` passou a marcar Carla como desconectada. Um segundo `pronto` respondeu "Você já está pronto", e `pronto` antes da partida respondeu que ainda não há partida.

No combate, também foram observados a fila e o controle de rodada:

- **Controle de rodada.** Na rodada 1, Ana enviou `atacar` duas vezes, Bruno `defender` e Carla `curar mago`. A segunda ação de Ana foi descartada ("já agiu nesta rodada"), e o Goblin ficou com 75/100. A cura de Bruno ficou limitada a 80/80. No turno do inimigo, Ana caiu para 108/120, Bruno para 74/80 (defendendo, recebeu 6) e Carla para 88/100.
- **Fila.** Na rodada 2, Bruno e Carla enviaram `atacar` ao mesmo tempo. O líder processou `acao-0000000004` (Carla) e depois `acao-0000000005` (Bruno), e os três terminais mostraram os resultados nessa ordem. O ataque de Ana levou o Goblin a 0: o estado passou a `fase=BAU` com `derrotados=1`, sem ataque do inimigo. A ação seguinte de Bruno foi descartada ("fora do turno dos jogadores").
- **Troca de líder.** Este foi um teste curto, não a validação formal de "Falha durante consumo". Em outra partida, Bruno enviou `atacar` e o processo de Ana, a líder, recebeu `kill -9` antes de consumir a ação. Cerca de 14 segundos depois, Bruno assumiu a liderança e processou a ação uma única vez. Ana, ausente, não foi atacada, e a rodada terminou quando Carla agiu.
- **Lock do baú.** Com o estado em `fase=BAU` e uma Espada encantada no baú, Ana e Bruno enviaram `abrir` ao mesmo tempo. Só Bruno viu "Você abriu o baú", e Ana viu "O baú já foi aberto por Bruno". O evento com o prêmio apareceu uma única vez em cada terminal. O estado registrou um único `bau.dono`, e o ataque de Bruno passou de 35 para 45. O `abrir` seguinte de Carla encontrou o baú vazio, e um `abrir` fora dessa fase respondeu que não havia baú. A mesma execução percorreu a partida de ponta a ponta (lobby, prontidão, combate e baú) e repetiu a disputa de classe e a sucessão do líder.

O teste funcional automatizado (`teste-ao-vivo/`, descrito no README) repete esses cenários com três processos reais e confere o estado no ZooKeeper e a saída de cada terminal. Em 2026-12-09, com ZooKeeper 3.10.0, ele percorreu os dez cenários da tabela abaixo em quatro partidas e passou nas 48 verificações em cerca de 2 min 30 s. A partida de fim de jogo terminou em `fase=FIM` depois de cerca de 20 rodadas com os três defendendo, e os três terminais mostraram o mesmo placar.

Os cenários a seguir cobrem a validação do MVP completo.

Após implementar a progressão, o roteiro `./teste-ao-vivo/rodar.sh --sem-navegador` passou nas 52 verificações em 2 min 17 s. A execução usou uma cópia temporária, ZooKeeper 3.9.7 em porta separada e os JARs locais. O Orc surgiu com 150 HP e 17 de dano, os personagens mantiveram HP e bônus, e o novo líder liberou a barreira do segundo andar depois que a sessão do líder anterior expirou.

Após o ajuste para 80 HP no Goblin, as duas primeiras partidas do mesmo roteiro passaram nas 43 verificações em uma instância separada do ZooKeeper 3.9.7. O Goblin caiu na segunda rodada, o Orc manteve 150 HP e 17 de dano, e a ação pendente durante a troca de líder foi aplicada uma única vez.

| Teste | Procedimento | Resultado esperado |
|---|---|---|
| Eleição inicial | Iniciar três instâncias | Apenas uma coordena a partida |
| Lock de classe | Dois jogadores escolhem a mesma classe | Somente um recebe a classe |
| Barreira | Dois jogadores confirmam e o terceiro aguarda | O combate só inicia após a última confirmação |
| Queue | Dois jogadores enviam comandos concorrentemente | Comandos processados sequencialmente, em ordem FIFO |
| Controle de rodada | Um jogador tenta agir duas vezes | Segunda ação não altera o estado |
| Lock do baú | Dois jogadores tentam abrir o mesmo baú | Uma única recompensa atribuída |
| Próximo desafio | Coletar o prêmio e confirmar prontidão no andar seguinte | Inimigo mais forte, atributos preservados e nova barreira |
| Falha do líder | Encerrar o coordenador durante a partida | Novo líder assume após detecção da falha e retoma o estado |
| Falha durante consumo | Interromper o líder próximo à atualização de uma ação | Ação não é perdida nem aplicada duas vezes |
| Falha na barreira | Encerrar um participante ainda não pronto | Após expiração da sessão, a barreira é reavaliada |
| Fim de jogo | Avançar até a derrota do grupo | Pontuação final consistente entre as instâncias |

A apresentação deve priorizar a demonstração dos quatro mecanismos, em vez de uma partida longa. Para isso, pode-se usar uma configuração de teste com inimigos de menor HP, mantendo as mesmas regras e protocolos.

## 11. Conclusão

O DungeonSync propõe um jogo de implementação deliberadamente simples em que os quatro mecanismos de coordenação distribuída surgem de necessidades reais da aplicação. As barreiras definem quando o grupo pode avançar, as filas ordenam as ações, os locks protegem recursos exclusivos e a eleição de líder determina qual processo coordena o mundo compartilhado.

O projeto permite estudar tanto o funcionamento normal de uma aplicação distribuída quanto condições de corrida, falhas de processos e recuperação de estado. A combinação de combate cooperativo, classes exclusivas e recompensas disputadas oferece uma identidade ao jogo sem ampliar excessivamente o escopo de desenvolvimento.

## 12. Referências e pendências do relatório acadêmico

- PAVANI, Gustavo Sousa. *MCTA025 — Sistemas Distribuídos, Aula Prática 3*. UFABC, 3Q2026. Znodes, sufixos sequenciais e watches.
- PAVANI, Gustavo Sousa. *MCTA025 — Sistemas Distribuídos, Aula Prática 4*. UFABC, 3Q2026. Barriers, queues, locks e requisitos do projeto final.
- PAVANI, Gustavo Sousa. *MCTA025 — Sistemas Distribuídos, Aula Prática 5*. UFABC, 3Q2026. Eleição de coordenador e ensemble ZooKeeper.
- PAVANI, Gustavo Sousa. *MCTA025 — Sistemas Distribuídos, Aula 10*. UFABC, 3Q2026. Exclusão mútua e algoritmos de eleição.

Conforme o roteiro das aulas práticas 4 e 5, o relatório final deverá incluir instruções de execução, capturas de tela do funcionamento, resultados de testes e respostas dos roteiros das aulas práticas 3, 4 e 5, incluindo as respectivas saídas. Os valores de combate ainda devem ser confirmados pelo grupo.
