# DungeonSync

RPG cooperativo por turnos no terminal para a disciplina de Sistemas Distribuídos da UFABC. A primeira etapa permite entrar em uma sala, consultar quem está presente e acompanhar a eleição de líder. As regras do jogo estão na [proposta](DungeonSync.md).

## Preparar o ambiente

1. Instale um JDK 25 e deixe `java` e `javac` no `PATH`. O Maven Wrapper baixa a versão do Maven definida pelo projeto na primeira execução.
2. Inicie o ZooKeeper 3.9.7 em modo standalone, com a porta de cliente `2181` no endereço `127.0.0.1`. Na distribuição binária, copie `conf/zoo_sample.cfg` para `conf/zoo.cfg`, escolha um `dataDir` gravável e adicione `clientPortAddress=127.0.0.1` e `admin.enableServer=false`. Na raiz da distribuição, execute `bin/zkServer.sh start-foreground` no Linux ou macOS, ou `bin\zkServer.cmd` no Windows. Se estiver usando a instalação local já preparada em `.tools/`, veja os [comandos da proposta](DungeonSync.md#9-escopo-de-implementação-mvp).
3. Na raiz do DungeonSync, rode `./mvnw compile` no Linux ou macOS, ou `mvnw.cmd compile` no Windows.

## Rodar com três jogadores

Abra três terminais na raiz do projeto e rode o mesmo comando em cada um.

```bash
./mvnw -q exec:java
```

No Windows, use `mvnw.cmd` no lugar de `./mvnw`. Quando o programa perguntar `Seu nome?`, digite Ana, Bruno e Carla, nessa ordem. Todos entram no mesmo lobby. Apelidos repetidos são aceitos, pois cada sessão tem seu próprio registro.

- Digite `estado` em cada terminal. Os três devem ver Ana como líder e a lista `Ana, Bruno, Carla`.
- Feche o processo de Ana sem usar `sair`. Quando a sessão dela expirar, os outros terminais devem anunciar Bruno como líder automaticamente. Use `estado` para conferir a lista.
- Digite `sair` no terminal de Bruno. Carla deve assumir a liderança assim que a sessão dele fechar. Digite `sair` no terminal de Carla para encerrar a demonstração.

No teste com três processos, o ZooKeeper registrou uma entrada por jogador. Quando a sessão da líder expirou, os outros dois anunciaram Bruno automaticamente. Também foram verificados nomes com espaços, apelidos repetidos e a remoção de todos os jogadores ao encerrar as sessões.
