package dungeonsync;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import org.apache.zookeeper.KeeperException;

public final class Main {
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
            System.out.printf("[SALA] %s entrou no lobby. Comandos: estado, escolher <classe>, sair.%n", nome);

            String linha;
            while ((linha = terminal.readLine()) != null) {
                String comando = linha.strip().toLowerCase(Locale.ROOT);
                String[] partes = comando.split("\\s+", 2);
                switch (partes[0].equals("escolher") ? "escolher" : comando) {
                    case "estado" -> mostrarEstado(sala);
                    case "escolher" -> escolherClasse(sala, partes.length == 2 ? partes[1] : "");
                    case "sair" -> { return; }
                    case "" -> { }
                    default -> System.out.println("Comandos disponíveis: estado, escolher <classe>, sair.");
                }
            }
        }
    }

    private static void escolherClasse(SalaZooKeeper sala, String nome)
            throws IOException, KeeperException, InterruptedException {
        Classe classe = Classe.ler(nome);
        if (classe == null) {
            System.out.println("Use: escolher guerreiro, escolher mago ou escolher clérigo.");
            return;
        }
        switch (sala.escolherClasse(classe)) {
            case RESERVADA -> System.out.println("[CLASSE] Você escolheu " + classe.nome() + ".");
            case OCUPADA -> System.out.println("[CLASSE] " + classe.nome() + " já foi escolhido. Escolha outra classe.");
            case JA_ESCOLHEU -> System.out.println("[CLASSE] Você já escolheu uma classe.");
            case PARTIDA_EM_ANDAMENTO -> System.out.println("[CLASSE] A partida já começou. As classes estão travadas.");
        }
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
                mostrarPartida(partida, jogadores);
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

    private static void mostrarPartida(Estado e, List<SalaZooKeeper.Jogador> jogadores) {
        var presentes = jogadores.stream().map(SalaZooKeeper.Jogador::id).collect(Collectors.toSet());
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
