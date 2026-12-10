# DungeonSync

RPG cooperativo por turnos no terminal para a disciplina de Sistemas Distribuídos da UFABC. No lobby, você pode ver os jogadores conectados, acompanhar a eleição de líder e escolher uma classe. Com as três classes escolhidas, a partida começa. As regras do jogo estão na [proposta](DungeonSync.md).

## 1. Preparar o ambiente

1. Instale o **JDK 25** para seu sistema. Abra um novo terminal e rode `java -version`. A versão exibida deve começar com `25`. [Baixar o JDK 25](https://adoptium.net/temurin/releases/?version=25)
2. Baixe e extraia o arquivo `apache-zookeeper-3.9.7-bin.tar.gz`. [Baixar o ZooKeeper 3.9.7](https://release-catalog.apache.org/zookeeper/3.9.7/index.html)
3. Clone o repositório ou extraia uma cópia do projeto. A primeira compilação precisa de internet para o Maven Wrapper baixar o Maven e as dependências.

**No Windows**, se estiver usando o instalador `.msi` do Temurin, mantenha a opção de adicionar o Java ao `PATH` e marque também a opção de definir `JAVA_HOME`. A primeira permite digitar `java` no terminal. A segunda informa ao ZooKeeper em que pasta o Java foi instalado. Se já instalou o Temurin, você pode reabrir o instalador e adicionar essas opções. [Guia do instalador para Windows](https://adoptium.net/installation/windows)

### Ambiente local deste repositório (Linux)

As ferramentas locais ficam em `.tools/`, ignorado pelo Git. Neste clone, carregue a configuração antes de compilar ou iniciar o jogo:

```bash
source scripts/ambiente-local.sh
```

O script seleciona o JDK 25 e o Maven locais quando estão disponíveis e guarda as dependências em `.tools/maven-repository`.

Com o ambiente carregado, compile com `mvn compile` e inicie o ZooKeeper local em um terminal:

```bash
"$DUNGEONSYNC_ROOT/.tools/apache-zookeeper-3.9.7-bin/bin/zkServer.sh" start-foreground "$DUNGEONSYNC_ROOT/.tools/zk-local/zoo.cfg"
```

Deixe esse terminal aberto. Inicie cada jogador em três outros terminais com `./scripts/jogador-local.sh`; digite um nome diferente em cada terminal. Para parar o servidor, pressione `Ctrl+C` no terminal do ZooKeeper.

## 2. Ligar o ZooKeeper

Na pasta em que você extraiu o ZooKeeper, copie `conf/zoo_sample.cfg` para `conf/zoo.cfg`. No arquivo novo, ajuste as linhas abaixo. Para `dataDir`, use um caminho absoluto em que você possa gravar. No Windows, pode usar barras normais, como em `C:/Users/SeuNome/zookeeper-data`. Neste clone Linux, `.tools/zk-local/zoo.cfg` já aponta para um diretório de dados local.

```properties
tickTime=2000
dataDir=/caminho/para/zookeeper-data
clientPort=2181
clientPortAddress=127.0.0.1
admin.enableServer=false
```

No mesmo terminal, a partir da pasta do ZooKeeper, inicie o servidor conforme o seu sistema.

| Sistema | Comando |
| --- | --- |
| Linux ou macOS | `./bin/zkServer.sh start-foreground` |
| Windows | `.\bin\zkServer.cmd` |

Deixe esse terminal aberto. O jogo usa o ZooKeeper em `127.0.0.1:2181`.

## 3. Compilar e abrir três jogadores

Abra um terminal na pasta do **DungeonSync**, onde ficam `pom.xml` e `mvnw`, e compile uma vez. Depois, abra três terminais nessa mesma pasta e execute o comando de jogador em cada um.

| Sistema | Compilar | Abrir um jogador |
| --- | --- | --- |
| Linux ou macOS | `./mvnw compile` | `./mvnw -q exec:java` |
| Windows | `.\mvnw.cmd compile` | `.\mvnw.cmd -q exec:java` |

Quando aparecer `Seu nome?`, digite um nome diferente em cada terminal para facilitar a demonstração.

## 4. Testar a escolha de classe

1. Digite `estado` para ver quais classes estão livres. Use `escolher guerreiro`, `escolher mago` ou `escolher clérigo` para reservar uma.
2. Para testar a disputa, envie `escolher mago` quase ao mesmo tempo em dois terminais. Um jogador recebe Mago e o outro pode escolher uma classe livre.
3. Tente escolher uma segunda classe no terminal de quem já fez sua escolha. O jogo recusa a tentativa. Use `estado` para conferir as reservas nos três terminais.
4. Quando um jogador sai do lobby antes do início da partida, sua classe volta a ficar disponível assim que a sessão termina. Depois que a partida começa, as classes ficam travadas.

## 5. Testar a eleição de líder

1. Entre com Ana, Bruno e Carla, nessa ordem. Aguarde a confirmação de entrada antes de iniciar o próximo jogador.
2. Digite `estado` nos três terminais. Todos devem ver Ana como líder.
3. Pressione `Ctrl+C` no terminal de Ana. Após a sessão dela expirar, os outros jogadores devem ver Bruno assumir automaticamente.
4. Digite `sair` nos terminais restantes. Para desligar o ZooKeeper, use `Ctrl+C` no terminal do servidor.

## 6. Iniciar a partida

1. Abra três jogadores (seção 3) e escolha uma classe diferente em cada terminal.
2. Quando a terceira classe é reservada, o líder cria a partida. Os três terminais mostram `[GAME] Partida iniciada! Andar 1: Goblin (HP 80). Digite pronto.`
3. Digite `estado` para ver o andar, a rodada, a fase, o coordenador, o inimigo e os personagens com HP e ataque.

Os eventos da partida aparecem sozinhos em todos os terminais. Para inspecionar o estado guardado no ZooKeeper, rode `get /dungeonsync/state` no cliente do ZooKeeper: `./bin/zkCli.sh -server 127.0.0.1:2181` no pacote da Apache, ou `zkCli -server 127.0.0.1:2181` no Homebrew.

**Nova partida.** Quando o lobby fica vazio, o próximo jogador a entrar apaga a partida anterior. Se os jogadores fecharam o terminal ou usaram `Ctrl+C`, espere cerca de 10 segundos para as sessões expirarem antes de abrir um jogador. Para apagar tudo manualmente, rode `deleteall /dungeonsync` no cliente do ZooKeeper.

## 7. Testar a barreira

1. Com a partida iniciada (seção 6), digite `pronto` nos terminais de Ana e Bruno. Cada um vê quem ainda falta, e a partida continua na preparação.
2. Digite `estado` para conferir a linha `Prontos: Ana, Bruno | Aguardando: Carla`.
3. Digite `pronto` no terminal de Carla. Os três terminais mostram `[BARRIER] Todos prontos. Rodada 1: escolham suas ações.`
4. Para testar a falha, comece outra partida, confirme `pronto` em Ana e Bruno e feche o terminal de Carla com `Ctrl+C`. Quando a sessão dela expira, em cerca de 10 segundos, a barreira é liberada sem ela.

## 8. Testar a fila e o combate

Depois da barreira, cada jogador vivo envia uma ação por rodada: `atacar`, `defender` ou `curar <guerreiro|mago|clérigo>` (só o Clérigo cura). O líder processa as ações na ordem da fila e mostra o resultado em todos os terminais. Quando todos agiram, o inimigo ataca o grupo e começa a próxima rodada.

1. Na rodada 1, digite `atacar` duas vezes no terminal de Ana, `defender` no de Bruno e `curar mago` no de Carla. A segunda ação de Ana é descartada (`já agiu nesta rodada`). Depois disso, o Goblin ataca e Bruno, que defendeu, recebe metade do dano.
2. Na rodada 2, envie `atacar` quase ao mesmo tempo nos terminais de Bruno e Carla para testar a fila. O líder mostra `[QUEUE] Processada acao-…` em ordem crescente. Depois que os dois ataques forem aplicados, ataque com Ana para derrotar o Goblin ainda nessa rodada.
3. Quando o HP do inimigo chega a zero, o combate termina e um baú aparece. As ações que ainda estavam na fila são descartadas.
4. Para testar a troca de líder, envie uma ação e feche logo em seguida o terminal do líder com `Ctrl+C`. Depois que a sessão expira, o novo líder processa a ação uma única vez.

`estado` mostra quem já agiu na rodada e quantas ações estão na fila.

## 9. Testar o baú

Quando o inimigo é derrotado, aparece um baú com uma única recompensa. Os jogadores vivos o disputam diretamente com `abrir`, sem passar pela fila.

<<<<<<< HEAD
1. Digite `abrir` quase ao mesmo tempo nos terminais de Ana e Bruno. Só um deles vê `[LOCK] Você abriu o baú: …`. O outro vê `[LOCK] O baú já foi aberto por …`.
2. Os três terminais mostram uma única vez quem recebeu o prêmio e o efeito dele. Confira em `estado` o ataque ou o HP do vencedor e a linha do baú.
3. Um terceiro `abrir` encontra o baú vazio. `abrir` fora dessa fase responde que não há baú.
4. Após a coleta, o líder avança automaticamente para o próximo andar com um inimigo mais forte e reinicia a barreira de prontidão.
=======
1. Digite `abrir` quase ao mesmo tempo nos terminais de Ana e Bruno. Só um recebe a recompensa. O outro encontra o baú já aberto ou recebe o aviso de que não há baú se o grupo já avançou.
2. Os três terminais mostram uma única vez quem recebeu o prêmio e seu efeito. Confira em `estado` os atributos do vencedor.
3. Após a coleta, o grupo avança automaticamente. O segundo andar começa com um Orc de 150 HP e 17 de dano. Cada jogador vivo e conectado precisa digitar `pronto` novamente.

O grupo preserva seus bônus e o HP restante entre os andares. A partida acaba quando não há personagem vivo com sessão ativa, e o placar mostra quantos inimigos o grupo derrotou.
>>>>>>> ee207a24c1389f4e7ae4c2d74e645d8be27c6ebe

## 10. Teste funcional ao vivo

`teste-ao-vivo/` roda o teste funcional completo com três jogadores reais (Ana, Bruno e Carla) contra o ZooKeeper local. Uma página animada mostra a execução: os personagens, o inimigo, a barreira, o baú, a fila, a árvore do ZooKeeper e os três terminais.

```bash
./teste-ao-vivo/rodar.sh                  # abre a página e roda o teste
./teste-ao-vivo/rodar.sh --sem-navegador  # só o teste; sai com 0 se todas as verificações passarem
```

- O teste precisa do ZooKeeper em `127.0.0.1:2181`, de `jq` e de `curl`. A página fica em <http://127.0.0.1:8765/>. Para usar outra porta, defina `PORTA`.
- O roteiro percorre o [plano de validação](DungeonSync.md#10-plano-de-validação-e-demonstração) em quatro partidas. A primeira inclui a progressão após o baú e a troca de líder durante a barreira do segundo andar.
- Cada partida começa com `/dungeonsync` apagado. Não rode o teste durante uma partida de verdade.
- Os logs e o roteiro da última execução ficam em `.local/ao-vivo/`. Na página, o botão "Rodar de novo" repete o teste.
