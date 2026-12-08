# DungeonSync

## Escopo do projeto

- RPG cooperativo por turnos para a disciplina MCTA025 — Sistemas Distribuídos (UFABC). O MVP prevê três jogadores em uma sala, via CLI, com estado compartilhado no Apache ZooKeeper.
- Implemente o jogo em Java. O ambiente local usa JDK 25, Maven e ZooKeeper 3.9.7.
- Consulte [DungeonSync.md](DungeonSync.md) para as regras do jogo, a arquitetura proposta e os cenários de demonstração. Valores de balanceamento e detalhes de infraestrutura ainda estão em aberto.
- Mantenha as alterações dentro do escopo solicitado. O MVP exclui interface gráfica, autenticação, entrada tardia e reconexão após expiração de sessão.

## Organização do diretório

- Os roteiros e os ZIPs originais da disciplina ficam em `aulas/pratica-01/` a `aulas/pratica-05/`.
- As ferramentas instaladas, os dados do ZooKeeper e os exemplos compilados ficam em `.tools/`. Arquivos locais alheios ao projeto ficam em `.local/`. Ambos os diretórios são ignorados pelo Git.

## Coordenação e consistência

- Use uma barreira de prontidão por andar. Considere os participantes vivos com sessão válida e reavalie a barreira se uma sessão expirar.
- Use uma fila FIFO para as ações de combate. O líder consome a fila e valida jogador, andar, rodada e o limite de uma ação por jogador por rodada. Ao derrotar o inimigo, encerre o combate e descarte as ações restantes da rodada.
- Use locks distribuídos para reserva de classe e coleta de baú. Releia a fase e a disponibilidade do recurso depois de adquirir o lock. A coleta ocorre diretamente entre os clientes e deve registrar o prêmio e seus efeitos na mesma transação.
- Preserve o estado da partida ao trocar de coordenador. A morte do personagem do líder permite que seu processo continue coordenando. Suspenda a coordenação ao perder a conexão e revalide a liderança antes de retomá-la.
- Use a versão do estado nas escritas concorrentes e revalide a operação após conflito. Ao processar uma ação, grave seus efeitos e remova o comando da fila na mesma transação ZooKeeper (`multi`). Valide a autoridade do líder nas transações que dependem desse papel.

## Verificação e documentação

- Use o [README](README.md) como referência para iniciar o ZooKeeper e rodar a demonstração local. Atualize-o quando os comandos mudarem.
- Ao alterar regras ou coordenação, valide os cenários afetados. O plano de demonstração em [DungeonSync.md](DungeonSync.md#10-plano-de-validação-e-demonstração) cobre eleição, fila FIFO, exclusividade, barreiras e recuperação de falhas.
- Registre os comandos de execução e os resultados efetivamente verificados à medida que a implementação avançar. Diferencie comportamento previsto de comportamento observado em testes.
