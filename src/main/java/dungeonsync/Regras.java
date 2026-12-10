package dungeonsync;

import dungeonsync.Estado.Bau;
import dungeonsync.Estado.Fase;
import dungeonsync.Estado.Personagem;
import dungeonsync.Estado.Recompensa;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Regras de combate como funções puras sobre o {@link Estado}. O coordenador aplica o resultado no ZooKeeper. */
final class Regras {
    private static final int CURA = 30;

    private Regras() {}

    enum Tipo { ATACAR, DEFENDER, CURAR }

    record Acao(String jogador, int andar, int rodada, Tipo tipo, Classe alvo) {
        byte[] bytes() {
            var p = new Properties();
            p.setProperty("jogador", jogador);
            p.setProperty("andar", String.valueOf(andar));
            p.setProperty("rodada", String.valueOf(rodada));
            p.setProperty("acao", tipo.name());
            if (alvo != null) {
                p.setProperty("alvo", alvo.name());
            }
            return Estado.gravar(p);
        }

        static Acao ler(byte[] dados) {
            var p = Estado.carregar(dados);
            var alvo = p.getProperty("alvo") == null ? null : Estado.constante(Classe.class, p, "alvo");
            return new Acao(Estado.texto(p, "jogador"), Estado.inteiro(p, "andar"), Estado.inteiro(p, "rodada"),
                    Estado.constante(Tipo.class, p, "acao"), alvo);
        }
    }

    /** Uma ação inválida vira um evento de descarte, nunca uma exceção, para não travar a fila. */
    static Estado aplicarAcao(Estado e, Acao a, Set<String> presentes) {
        var motivo = motivoDeDescarte(e, a, presentes);
        if (motivo.isPresent()) {
            String quem = e.personagem(a.jogador()).map(Personagem::nome).orElse(a.jogador());
            return e.comEvento("[QUEUE] Ação de " + quem + " descartada: " + motivo.get() + ".");
        }
        Personagem autor = e.personagem(a.jogador()).orElseThrow();
        Estado agiu = comAgiu(e, autor.id());
        return switch (a.tipo()) {
            case ATACAR -> atacar(agiu, autor);
            case DEFENDER -> agiu.comPersonagem(autor.comDefesa(true))
                    .comEvento("[GAME] " + autor.nome() + " está se defendendo.");
            case CURAR -> curar(agiu, autor, alvoDaCura(e, a.alvo(), presentes).orElseThrow());
        };
    }

    static boolean todosAgiram(Estado e, Set<String> presentes) {
        var esperados = e.esperados(presentes);
        return !esperados.isEmpty() && e.agiram().containsAll(esperados);
    }

    /** Golpeia cada personagem vivo e presente, consome as defesas e abre a próxima rodada ou encerra a partida. */
    static Estado ataqueInimigo(Estado e, Set<String> presentes) {
        var inimigo = e.inimigo();
        Estado r = e;
        for (Personagem p : e.personagens()) {
            if (!p.vivo() || !presentes.contains(p.id())) {
                continue;
            }
            int dano = p.defendendo() ? (inimigo.dano() + 1) / 2 : inimigo.dano();
            Personagem atingido = p.comHp(Math.max(0, p.hp() - dano));
            r = r.comPersonagem(atingido).comEvento("[GAME] %s causou %d de dano a %s (HP %d/%d)."
                    .formatted(inimigo.nome(), dano, p.nome(), atingido.hp(), atingido.hpMax()));
            if (!atingido.vivo()) {
                r = r.comEvento("[GAME] " + p.nome() + " caiu.");
            }
        }
        r = semDefesas(r).novaRodada(e.rodada() + 1);
        return r.esperados(presentes).isEmpty() ? r.encerrada()
                : r.comEvento("[GAME] Rodada " + r.rodada() + ". Escolham suas ações.");
    }

    /** Aplica o prêmio a quem abriu o baú. Quem chama confere as precondições sob o lock do baú. */
    static Estado coletarBau(Estado e, String jogador) {
        if (e.fase() != Fase.BAU || e.bau() == null || e.bau().dono() != null) {
            throw new IllegalStateException("Não há baú fechado para abrir.");
        }
        Personagem p = e.personagem(jogador).filter(Personagem::vivo)
                .orElseThrow(() -> new IllegalStateException("Só um personagem vivo pode abrir o baú."));
        Recompensa premio = e.bau().premio();
        Personagem premiado = switch (premio) {
            case ESPADA -> new Personagem(p.id(), p.nome(), p.classe(), p.hp(), p.hpMax(), p.ataque() + 10, p.defendendo());
            case POCAO -> p.comHp(Math.min(p.hpMax(), p.hp() + 50));
            case ARMADURA -> new Personagem(p.id(), p.nome(), p.classe(), p.hp() + 20, p.hpMax() + 20, p.ataque(), p.defendendo());
        };
        String efeito = switch (premio) {
            case ESPADA -> "+10 ATK";
            case POCAO -> "HP %d/%d".formatted(premiado.hp(), premiado.hpMax());
            case ARMADURA -> "+20 HP máximo";
        };
        return new Estado(e.fase(), e.andar(), e.rodada(), e.derrotados(), e.personagens(), e.inimigo(), e.agiram(),
                new Bau(premio, jogador), e.seqEventos(), e.eventos())
                .comPersonagem(premiado)
                .comEvento("[LOCK] %s abriu o baú e recebeu %s (%s).".formatted(p.nome(), premio.nome(), efeito))
<<<<<<< HEAD
                .comEvento("[GAME] Andar " + e.andar() + " concluído. Aguardando o próximo desafio."); //Aguardando o próximo desafio.
=======
                .comEvento("[GAME] Andar " + e.andar() + " concluído.");
>>>>>>> ee207a24c1389f4e7ae4c2d74e645d8be27c6ebe
    }

    private static Optional<String> motivoDeDescarte(Estado e, Acao a, Set<String> presentes) {
        var autor = e.personagem(a.jogador());
        if (e.fase() != Fase.TURNO_JOGADORES) {
            return Optional.of("fora do turno dos jogadores");
        }
        if (a.andar() != e.andar() || a.rodada() != e.rodada()) {
            return Optional.of("rodada encerrada");
        }
        if (autor.isEmpty()) {
            return Optional.of("não participa da partida");
        }
        if (!autor.get().vivo()) {
            return Optional.of("personagem morto");
        }
        if (!presentes.contains(a.jogador())) {
            return Optional.of("jogador desconectado");
        }
        if (e.agiram().contains(a.jogador())) {
            return Optional.of("já agiu nesta rodada");
        }
        if (a.tipo() == Tipo.CURAR && autor.get().classe() != Classe.CLERIGO) {
            return Optional.of("só o Clérigo pode curar");
        }
        if (a.tipo() == Tipo.CURAR && alvoDaCura(e, a.alvo(), presentes).isEmpty()) {
            return Optional.of("alvo inválido");
        }
        return Optional.empty();
    }

    private static Optional<Personagem> alvoDaCura(Estado e, Classe alvo, Set<String> presentes) {
        return e.personagens().stream()
                .filter(p -> p.classe() == alvo && p.vivo() && presentes.contains(p.id()))
                .findFirst();
    }

    private static Estado atacar(Estado e, Personagem autor) {
        var inimigo = e.inimigo();
        var ferido = new Estado.Inimigo(inimigo.nome(), Math.max(0, inimigo.hp() - autor.ataque()),
                inimigo.hpMax(), inimigo.dano());
        Estado r = e.comInimigo(ferido).comEvento("[GAME] %s causou %d de dano ao %s (HP %d/%d)."
                .formatted(autor.nome(), autor.ataque(), ferido.nome(), ferido.hp(), ferido.hpMax()));
        return ferido.hp() > 0 ? r : derrotarInimigo(r);
    }

    private static Estado derrotarInimigo(Estado e) {
        Estado r = semDefesas(e);
        return new Estado(Fase.BAU, r.andar(), r.rodada(), r.derrotados() + 1, r.personagens(), r.inimigo(),
                r.agiram(), new Bau(Recompensa.paraAndar(r.andar()), null), r.seqEventos(), r.eventos())
                .comEvento("[GAME] " + r.inimigo().nome() + " foi derrotado!")
                .comEvento("[LOCK] Um baú apareceu. Digite abrir para disputá-lo.");
    }

    private static Estado curar(Estado e, Personagem autor, Personagem alvo) {
        Personagem curado = alvo.comHp(Math.min(alvo.hpMax(), alvo.hp() + CURA));
        return e.comPersonagem(curado).comEvento("[GAME] %s curou %s (HP %d/%d)."
                .formatted(autor.nome(), curado.nome(), curado.hp(), curado.hpMax()));
    }

    private static Estado comAgiu(Estado e, String jogador) {
        var agiram = Stream.concat(e.agiram().stream(), Stream.of(jogador)).collect(Collectors.toSet());
        return new Estado(e.fase(), e.andar(), e.rodada(), e.derrotados(), e.personagens(), e.inimigo(), agiram,
                e.bau(), e.seqEventos(), e.eventos());
    }

    private static Estado semDefesas(Estado e) {
        Estado r = e;
        for (Personagem p : e.personagens()) {
            r = r.comPersonagem(p.comDefesa(false));
        }
        return r;
    }
}
