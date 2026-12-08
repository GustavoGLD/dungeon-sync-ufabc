package dungeonsync;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.Locale;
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
        }
    }

    /** Consulta os jogadores e as reservas para mostrar a liderança e as classes do lobby. */
    private static void mostrarEstado(SalaZooKeeper sala) throws InterruptedException {
        try {
            var jogadores = sala.jogadores();
            if (jogadores.isEmpty()) {
                System.out.println("[SALA] Lobby vazio.");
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
        }
    }
}
