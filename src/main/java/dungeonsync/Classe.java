package dungeonsync;

import java.util.Locale;

enum Classe {
    GUERREIRO("Guerreiro", 120, 25), MAGO("Mago", 80, 35), CLERIGO("Clérigo", 100, 15);

    private final String nome;
    private final int hpInicial;
    private final int ataque;

    Classe(String nome, int hpInicial, int ataque) {
        this.nome = nome;
        this.hpInicial = hpInicial;
        this.ataque = ataque;
    }

    String nome() {
        return nome;
    }

    int hpInicial() {
        return hpInicial;
    }

    int ataque() {
        return ataque;
    }

    String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    static Classe ler(String texto) {
        return switch (texto) {
            case "guerreiro" -> GUERREIRO;
            case "mago" -> MAGO;
            case "clerigo", "clérigo" -> CLERIGO;
            default -> null;
        };
    }
}
