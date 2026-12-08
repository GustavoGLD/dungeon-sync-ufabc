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
            System.err.println("Não foi possível entrar no lobby (ZooKeeper: " + e.code() + ").");
            System.exit(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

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
            System.out.printf("[SALA] %s entrou no lobby. Comandos: estado, sair.%n", nome);

            String linha;
            while ((linha = terminal.readLine()) != null) {
                switch (linha.strip().toLowerCase(Locale.ROOT)) {
                    case "estado" -> mostrarEstado(sala);
                    case "sair" -> { return; }
                    case "" -> { }
                    default -> System.out.println("Comandos disponíveis: estado, sair.");
                }
            }
        }
    }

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
        } catch (IOException e) {
            System.out.println("[SALA] " + e.getMessage());
        } catch (KeeperException e) {
            System.out.println("[SALA] Falha ao consultar o lobby (ZooKeeper: " + e.code() + ").");
        }
    }
}
