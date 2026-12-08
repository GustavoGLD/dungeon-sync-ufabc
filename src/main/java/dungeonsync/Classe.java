package dungeonsync;

import java.util.Locale;

enum Classe {
    GUERREIRO("Guerreiro"), MAGO("Mago"), CLERIGO("Clérigo");

    private final String nome;

    Classe(String nome) {
        this.nome = nome;
    }

    String nome() {
        return nome;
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
