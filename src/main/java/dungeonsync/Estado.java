package dungeonsync;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Estado da partida, gravado em {@code /dungeonsync/state}. Imutável: toda mudança devolve uma cópia. */
record Estado(Fase fase, int andar, int rodada, int derrotados, List<Personagem> personagens,
              Inimigo inimigo, Set<String> agiram, Bau bau, long seqEventos, List<String> eventos) {

    static final int MAX_EVENTOS = 50;

    enum Fase { PREPARACAO, TURNO_JOGADORES, BAU, FIM }

    enum Recompensa {
        ESPADA("Espada encantada"), POCAO("Poção de vida"), ARMADURA("Armadura encantada");

        private final String nome;

        Recompensa(String nome) {
            this.nome = nome;
        }

        String nome() {
            return nome;
        }

        static Recompensa paraAndar(int andar) {
            return values()[(andar - 1) % values().length];
        }
    }

    record Personagem(String id, String nome, Classe classe, int hp, int hpMax, int ataque, boolean defendendo) {
        boolean vivo() {
            return hp > 0;
        }

        Personagem comHp(int novoHp) {
            return new Personagem(id, nome, classe, novoHp, hpMax, ataque, defendendo);
        }

        Personagem comDefesa(boolean defende) {
            return new Personagem(id, nome, classe, hp, hpMax, ataque, defende);
        }

        static Personagem novo(String id, String nome, Classe classe) {
            return new Personagem(id, nome, classe, classe.hpInicial(), classe.hpInicial(), classe.ataque(), false);
        }
    }

    record Inimigo(String nome, int hp, int hpMax, int dano) {
        private static final List<String> NOMES = List.of("Goblin", "Orc", "Esqueleto", "Troll", "Dragão");

        static Inimigo doAndar(int andar) {
            int hp = andar == 1 ? 80 : 150 + 50 * (andar - 2);
            return new Inimigo(NOMES.get(Math.min(andar, NOMES.size()) - 1), hp, hp, 12 + 5 * (andar - 1));
        }
    }

    record Bau(Recompensa premio, String dono) {}

    Estado {
        personagens = List.copyOf(personagens);
        agiram = Set.copyOf(agiram);
        eventos = List.copyOf(eventos);
    }

    static Estado novaPartida(List<Personagem> personagens) {
        return new Estado(Fase.PREPARACAO, 1, 0, 0, personagens, Inimigo.doAndar(1), Set.of(), null, 0, List.of());
    }

    Optional<Personagem> personagem(String id) {
        return personagens.stream().filter(p -> p.id().equals(id)).findFirst();
    }

    Estado comPersonagem(Personagem novo) {
        var lista = personagens.stream().map(p -> p.id().equals(novo.id()) ? novo : p).toList();
        return new Estado(fase, andar, rodada, derrotados, lista, inimigo, agiram, bau, seqEventos, eventos);
    }

    Estado comInimigo(Inimigo novo) {
        return new Estado(fase, andar, rodada, derrotados, personagens, novo, agiram, bau, seqEventos, eventos);
    }

    Estado comEvento(String texto) {
        var lista = Stream.concat(eventos.stream(), Stream.of(texto)).toList();
        var retidos = lista.subList(Math.max(0, lista.size() - MAX_EVENTOS), lista.size());
        return new Estado(fase, andar, rodada, derrotados, personagens, inimigo, agiram, bau, seqEventos + 1, retidos);
    }

    Estado novaRodada(int novaRodada) {
        return new Estado(Fase.TURNO_JOGADORES, andar, novaRodada, derrotados, personagens, inimigo, Set.of(), bau,
                seqEventos, eventos);
    }

    Estado proximoAndar() {
<<<<<<< HEAD
        int novoAndar = andar + 1;
        Inimigo proximo = Inimigo.doAndar(novoAndar);
        return new Estado(Fase.PREPARACAO, novoAndar, 0, derrotados, personagens, proximo, Set.of(), null,
                seqEventos, eventos)
                .comEvento("[GAME] Andar %d: %s (HP %d). Digite pronto."
                        .formatted(novoAndar, proximo.nome(), proximo.hp()));
=======
        int proximo = andar + 1;
        Inimigo novo = Inimigo.doAndar(proximo);
        return new Estado(Fase.PREPARACAO, proximo, 0, derrotados, personagens, novo, Set.of(), null,
                seqEventos, eventos)
                .comEvento("[GAME] Andar %d: %s (HP %d, dano %d). Digite pronto."
                        .formatted(proximo, novo.nome(), novo.hp(), novo.dano()));
>>>>>>> ee207a24c1389f4e7ae4c2d74e645d8be27c6ebe
    }

    Estado encerrada() {
        return new Estado(Fase.FIM, andar, rodada, derrotados, personagens, inimigo, agiram, bau, seqEventos, eventos)
                .comEvento("[GAME] Fim de jogo. Inimigos derrotados: " + derrotados);
    }

    Set<String> esperados(Set<String> presentes) {
        return personagens.stream().filter(Personagem::vivo).map(Personagem::id)
                .filter(presentes::contains).collect(Collectors.toUnmodifiableSet());
    }

    byte[] bytes() {
        var p = new Properties();
        p.setProperty("fase", fase.name());
        p.setProperty("andar", String.valueOf(andar));
        p.setProperty("rodada", String.valueOf(rodada));
        p.setProperty("derrotados", String.valueOf(derrotados));
        p.setProperty("inimigo.nome", inimigo.nome());
        p.setProperty("inimigo.hp", String.valueOf(inimigo.hp()));
        p.setProperty("inimigo.hpMax", String.valueOf(inimigo.hpMax()));
        p.setProperty("inimigo.dano", String.valueOf(inimigo.dano()));
        p.setProperty("personagens", personagens.stream().map(Personagem::id).collect(Collectors.joining(",")));
        for (Personagem pj : personagens) {
            String chave = "p." + pj.id() + ".";
            p.setProperty(chave + "nome", pj.nome());
            p.setProperty(chave + "classe", pj.classe().name());
            p.setProperty(chave + "hp", String.valueOf(pj.hp()));
            p.setProperty(chave + "hpMax", String.valueOf(pj.hpMax()));
            p.setProperty(chave + "ataque", String.valueOf(pj.ataque()));
            p.setProperty(chave + "defendendo", String.valueOf(pj.defendendo()));
        }
        p.setProperty("agiram", agiram.stream().sorted().collect(Collectors.joining(",")));
        if (bau != null) {
            p.setProperty("bau.premio", bau.premio().name());
            if (bau.dono() != null) {
                p.setProperty("bau.dono", bau.dono());
            }
        }
        p.setProperty("eventos.seq", String.valueOf(seqEventos));
        for (int i = 0; i < eventos.size(); i++) {
            p.setProperty("evento." + (seqEventos - eventos.size() + 1 + i), eventos.get(i));
        }
        return gravar(p);
    }

    static Estado ler(byte[] dados) {
        var p = carregar(dados);
        var personagens = lista(texto(p, "personagens")).stream().map(id -> lerPersonagem(p, id)).toList();
        var inimigo = new Inimigo(texto(p, "inimigo.nome"), inteiro(p, "inimigo.hp"),
                inteiro(p, "inimigo.hpMax"), inteiro(p, "inimigo.dano"));
        var bau = p.getProperty("bau.premio") == null ? null
                : new Bau(constante(Recompensa.class, p, "bau.premio"), p.getProperty("bau.dono"));
        long seq = inteiro(p, "eventos.seq");
        var eventos = new ArrayList<String>();
        for (long s = Math.max(1, seq - MAX_EVENTOS + 1); s <= seq; s++) {
            String texto = p.getProperty("evento." + s);
            if (texto != null) {
                eventos.add(texto);
            }
        }
        return new Estado(constante(Fase.class, p, "fase"), inteiro(p, "andar"), inteiro(p, "rodada"),
                inteiro(p, "derrotados"), personagens, inimigo, Set.copyOf(lista(texto(p, "agiram"))), bau,
                seq, eventos);
    }

    private static Personagem lerPersonagem(Properties p, String id) {
        String chave = "p." + id + ".";
        return new Personagem(id, texto(p, chave + "nome"), constante(Classe.class, p, chave + "classe"),
                inteiro(p, chave + "hp"), inteiro(p, chave + "hpMax"), inteiro(p, chave + "ataque"),
                booleano(p, chave + "defendendo"));
    }

    static Properties carregar(byte[] dados) {
        var p = new Properties();
        try {
            p.load(new StringReader(new String(dados, StandardCharsets.UTF_8)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return p;
    }

    /** {@code store(Writer)} mantém os acentos em UTF-8; com um OutputStream eles virariam {@code \\uXXXX}. */
    static byte[] gravar(Properties p) {
        var texto = new StringWriter();
        try {
            p.store(texto, null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return texto.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static List<String> lista(String texto) {
        return texto.isEmpty() ? List.of() : Arrays.asList(texto.split(","));
    }

    static String texto(Properties p, String chave) {
        String valor = p.getProperty(chave);
        if (valor == null) {
            throw new IllegalArgumentException("Dados inválidos: falta a chave " + chave + ".");
        }
        return valor;
    }

    static int inteiro(Properties p, String chave) {
        try {
            return Integer.parseInt(texto(p, chave));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Dados inválidos: " + chave + " não é um número.", e);
        }
    }

    private static boolean booleano(Properties p, String chave) {
        return switch (texto(p, chave)) {
            case "true" -> true;
            case "false" -> false;
            default -> throw new IllegalArgumentException("Dados inválidos: " + chave + " não é true nem false.");
        };
    }

    static <E extends Enum<E>> E constante(Class<E> tipo, Properties p, String chave) {
        String valor = texto(p, chave);
        try {
            return Enum.valueOf(tipo, valor);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Dados inválidos: valor desconhecido em " + chave + ".", e);
        }
    }
}
