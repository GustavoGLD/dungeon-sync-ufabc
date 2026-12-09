package dungeonsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.KeeperException;
import org.apache.zookeeper.Op;
import org.apache.zookeeper.WatchedEvent;
import org.apache.zookeeper.Watcher.Event.EventType;
import org.apache.zookeeper.Watcher.Event.KeeperState;
import org.apache.zookeeper.ZooDefs.Ids;
import org.apache.zookeeper.ZKUtil;
import org.apache.zookeeper.ZooKeeper;
import org.apache.zookeeper.data.Stat;

final class SalaZooKeeper implements AutoCloseable {
    private static final String ENDERECO = "127.0.0.1:2181";
    private static final String RAIZ = "/dungeonsync";
    static final String JOGADORES = RAIZ + "/players";
    static final String CLASSES = RAIZ + "/classes";
    static final String STATE = RAIZ + "/state";
    static final String READY = RAIZ + "/ready";
    static final String QUEUE = RAIZ + "/queue";
    private static final String LOCKS = RAIZ + "/locks";
    private static final String LOCK_CLASSES = LOCKS + "/classes";
    static final String LOCK_BAU = LOCKS + "/chest";
    private static final String PREFIXO = "jogador-";
    private static final String DESCONECTADO = "ZooKeeper desconectado. O estado do lobby está indisponível.";
    private static final String EXPIRADO = "Sessão expirada. Você saiu do lobby.";

    record Jogador(String id, String nome) {}

    record Lido(Estado estado, int versao) {}

    enum Escolha { RESERVADA, OCUPADA, JA_ESCOLHEU, PARTIDA_EM_ANDAMENTO }

    enum Prontidao { PRONTO, JA_PRONTO, SEM_PARTIDA, FORA_DE_HORA, NAO_PARTICIPA }

    enum Resultado { COLETADO, VAZIO, SEM_BAU, NAO_PODE }

    record Coleta(Resultado resultado, Estado.Recompensa premio, String nomeDoDono) {}

    private final ZooKeeper zk;
    private final Consumer<String> avisar;
    private final CountDownLatch primeiraConexao = new CountDownLatch(1);
    private final ExecutorService leitor = Executors.newSingleThreadExecutor();

    private volatile WatchedEvent sessao;
    private volatile String meuRegistro;
    private Coordenador coordenador;
    private String ultimoLider;
    private long ultimoSeqVisto;

    SalaZooKeeper(Consumer<String> avisar) throws IOException {
        this.avisar = avisar;
        zk = new ZooKeeper(ENDERECO, 8_000, this::receberEvento);
    }

    /**
     * Depois que a CLI lê o nome, aguarda a conexão e cria um registro para o jogador.
     * O ZooKeeper numera esse registro e o remove quando a sessão termina. Assim, a mesma
     * entrada diz quem está no lobby e em que ordem os jogadores podem assumir a liderança.
     * Ao terminar a inscrição, solicita a primeira consulta para descobrir o líder atual.
     */
    void entrar(String nome) throws IOException, KeeperException, InterruptedException {
        if (!primeiraConexao.await(10, TimeUnit.SECONDS) || !conectada(sessao)) {
            throw new IOException("Não foi possível conectar ao ZooKeeper em " + ENDERECO + ".");
        }

        criarCaminhos(RAIZ, JOGADORES, CLASSES, LOCKS, LOCK_CLASSES, READY, QUEUE, LOCK_BAU);
        if (zk.getChildren(JOGADORES, false).isEmpty()) {
            apagarPartidaAnterior();
        }
        String registro = zk.create(JOGADORES + "/" + PREFIXO, nome.getBytes(StandardCharsets.UTF_8),
                Ids.OPEN_ACL_UNSAFE, CreateMode.EPHEMERAL_SEQUENTIAL);
        coordenador = new Coordenador(zk, registro, avisar);
        meuRegistro = registro;
        solicitarLeitura();
    }

    private void criarCaminhos(String... caminhos) throws KeeperException, InterruptedException {
        for (String caminho : caminhos) {
            try {
                zk.create(caminho, new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT);
            } catch (KeeperException.NodeExistsException ignorada) {
                // Outro cliente já criou o caminho.
            }
        }
    }

    /** Um estado vivo exige um jogador presente; com o lobby vazio, o que sobrou é de uma partida encerrada. */
    private void apagarPartidaAnterior() throws KeeperException, InterruptedException {
        for (String caminho : List.of(STATE, READY, QUEUE)) {
            try {
                ZKUtil.deleteRecursive(zk, caminho);
            } catch (KeeperException.NoNodeException ignorada) {
                // Outro cliente já apagou o caminho.
            }
        }
        criarCaminhos(READY, QUEUE);
    }

    /** Lê o estado sem registrar aviso, para a CLI. Devolve {@code null} se não houver partida. */
    Estado lerEstado() throws IOException, KeeperException, InterruptedException {
        verificarConexao(sessao);
        try {
            return Estado.ler(zk.getData(STATE, false, null));
        } catch (KeeperException.NoNodeException semPartida) {
            return null;
        }
    }

    /**
     * Registra que o jogador está pronto para o combate do andar atual. O nó é efêmero:
     * se a sessão expirar, a confirmação some junto. Quem libera a barreira é o líder.
     */
    Prontidao pronto() throws IOException, KeeperException, InterruptedException {
        Estado e = lerEstado();
        if (e == null) {
            return Prontidao.SEM_PARTIDA;
        }
        if (e.fase() != Estado.Fase.PREPARACAO) {
            return Prontidao.FORA_DE_HORA;
        }
        if (e.personagem(meuId()).filter(Estado.Personagem::vivo).isEmpty()) {
            return Prontidao.NAO_PARTICIPA;
        }
        try {
            zk.create(barreira(e.andar()) + "/" + meuId(), new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.EPHEMERAL);
            return Prontidao.PRONTO;
        } catch (KeeperException.NodeExistsException jaConfirmou) {
            return Prontidao.JA_PRONTO;
        }
    }

    /** Coloca a ação na fila. Quem a valida é o líder, ao consumi-la. Sem partida, devolve {@code null}. */
    String enviarAcao(Regras.Tipo tipo, Classe alvo) throws IOException, KeeperException, InterruptedException {
        Estado e = lerEstado();
        if (e == null) {
            return null;
        }
        var acao = new Regras.Acao(meuId(), e.andar(), e.rodada(), tipo, alvo);
        return zk.create(QUEUE + "/acao-", acao.bytes(), Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT_SEQUENTIAL);
    }

    int acoesPendentes() throws IOException, KeeperException, InterruptedException {
        verificarConexao(sessao);
        return zk.getChildren(QUEUE, false).size();
    }

    Set<String> prontos(int andar) throws IOException, KeeperException, InterruptedException {
        verificarConexao(sessao);
        try {
            return Set.copyOf(zk.getChildren(barreira(andar), false));
        } catch (KeeperException.NoNodeException semBarreira) {
            return Set.of();
        }
    }

    static String barreira(int andar) {
        return READY + "/andar-" + andar;
    }

    /**
     * Lê o estado e pede aviso na próxima mudança. Sem partida, observa a criação do nó,
     * para que todos os processos, e não só o líder, recebam os eventos desde o início.
     */
    private Lido lerEstadoObservado() throws KeeperException, InterruptedException {
        while (true) {
            var stat = new Stat();
            try {
                return new Lido(Estado.ler(zk.getData(STATE, true, stat)), stat.getVersion());
            } catch (KeeperException.NoNodeException semPartida) {
                if (zk.exists(STATE, true) == null) {
                    return null;
                }
            }
        }
    }

    /** Retorna as classes reservadas e o ID de quem as escolheu. Uma reserva dura até o fim da sessão. */
    Map<Classe, String> reservasDeClasse() throws IOException, KeeperException, InterruptedException {
        verificarConexao(sessao);
        var reservas = new EnumMap<Classe, String>(Classe.class);
        for (Classe classe : Classe.values()) {
            try {
                byte[] id = zk.getData(CLASSES + "/" + classe.id(), false, null);
                reservas.put(classe, new String(id, StandardCharsets.UTF_8));
            } catch (KeeperException.NoNodeException ignorada) {
                // A classe está livre.
            }
        }
        return reservas;
    }

    /**
     * Cada jogador reserva sua classe diretamente no ZooKeeper. O lock permite verificar
     * as duas regras juntas: a classe precisa estar livre e o jogador só pode ter uma.
     * A transação grava a reserva apenas se o pedido do lock e a presença ainda existirem.
     */
    Escolha escolherClasse(Classe classe) throws IOException, KeeperException, InterruptedException {
        verificarConexao(sessao);
        String pedido = zk.create(LOCK_CLASSES + "/pedido-", new byte[0],
                Ids.OPEN_ACL_UNSAFE, CreateMode.EPHEMERAL_SEQUENTIAL);
        try {
            aguardarLock(LOCK_CLASSES, pedido);
            if (zk.exists(STATE, false) != null) {
                return Escolha.PARTIDA_EM_ANDAMENTO;
            }
            String jogador = meuId();
            var reservas = reservasDeClasse();
            if (reservas.containsValue(jogador)) {
                return Escolha.JA_ESCOLHEU;
            }
            if (reservas.containsKey(classe)) {
                return Escolha.OCUPADA;
            }

            zk.multi(List.of(
                    Op.check(pedido, -1),
                    Op.check(meuRegistro, -1),
                    Op.create(CLASSES + "/" + classe.id(), jogador.getBytes(StandardCharsets.UTF_8),
                            Ids.OPEN_ACL_UNSAFE, CreateMode.EPHEMERAL)));
            return Escolha.RESERVADA;
        } finally {
            liberarLock(pedido);
        }
    }

    /**
     * Disputa o baú direto com os outros jogadores, sem passar pela fila. Com o lock, relê o estado
     * e grava prêmio e efeito numa transação que confere o pedido, a presença e a versão lida.
     */
    Coleta abrirBau() throws IOException, KeeperException, InterruptedException {
        Estado aoPedir = lerEstado();
        if (aoPedir == null || aoPedir.fase() != Estado.Fase.BAU || aoPedir.bau() == null) {
            return new Coleta(Resultado.SEM_BAU, null, null);
        }
        String pedido = zk.create(LOCK_BAU + "/pedido-", new byte[0],
                Ids.OPEN_ACL_UNSAFE, CreateMode.EPHEMERAL_SEQUENTIAL);
        try {
            aguardarLock(LOCK_BAU, pedido);
            while (true) {
                var stat = new Stat();
                Estado e;
                try {
                    e = Estado.ler(zk.getData(STATE, false, stat));
                } catch (KeeperException.NoNodeException semPartida) {
                    return new Coleta(Resultado.SEM_BAU, null, null);
                }
                if (e.andar() != aoPedir.andar() || e.fase() != Estado.Fase.BAU || e.bau() == null) {
                    return new Coleta(Resultado.SEM_BAU, null, null);
                }
                if (e.bau().dono() != null) {
                    return new Coleta(Resultado.VAZIO, e.bau().premio(), nomeDe(e, e.bau().dono()));
                }
                if (e.personagem(meuId()).filter(Estado.Personagem::vivo).isEmpty()) {
                    return new Coleta(Resultado.NAO_PODE, null, null);
                }
                try {
                    zk.multi(List.of(
                            Op.check(pedido, -1),
                            Op.check(meuRegistro, -1),
                            Op.setData(STATE, Regras.coletarBau(e, meuId()).bytes(), stat.getVersion())));
                    return new Coleta(Resultado.COLETADO, e.bau().premio(), nomeDe(e, meuId()));
                } catch (KeeperException.BadVersionException estadoMudou) {
                    // O líder gravou o estado durante a coleta: relê e revalida.
                }
            }
        } finally {
            liberarLock(pedido);
        }
    }

    private static String nomeDe(Estado e, String id) {
        return e.personagem(id).map(Estado.Personagem::nome).orElse(id);
    }

    /** O menor pedido tem o lock. Os demais esperam a saída de quem está logo à frente. */
    private void aguardarLock(String raiz, String pedido) throws IOException, KeeperException, InterruptedException {
        String id = pedido.substring(raiz.length() + 1);
        while (true) {
            verificarConexao(sessao);
            var fila = zk.getChildren(raiz, false).stream().sorted().toList();
            int posicao = fila.indexOf(id);
            if (posicao == 0) {
                return;
            }
            if (posicao < 0) {
                throw new IOException("O pedido do lock foi perdido.");
            }

            var aviso = new CountDownLatch(1);
            String anterior = raiz + "/" + fila.get(posicao - 1);
            if (zk.exists(anterior, evento -> aviso.countDown()) != null && !aviso.await(10, TimeUnit.SECONDS)) {
                throw new IOException("Tempo esgotado aguardando o lock.");
            }
        }
    }

    private void liberarLock(String pedido) throws KeeperException, InterruptedException {
        try {
            zk.delete(pedido, -1);
        } catch (KeeperException.NoNodeException ignorada) {
            // O fim da sessão já removeu o pedido.
        }
    }

    /**
     * Atende ao comando {@code estado}. Primeiro lê os identificadores em ordem de entrada,
     * depois busca o nome de cada jogador. O primeiro registro ativo corresponde ao líder.
     * Se um jogador sair entre essas duas leituras, pula o registro removido.
     */
    List<Jogador> jogadores() throws IOException, KeeperException, InterruptedException {
        verificarConexao(sessao);
        var jogadores = new ArrayList<Jogador>();
        for (String id : listarIds()) {
            try {
                jogadores.add(new Jogador(id, lerNome(id)));
            } catch (KeeperException.NoNodeException ignorada) {
                // O jogador saiu depois da leitura da lista.
            }
        }
        return jogadores;
    }

    /**
     * Lê os identificadores e pede ao ZooKeeper que avise na próxima entrada ou saída.
     * Esse aviso vale uma vez. A consulta disparada por ele registra um novo aviso.
     */
    private List<String> listarIds() throws KeeperException, InterruptedException {
        return zk.getChildren(JOGADORES, true).stream().filter(id -> id.startsWith(PREFIXO)).sorted().toList();
    }

    private String lerNome(String id) throws KeeperException, InterruptedException {
        byte[] nome = zk.getData(JOGADORES + "/" + id, false, null);
        return new String(nome, StandardCharsets.UTF_8);
    }

    private String meuId() {
        return meuRegistro.substring(JOGADORES.length() + 1);
    }

    private void receberEvento(WatchedEvent evento) {
        switch (evento.getType()) {
            case NodeChildrenChanged, NodeDataChanged, NodeCreated, NodeDeleted -> solicitarLeitura();
            case None -> atualizarSessao(evento);
            default -> { }
        }
    }

    /**
     * Trata as notificações de conexão. A primeira conexão libera a inscrição. Uma queda
     * deixa o estado do lobby indisponível até a reconexão. Se a sessão expirar, o ZooKeeper
     * remove o registro do jogador e a CLI informa que ele saiu do lobby.
     */
    private void atualizarSessao(WatchedEvent evento) {
        WatchedEvent anterior = sessao;
        sessao = evento;
        switch (evento.getState()) {
            case SyncConnected, AuthFailed, Expired -> primeiraConexao.countDown();
            default -> { }
        }
        if (evento.getState() == KeeperState.SyncConnected) {
            solicitarLeitura();
        } else if (meuRegistro != null && evento.getState() == KeeperState.Expired) {
            avisar.accept("[SALA] " + EXPIRADO);
        } else if (meuRegistro != null && evento.getState() == KeeperState.Disconnected && conectada(anterior)) {
            avisar.accept("[SALA] " + DESCONECTADO);
        }
    }

    /**
     * Agenda a consulta em outra thread. A leitura espera por uma resposta do servidor,
     * então executá-la no callback atrasaria o recebimento dos próximos avisos do ZooKeeper.
     */
    private synchronized void solicitarLeitura() {
        if (meuRegistro != null && conectada(sessao) && !leitor.isShutdown()) {
            leitor.execute(this::reavaliar);
        }
    }

    /**
     * Reage à entrada no lobby, a uma mudança observada ou a uma reconexão: anuncia o líder,
     * mostra os eventos novos da partida e, se este processo for o líder, executa um passo
     * do coordenador. A liderança é recalculada a cada vez, nunca guardada entre leituras.
     */
    private void reavaliar() {
        try {
            verificarConexao(sessao);
            var ids = listarIds();
            anunciarLider(ids);
            Lido lido = lerEstadoObservado();
            mostrarEventos(lido);
            if (!ids.isEmpty() && ids.getFirst().equals(meuId())) {
                coordenador.passo(lido, Set.copyOf(ids));
            }
        } catch (KeeperException.NoNodeException ignorada) {
            // O watch da lista solicita outra leitura se o candidato sair.
        } catch (KeeperException.ConnectionLossException | KeeperException.SessionExpiredException
                 | IOException ignorada) {
            // Os eventos da sessão avisam sobre a queda e solicitam a leitura ao reconectar.
        } catch (KeeperException e) {
            avisar.accept("[SALA] Falha ao consultar a partida (ZooKeeper: " + e.code() + ").");
        } catch (RuntimeException e) {
            avisar.accept("[SALA] " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Se o menor identificador ativo for o mesmo da consulta anterior, termina ali. Se mudou,
     * busca o nome do sucessor e avisa o terminal, sem esperar que alguém digite {@code estado}.
     */
    private void anunciarLider(List<String> ids) throws KeeperException, InterruptedException {
        if (!ids.isEmpty() && !ids.getFirst().equals(ultimoLider)) {
            String lider = ids.getFirst();
            String nome = lerNome(lider);
            ultimoLider = lider;
            avisar.accept("[ELECTION] Líder: " + nome);
        }
    }

    /** O aviso do ZooKeeper vale uma vez e pode pular versões; a sequência dos eventos evita perdas e repetições. */
    private void mostrarEventos(Lido lido) {
        if (lido == null) {
            return;
        }
        Estado e = lido.estado();
        long primeiro = e.seqEventos() - e.eventos().size() + 1;
        if (primeiro > ultimoSeqVisto + 1) {
            avisar.accept("[GAME] (" + (primeiro - ultimoSeqVisto - 1) + " eventos omitidos)");
        }
        for (int i = 0; i < e.eventos().size(); i++) {
            if (primeiro + i > ultimoSeqVisto) {
                avisar.accept(e.eventos().get(i));
            }
        }
        ultimoSeqVisto = Math.max(ultimoSeqVisto, e.seqEventos());
    }

    private static boolean conectada(WatchedEvent evento) {
        return evento != null && evento.getState() == KeeperState.SyncConnected;
    }

    private static void verificarConexao(WatchedEvent evento) throws IOException {
        if (!conectada(evento)) {
            throw new IOException(evento != null && evento.getState() == KeeperState.Expired
                    ? EXPIRADO : DESCONECTADO);
        }
    }

    @Override
    public void close() throws InterruptedException {
        synchronized (this) {
            leitor.shutdownNow();
        }
        zk.close();
    }
}
