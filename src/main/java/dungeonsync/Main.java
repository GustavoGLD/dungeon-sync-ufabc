package dungeonsync;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.zookeeper.KeeperException;

public final class Main {
    private static final String COMANDOS = "estado, escolher <classe>, pronto, atacar, defender, curar <classe>, abrir, sair";
    private static final String AJUDA_CLASSE =
            "[INFO] Para escolher sua classe, digite um destes comandos: escolher guerreiro, escolher mago ou escolher clérigo.";
    private static final Set<String> COM_ARGUMENTO = Set.of("escolher", "curar");

    private Main() {}

    public static void main(String[] args) {
        try {
            jogar();
        } catch (IOException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } catch (KeeperException e) {
            System.err.println("Falha na operação do lobby (ZooKeeper: " + e.code() + ").");
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Lê o nome, entra no lobby e atende os comandos até o jogador sair ou fechar a entrada. */
    private static void jogar() throws IOException, KeeperException, InterruptedException {
        var terminal = new BufferedReader(new InputStreamReader(System.in));
        String nome;
        do {
            System.out.print("Seu nome? ");
            System.out.flush();
            nome = terminal.readLine();
            if (nome == null) {
                return;
            }
            nome = nome.strip();
        } while (nome.isEmpty());

        try (var sala = new SalaZooKeeper(System.out::println)) {
            sala.entrar(nome);
            System.out.printf("[SALA] %s entrou no lobby. Comandos: %s.%n", nome, COMANDOS);
            System.out.println(AJUDA_CLASSE);

            String linha;
            while ((linha = terminal.readLine()) != null) {
                String comando = linha.strip().toLowerCase(Locale.ROOT);
                String[] partes = comando.split("\\s+", 2);
                String argumento = partes.length == 2 ? partes[1] : "";
                switch (COM_ARGUMENTO.contains(partes[0]) ? partes[0] : comando) {
                    case "estado" -> mostrarEstado(sala);
                    case "escolher" -> escolherClasse(sala, argumento);
                    case "pronto" -> confirmarPronto(sala);
                    case "atacar" -> enviarAcao(sala, Regras.Tipo.ATACAR, null);
                    case "defender" -> enviarAcao(sala, Regras.Tipo.DEFENDER, null);
                    case "curar" -> curar(sala, argumento);
                    case "abrir" -> abrirBau(sala);
                    case "sair" -> { return; }
                    case "" -> { }
                    default -> System.out.println("Comandos disponíveis: " + COMANDOS + ".");
                }
            }
        }
    }

    private static void escolherClasse(SalaZooKeeper sala, String nome)
            throws IOException, KeeperException, InterruptedException {
        Classe classe = Classe.ler(nome);
        if (classe == null) {
            System.out.println(AJUDA_CLASSE);
            return;
        }
        switch (sala.escolherClasse(classe)) {
            case RESERVADA -> System.out.println("[CLASSE] Você escolheu " + classe.nome() + ".");
            case OCUPADA -> System.out.println("[CLASSE] " + classe.nome() + " já foi escolhido. Escolha outra classe.");
            case JA_ESCOLHEU -> System.out.println("[CLASSE] Você já escolheu uma classe.");
            case PARTIDA_EM_ANDAMENTO -> System.out.println("[CLASSE] A partida já começou. As classes estão travadas.");
        }
    }

    private static void confirmarPronto(SalaZooKeeper sala) throws InterruptedException {
        try {
            switch (sala.pronto()) {
                case PRONTO -> {
                    Estado e = sala.lerEstado();
                    System.out.println("[BARRIER] Você está pronto. Aguardando: "
                            + nomesNaBarreira(e, presentes(sala.jogadores()), sala.prontos(e.andar()), false));
                }
                case JA_PRONTO -> System.out.println("[BARRIER] Você já está pronto.");
                case SEM_PARTIDA -> System.out.println("[BARRIER] Ainda não há partida. Escolham as três classes.");
                case FORA_DE_HORA -> System.out.println("[BARRIER] Não há combate aguardando prontidão agora.");
                case NAO_PARTICIPA -> System.out.println("[BARRIER] Você não tem personagem vivo nesta partida.");
            }
        } catch (IOException e) {
            System.out.println("[SALA] " + e.getMessage());
        } catch (KeeperException e) {
            System.out.println("[SALA] Falha ao confirmar prontidão (ZooKeeper: " + e.code() + ").");
        } catch (IllegalArgumentException e) {
            System.out.println("[SALA] " + e.getMessage());
        }
    }

    private static void curar(SalaZooKeeper sala, String nome) throws InterruptedException {
        Classe alvo = Classe.ler(nome);
        if (alvo == null) {
            System.out.println("Use: curar guerreiro, curar mago ou curar clérigo.");
            return;
        }
        enviarAcao(sala, Regras.Tipo.CURAR, alvo);
    }

    /** Só envia: o líder valida a ação e o resultado chega a todos pelos eventos da partida. */
    private static void enviarAcao(SalaZooKeeper sala, Regras.Tipo tipo, Classe alvo) throws InterruptedException {
        try {
            System.out.println(sala.enviarAcao(tipo, alvo) == null
                    ? "[QUEUE] Ainda não há partida." : "[QUEUE] Ação enviada para processamento.");
        } catch (IOException e) {
            System.out.println("[SALA] " + e.getMessage());
        } catch (KeeperException e) {
            System.out.println("[SALA] Falha ao enviar a ação (ZooKeeper: " + e.code() + ").");
        } catch (IllegalArgumentException e) {
            System.out.println("[SALA] " + e.getMessage());
        }
    }

    private static void abrirBau(SalaZooKeeper sala) throws InterruptedException {
        try {
            var coleta = sala.abrirBau();
            switch (coleta.resultado()) {
                case COLETADO -> System.out.println("[LOCK] Você abriu o baú: " + coleta.premio().nome() + ".");
                case VAZIO -> System.out.println("[LOCK] O baú já foi aberto por " + coleta.nomeDoDono() + ".");
                case SEM_BAU -> System.out.println("[LOCK] Não há baú para abrir agora.");
                case NAO_PODE -> System.out.println("[LOCK] Só personagens vivos da partida podem abrir o baú.");
            }
        } catch (IOException e) {
            System.out.println("[SALA] " + e.getMessage());
        } catch (KeeperException e) {
            System.out.println("[SALA] Falha ao abrir o baú (ZooKeeper: " + e.code() + ").");
        } catch (IllegalArgumentException e) {
            System.out.println("[SALA] " + e.getMessage());
        }
    }

    /** Nomes dos personagens esperados na barreira que já confirmaram, ou que ainda faltam. */
    private static String nomesNaBarreira(Estado e, Set<String> presentes, Set<String> prontos, boolean confirmaram) {
        var esperados = e.esperados(presentes);
        var nomes = e.personagens().stream()
                .filter(p -> esperados.contains(p.id()) && prontos.contains(p.id()) == confirmaram)
                .map(Estado.Personagem::nome).toList();
        return nomes.isEmpty() ? "ninguém" : String.join(", ", nomes);
    }

    private static Set<String> presentes(List<SalaZooKeeper.Jogador> jogadores) {
        return jogadores.stream().map(SalaZooKeeper.Jogador::id).collect(Collectors.toSet());
    }

    /** Mostra a partida, se ela já começou. Antes disso, mostra a liderança e as classes do lobby. */
    private static void mostrarEstado(SalaZooKeeper sala) throws InterruptedException {
        try {
            var jogadores = sala.jogadores();
            if (jogadores.isEmpty()) {
                System.out.println("[SALA] Lobby vazio.");
                return;
            }
            Estado partida = sala.lerEstado();
            if (partida != null) {
                mostrarPartida(sala, partida, jogadores);
                return;
            }
            var nomes = jogadores.stream().map(SalaZooKeeper.Jogador::nome).toList();
            System.out.printf("[SALA] Jogadores: %s | Líder: %s%n",
                    String.join(", ", nomes), nomes.getFirst());
            var reservas = sala.reservasDeClasse();
            for (Classe classe : Classe.values()) {
                String id = reservas.get(classe);
                String dono = id == null ? "livre" : jogadores.stream()
                        .filter(jogador -> jogador.id().equals(id))
                        .map(SalaZooKeeper.Jogador::nome)
                        .findFirst().orElse("ocupada");
                System.out.printf("  %s: %s%n", classe.nome(), dono);
            }
        } catch (IOException e) {
            System.out.println("[SALA] " + e.getMessage());
        } catch (KeeperException e) {
            System.out.println("[SALA] Falha ao consultar o lobby (ZooKeeper: " + e.code() + ").");
        } catch (IllegalArgumentException e) {
            System.out.println("[SALA] " + e.getMessage());
        }
    }

    private static void mostrarPartida(SalaZooKeeper sala, Estado e, List<SalaZooKeeper.Jogador> jogadores)
            throws IOException, KeeperException, InterruptedException {
        var presentes = presentes(jogadores);
        var lider = jogadores.getFirst();
        String classeDoLider = e.personagem(lider.id()).map(p -> " (" + p.classe().nome() + ")").orElse("");
        System.out.printf("[GAME] Andar: %d | Rodada: %d | Fase: %s%n", e.andar(), e.rodada(), nomeDaFase(e.fase()));
        System.out.printf("  Coordenador: %s%s%n", lider.nome(), classeDoLider);
        System.out.printf("  Inimigo: %s  HP: %d/%d%n", e.inimigo().nome(), e.inimigo().hp(), e.inimigo().hpMax());
        for (Estado.Personagem p : e.personagens()) {
            String situacao = !p.vivo() ? "  (morto)" : presentes.contains(p.id()) ? "" : "  (desconectado)";
            System.out.printf("  %-10s %-12s HP: %3d/%-3d  ATK: %2d%s%n",
                    p.nome(), "[" + p.classe().nome() + "]", p.hp(), p.hpMax(), p.ataque(), situacao);
        }
        if (e.fase() == Estado.Fase.PREPARACAO) {
            var prontos = sala.prontos(e.andar());
            System.out.printf("  Prontos: %s | Aguardando: %s%n", nomesNaBarreira(e, presentes, prontos, true),
                    nomesNaBarreira(e, presentes, prontos, false));
        }
        if (e.fase() == Estado.Fase.TURNO_JOGADORES) {
            var agiram = e.personagens().stream().filter(p -> e.agiram().contains(p.id()))
                    .map(Estado.Personagem::nome).toList();
            System.out.printf("  Já agiram: %s%n", agiram.isEmpty() ? "ninguém" : String.join(", ", agiram));
        }
        if (e.bau() != null) {
            String dono = e.bau().dono() == null ? "fechado"
                    : "aberto por " + e.personagem(e.bau().dono()).map(Estado.Personagem::nome).orElse("?");
            System.out.printf("  Baú: %s (%s)%n", e.bau().premio().nome(), dono);
        }
        System.out.printf("  Fila de ações: %d pendentes%n", sala.acoesPendentes());
    }

    private static String nomeDaFase(Estado.Fase fase) {
        return switch (fase) {
            case PREPARACAO -> "PREPARAÇÃO";
            case TURNO_JOGADORES -> "TURNO DOS JOGADORES";
            case BAU -> "BAÚ";
            case FIM -> "FIM DE JOGO";
        };
    }
}
