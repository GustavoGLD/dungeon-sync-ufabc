package dungeonsync;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.KeeperException;
import org.apache.zookeeper.WatchedEvent;
import org.apache.zookeeper.Watcher.Event.EventType;
import org.apache.zookeeper.Watcher.Event.KeeperState;
import org.apache.zookeeper.ZooDefs.Ids;
import org.apache.zookeeper.ZooKeeper;

final class SalaZooKeeper implements AutoCloseable {
    private static final String ENDERECO = "127.0.0.1:2181";
    private static final String RAIZ = "/dungeonsync";
    private static final String JOGADORES = RAIZ + "/players";
    private static final String PREFIXO = "jogador-";
    private static final String DESCONECTADO = "ZooKeeper desconectado. O estado do lobby está indisponível.";
    private static final String EXPIRADO = "Sessão expirada. Você saiu do lobby.";

    record Jogador(String id, String nome) {}

    private final ZooKeeper zk;
    private final Consumer<String> avisar;
    private final CountDownLatch primeiraConexao = new CountDownLatch(1);
    private final ExecutorService leitor = Executors.newSingleThreadExecutor();

    private volatile WatchedEvent sessao;
    private volatile String meuRegistro;
    private String ultimoLider;

    SalaZooKeeper(Consumer<String> avisar) throws IOException {
        this.avisar = avisar;
        zk = new ZooKeeper(ENDERECO, 8_000, this::receberEvento);
    }

    void entrar(String nome) throws IOException, KeeperException, InterruptedException {
        if (!primeiraConexao.await(10, TimeUnit.SECONDS) || !conectada(sessao)) {
            throw new IOException("Não foi possível conectar ao ZooKeeper em " + ENDERECO + ".");
        }

        for (String caminho : List.of(RAIZ, JOGADORES)) {
            try {
                zk.create(caminho, new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT);
            } catch (KeeperException.NodeExistsException ignorada) {
                // Outro cliente já criou o caminho.
            }
        }
        meuRegistro = zk.create(JOGADORES + "/" + PREFIXO, nome.getBytes(StandardCharsets.UTF_8),
                Ids.OPEN_ACL_UNSAFE, CreateMode.EPHEMERAL_SEQUENTIAL);
        solicitarLeitura();
    }

    List<Jogador> jogadores() throws IOException, KeeperException, InterruptedException {
        WatchedEvent inicio = sessao;
        verificarConexao(inicio);
        var jogadores = new ArrayList<Jogador>();
        var ids = zk.getChildren(JOGADORES, true).stream()
                .filter(id -> id.startsWith(PREFIXO))
                .sorted()
                .toList();
        for (String id : ids) {
            try {
                byte[] nome = zk.getData(JOGADORES + "/" + id, false, null);
                jogadores.add(new Jogador(id, new String(nome, StandardCharsets.UTF_8)));
            } catch (KeeperException.NoNodeException ignorada) {
                // O jogador saiu depois da leitura da lista.
            }
        }
        WatchedEvent fim = sessao;
        verificarConexao(fim);
        if (inicio != fim) {
            throw new IOException("A conexão mudou durante a consulta. Digite estado novamente.");
        }
        return jogadores;
    }

    private void receberEvento(WatchedEvent evento) {
        if (evento.getType() == EventType.None) {
            WatchedEvent anterior = sessao;
            sessao = evento;
            switch (evento.getState()) {
                case SyncConnected, AuthFailed, Expired -> primeiraConexao.countDown();
                default -> { }
            }
            if (meuRegistro != null && evento.getState() == KeeperState.Expired) {
                avisar.accept("[SALA] " + EXPIRADO);
            } else if (meuRegistro != null && evento.getState() == KeeperState.Disconnected && conectada(anterior)) {
                avisar.accept("[SALA] " + DESCONECTADO);
            }
        }
        if (evento.getType() == EventType.NodeChildrenChanged
                || (evento.getType() == EventType.None && conectada(evento))) {
            solicitarLeitura();
        }
    }

    private synchronized void solicitarLeitura() {
        if (meuRegistro != null && conectada(sessao) && !leitor.isShutdown()) {
            // O callback do ZooKeeper apenas solicita a leitura, que pode bloquear.
            leitor.execute(this::anunciarLider);
        }
    }

    private void anunciarLider() {
        try {
            var jogadores = jogadores();
            if (!jogadores.isEmpty()) {
                Jogador lider = jogadores.getFirst();
                if (!lider.id().equals(ultimoLider)) {
                    ultimoLider = lider.id();
                    avisar.accept("[ELECTION] Líder: " + lider.nome());
                }
            }
        } catch (KeeperException.ConnectionLossException | KeeperException.SessionExpiredException
                 | IOException ignorada) {
            // Os eventos da sessão avisam sobre a queda e solicitam a leitura ao reconectar.
        } catch (KeeperException e) {
            avisar.accept("[SALA] Falha ao consultar a eleição (ZooKeeper: " + e.code() + ").");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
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
