package dungeonsync;

import static dungeonsync.SalaZooKeeper.CLASSES;
import static dungeonsync.SalaZooKeeper.JOGADORES;
import static dungeonsync.SalaZooKeeper.QUEUE;
import static dungeonsync.SalaZooKeeper.STATE;
import static dungeonsync.SalaZooKeeper.barreira;

import dungeonsync.Estado.Fase;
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
import org.apache.zookeeper.OpResult;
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

    private void avancarAndar(Lido lido) throws KeeperException, InterruptedException {
        Estado proximo = lido.estado().proximoAndar();
        gravar(proximo, lido.versao(),
                Op.create(barreira(proximo.andar()), new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT));
    }

    void passo(Lido lido, Set<String> presentes) throws KeeperException, InterruptedException {
        if (lido == null) {
            tentarIniciar();
            return;
        }
        Lido atual = consumirFila(lido, presentes);
        if (atual == null) {
            return;
        }
        Estado e = atual.estado();
        if (e.fase() != Fase.FIM && e.esperados(presentes).isEmpty()) {
            gravar(e.encerrada(), atual.versao());
        } else if (e.fase() == Fase.BAU && e.bau() != null && e.bau().dono() != null) {
            Estado proximo = e.proximoAndar();
            gravar(proximo, atual.versao(),
                    Op.create(barreira(proximo.andar()), new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT));
        } else if (e.fase() == Fase.PREPARACAO) {
            liberarBarreira(atual, presentes);
        } else if (e.fase() == Fase.TURNO_JOGADORES && Regras.todosAgiram(e, presentes)) {
            gravar(Regras.ataqueInimigo(e, presentes), atual.versao());
        } else if (e.fase() == Fase.BAU && e.bau() != null && e.bau().dono() != null) {
            avancarAndar(atual);
        }
    }

    /**
     * Processa a fila em ordem de sufixo, em qualquer fase. O efeito e a remoção do item vão
     * na mesma transação: numa troca de líder, cada ação é aplicada exatamente uma vez.
     */
    private Lido consumirFila(Lido lido, Set<String> presentes) throws KeeperException, InterruptedException {
        Lido atual = lido;
        for (String item : zk.getChildren(QUEUE, true).stream().sorted().toList()) {
            String caminho = QUEUE + "/" + item;
            byte[] dados;
            try {
                dados = zk.getData(caminho, false, null);
            } catch (KeeperException.NoNodeException jaConsumido) {
                continue;
            }
            Estado antes = atual.estado();
            atual = gravar(aplicar(antes, dados, presentes), atual.versao(), Op.delete(caminho, -1));
            if (atual == null) {
                return null;
            }
            avisar.accept("[QUEUE] Processada " + item + " (" + autor(antes, dados) + ")");
        }
        return atual;
    }

    private static Estado aplicar(Estado e, byte[] dados, Set<String> presentes) {
        try {
            return Regras.aplicarAcao(e, Regras.Acao.ler(dados), presentes);
        } catch (IllegalArgumentException malformada) {
            return e.comEvento("[QUEUE] Ação malformada descartada.");
        }
    }

    private static String autor(Estado e, byte[] dados) {
        try {
            String id = Regras.Acao.ler(dados).jogador();
            return e.personagem(id).map(Personagem::nome).orElse(id);
        } catch (IllegalArgumentException malformada) {
            return "ação malformada";
        }
    }

    private void liberarBarreira(Lido lido, Set<String> presentes) throws KeeperException, InterruptedException {
        Estado e = lido.estado();
        var prontos = zk.getChildren(barreira(e.andar()), true);
        if (prontos.containsAll(e.esperados(presentes))) {
            gravar(e.novaRodada(1).comEvento("[BARRIER] Todos prontos. Rodada 1: escolham suas ações."), lido.versao());
        }
    }

    /**
     * Grava o estado só se este processo ainda for o líder e ninguém tiver escrito depois da
     * leitura. Em conflito devolve {@code null}: a escrita concorrente dispara um novo passo.
     */
    private Lido gravar(Estado novo, int versao, Op... extras) throws KeeperException, InterruptedException {
        var ops = new ArrayList<Op>(List.of(Op.check(meuRegistro, -1), Op.setData(STATE, novo.bytes(), versao)));
        ops.addAll(List.of(extras));
        try {
            var gravado = (OpResult.SetDataResult) zk.multi(ops).get(1);
            return new Lido(novo, gravado.getStat().getVersion());
        } catch (KeeperException.BadVersionException | KeeperException.NoNodeException conflito) {
            return null;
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
                    Op.create(barreira(1), new byte[0], Ids.OPEN_ACL_UNSAFE, CreateMode.PERSISTENT)));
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
