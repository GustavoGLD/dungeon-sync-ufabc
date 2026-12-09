package dungeonsync;

import static dungeonsync.SalaZooKeeper.CLASSES;
import static dungeonsync.SalaZooKeeper.JOGADORES;
import static dungeonsync.SalaZooKeeper.READY;
import static dungeonsync.SalaZooKeeper.STATE;

import dungeonsync.Estado.Personagem;
import dungeonsync.SalaZooKeeper.Lido;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.apache.zookeeper.CreateMode;
import org.apache.zookeeper.KeeperException;
import org.apache.zookeeper.Op;
import org.apache.zookeeper.ZooDefs.Ids;
import org.apache.zookeeper.ZooKeeper;

/**
 * Rotina do líder. Cada escrita confere, na mesma transação, que o registro do líder ainda
 * existe: como os sufixos só crescem, quem tem o registro ativo de menor sufixo continua líder.
 */
final class Coordenador {
    private final ZooKeeper zk;
    private final String meuRegistro;
    private final Consumer<String> avisar;

    Coordenador(ZooKeeper zk, String meuRegistro, Consumer<String> avisar) {
        this.zk = zk;
        this.meuRegistro = meuRegistro;
        this.avisar = avisar;
    }

    void passo(Lido lido, Set<String> presentes) throws KeeperException, InterruptedException {
        if (lido == null) {
            tentarIniciar();
        }
    }

    /** Com as três classes reservadas, cria o estado e a barreira do primeiro andar. */
    private void tentarIniciar() throws KeeperException, InterruptedException {
        var reservas = zk.getChildren(CLASSES, true);
        if (reservas.size() < Classe.values().length) {
            return;
        }
        var personagens = new ArrayList<Personagem>();
        for (String classe : reservas) {
            String id = texto(zk.getData(CLASSES + "/" + classe, false, null));
            String nome = texto(zk.getData(JOGADORES + "/" + id, false, null));
            personagens.add(Personagem.novo(id, nome, Classe.ler(classe)));
        }
        personagens.sort(Comparator.comparing(Personagem::id));
        var inicial = Estado.novaPartida(personagens);
        var estado = inicial.comEvento("[GAME] Partida iniciada! Andar 1: %s (HP %d). Digite pronto."
                .formatted(inicial.inimigo().nome(), inicial.inimigo().hp()));
        try {
            zk.multi(List.of(
                    Op.check(meuRegistro, -1),
                    Op.create(STATE, estado.bytes(), Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT),
                    Op.create(READY + "/andar-1", new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT)));
        } catch (KeeperException.NodeExistsException e) {
            if (zk.exists(STATE, false) == null) {
                avisar.accept("[SALA] Estado inconsistente da partida anterior; rode deleteall /dungeonsync no zkCli.");
            }
        }
    }

    private static String texto(byte[] dados) {
        return new String(dados, StandardCharsets.UTF_8);
    }
}
