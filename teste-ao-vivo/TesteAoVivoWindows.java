import java.awt.Desktop;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.StringReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.zookeeper.KeeperException;
import org.apache.zookeeper.ZKUtil;
import org.apache.zookeeper.ZooKeeper;

/**
 * Executor nativo para Windows do teste funcional ao vivo.
 * Sobe o Observador, abre a página visual e coordena os processos Ana (A), Bruno (B) e Carla (C).
 */
public class TesteAoVivoWindows {
    private static final String RAIZ = "/dungeonsync";
    private static final int PORTA = 8765;
    private static final Map<String, String> NOMES = Map.of("A", "Ana", "B", "Bruno", "C", "Carla");

    private static Path raizJogo;
    private static Path pastaAoVivo;
    private static Path exec;
    private static Path sessao;
    private static Path roteiroJsonl;
    private static String classpathCompleto;
    private static ZooKeeper zk;

    private static final Map<String, Process> processos = new HashMap<>();
    private static final Map<String, BufferedWriter> entradas = new HashMap<>();
    private static final Map<String, StringBuffer> buffersLog = new HashMap<>();

    private static long passoMs = 1200;
    private static int ok = 0;
    private static int falhas = 0;
    private static int atkA, atkB, atkC;
    private static String donoBau;

    public static void main(String[] args) throws Exception {
        raizJogo = descobrirRaiz();
        pastaAoVivo = raizJogo.resolve("teste-ao-vivo");
        exec = raizJogo.resolve(".local").resolve("ao-vivo");
        sessao = exec.resolve("sessao");
        roteiroJsonl = exec.resolve("roteiro.jsonl");

        Path targetClasses = raizJogo.resolve("target").resolve("classes");
        Path intellijOut = raizJogo.resolve("out").resolve("production");
        StringBuilder cpBuilder = new StringBuilder();
        if (Files.exists(targetClasses)) {
            cpBuilder.append(targetClasses.toAbsolutePath()).append(File.pathSeparator);
        }
        if (Files.exists(intellijOut)) {
            try (var stream = Files.list(intellijOut)) {
                stream.filter(Files::isDirectory)
                        .forEach(dir -> cpBuilder.append(dir.toAbsolutePath()).append(File.pathSeparator));
            }
        }
        cpBuilder.append(System.getProperty("java.class.path"));
        classpathCompleto = cpBuilder.toString();

        Files.createDirectories(sessao);
        Files.writeString(roteiroJsonl, "", StandardCharsets.UTF_8);

        zk = new ZooKeeper("127.0.0.1:2181", 15_000, ev -> {});
        Thread.sleep(1000);

        Thread servidorObs = new Thread(() -> {
            try {
                Observador.main(new String[]{pastaAoVivo.toString(), exec.toString(), String.valueOf(PORTA)});
            } catch (IOException e) {
                e.printStackTrace();
            }
        });
        servidorObs.setDaemon(true);
        servidorObs.start();

        String url = "http://127.0.0.1:" + PORTA + "/";
        System.out.println("Página ao vivo: " + url);
        if (Desktop.isDesktopSupported()) {
            try {
                Desktop.getDesktop().browse(URI.create(url));
            } catch (Exception ignorado) {}
        }
        Thread.sleep(2500);

        Runtime.getRuntime().addShutdownHook(new Thread(TesteAoVivoWindows::encerra));

        try {
            registra("inicio", "", "Teste funcional do DungeonSync (Windows)", "");

            novoJogo("Jogo 1 · Partida de ponta a ponta");
            lobbyEEleicao();
            lockDeClasse();
            barreira();
            controleDeRodada();
            filaFifo();
            lockDoBau();
            progressaoDeAndar();
            falhaDoLider();
            novaPartida();

            novoJogo("Jogo 2 · Falha durante o consumo");
            falhaNoConsumo();

            novoJogo("Jogo 3 · Falha na barreira");
            falhaNaBarreira();

            novoJogo("Jogo 4 · Fim de jogo");
            fimDeJogo();

            encerra();
            registra("fim", "", ok + " verificações passaram, " + falhas + " falharam", falhas == 0 ? "sim" : "nao");
            System.out.printf("%nResultado final: %d passaram, %d falharam.%n", ok, falhas);
            System.out.println("A página continua no ar em " + url + " (encerre o programa ou feche a janela para sair).");
            Thread.currentThread().join();
        } finally {
            encerra();
        }
    }

    private static void lobbyEEleicao() throws Exception {
        cena("Lobby e eleição");
        sobe("A", "B", "C");
        Thread.sleep(2500);
        manda("A", "Ana");
        manda("B", "Bruno");
        manda("C", "Carla");
        ate(6, "Os três terminais mostram Ana como líder", () -> nos3("[ELECTION] Líder: Ana"));
        ate(3, "Um único coordenador: o menor nó de /players é o de Ana", () -> {
            List<String> jogs = filhos(RAIZ + "/players");
            return jogs.size() == 3 && "Ana".equals(dados(RAIZ + "/players/" + jogs.getFirst()));
        });

        cena("Comandos antes da partida");
        manda("A", "pronto");
        ate(3, "pronto sem partida é recusado", () -> tem("A", "Ainda não há partida"));
        manda("B", "abrir");
        ate(3, "abrir sem partida não encontra baú", () -> tem("B", "Não há baú para abrir agora"));
    }

    private static void lockDeClasse() throws Exception {
        cena("Lock de classe");
        juntos("A", "escolher mago", "B", "escolher mago");

        ate(8, "Só um jogador reserva o Mago",
                () -> conta("A", "Você escolheu Mago") + conta("B", "Você escolheu Mago") == 1);
        ate(8, "O outro recebe a recusa",
                () -> tem("A", "Mago já foi escolhido") || tem("B", "Mago já foi escolhido"));

        String perdedorMago = tem("A", "Mago já foi escolhido") ? "A" : "B";
        manda(perdedorMago, "escolher guerreiro");
        ate(6, perdedorMago + " reserva Guerreiro",
                () -> tem(perdedorMago, "Você escolheu Guerreiro"));

        manda("C", "escolher clerigo");
        ate(8, "Partida iniciada nos três terminais", () -> nos3("Partida iniciada"));
        ate(3, "/state em PREPARACAO com três personagens e /ready/andar-1 criado", () -> {
            Properties st = estado();
            String pjs = st.getProperty("personagens", "");
            return "PREPARACAO".equals(st.getProperty("fase"))
                    && !pjs.isEmpty() && pjs.split(",").length == 3
                    && existe(RAIZ + "/ready/andar-1");
        });
        manda("C", "escolher mago");
        ate(3, "escolher depois do início é recusado", () -> tem("C", "As classes estão travadas"));
    }

    private static void barreira() throws Exception {
        cena("Barreira de prontidão");
        manda("A", "pronto");
        manda("B", "pronto");
        nunca(3, "Com 2 de 3 prontos a barreira continua fechada", () -> !"PREPARACAO".equals(campo("fase")));
        manda("B", "pronto");
        ate(3, "Um segundo pronto responde que já está pronto", () -> tem("B", "Você já está pronto"));
        manda("C", "pronto");
        ate(6, "Os três terminais recebem Todos prontos", () -> nos3("[BARRIER] Todos prontos"));
        ate(3, "/state passa a TURNO_JOGADORES, rodada 1",
                () -> "TURNO_JOGADORES".equals(campo("fase")) && "1".equals(campo("rodada")));
    }

    private static void controleDeRodada() throws Exception {
        cena("Controle de rodada");
        atkA = Integer.parseInt(pj("Ana", "ataque"));
        atkB = Integer.parseInt(pj("Bruno", "ataque"));
        atkC = Integer.parseInt(pj("Carla", "ataque"));
        int hpA = Integer.parseInt(pj("Ana", "hpMax"));
        int hpB = Integer.parseInt(pj("Bruno", "hpMax"));

        manda("A", "atacar");
        manda("A", "atacar");
        ate(4, "A segunda ação de Ana é descartada", () -> tem("A", "Ação de Ana descartada: já agiu nesta rodada"));
        ate(3, "O Goblin perde HP uma única vez", () -> String.valueOf(100 - atkA).equals(campo("inimigo.hp")));

        manda("B", "defender");
        manda("C", "curar " + pj("Bruno", "classe").toLowerCase());
        ate(6, "O inimigo ataca e abre a rodada 2", () -> "2".equals(campo("rodada")));
        ate(3, "Dano do inimigo: Ana -12, Bruno defendendo -6, Carla -12", () ->
                String.valueOf(hpA - 12).equals(pj("Ana", "hp"))
                        && String.valueOf(hpB - 6).equals(pj("Bruno", "hp"))
                        && "88".equals(pj("Carla", "hp")));
    }

    private static void filaFifo() throws Exception {
        cena("Fila FIFO");
        int hpG = Integer.parseInt(campo("inimigo.hp"));
        juntos("B", "atacar", "C", "atacar");
        ate(5, "Os dois ataques simultâneos são aplicados uma vez cada",
                () -> String.valueOf(hpG - atkB - atkC).equals(campo("inimigo.hp")));
        ate(3, "O líder consome a fila em ordem crescente", () -> {
            List<String> nums = extrair("A", "Processada (acao-\\d+)");
            if (nums.size() < 2) return false;
            String penultima = nums.get(nums.size() - 2);
            String ultima = nums.getLast();
            return penultima.compareTo(ultima) < 0;
        });

        manda("A", "atacar");
        ate(5, "O Goblin cai: /state em BAU com derrotados=1",
                () -> "BAU".equals(campo("fase")) && "1".equals(campo("derrotados")) && "0".equals(campo("inimigo.hp")));
        ate(3, "Os três terminais anunciam o baú", () -> nos3("Um baú apareceu"));
        manda("B", "defender");
        ate(4, "Ação depois da morte do inimigo é descartada", () -> tem("B", "descartada: fora do turno dos jogadores"));
    }

    private static void lockDoBau() throws Exception {
        cena("Lock do baú");
        juntos("A", "abrir", "B", "abrir");
        ate(6, "Só um jogador abre o baú",
                () -> conta("A", "Você abriu o baú") + conta("B", "Você abriu o baú") == 1);

        String perdedorBau = tem("A", "Você abriu o baú") ? "B" : "A";
        ate(4, "O outro vê que o baú já foi aberto",
                () -> tem(perdedorBau, "O baú já foi aberto por")
                        || tem(perdedorBau, "Não há baú para abrir agora"));

        int antes;
        if (tem("A", "Você abriu o baú")) {
            donoBau = "Ana";
            antes = atkA;
        } else {
            donoBau = "Bruno";
            antes = atkB;
        }
        ate(3, "O prêmio é anunciado uma vez em cada terminal", () ->
                conta("A", "abriu o baú e recebeu") == 1
                        && conta("B", "abriu o baú e recebeu") == 1
                        && conta("C", "abriu o baú e recebeu") == 1);
        ate(3, "O vencedor recebe o bônus da Espada (+10 ATK)",
                () -> String.valueOf(antes + 10).equals(pj(donoBau, "ataque")));
        manda("C", "abrir");
        ate(4, "O terceiro abrir encontra o baú fora de hora", () -> tem("C", "Não há baú para abrir agora"));
    }

    private static void progressaoDeAndar() throws Exception {
        cena("Progressão de andar");
        ate(6, "O líder avança para o Andar 2 (Orc, HP 150) em PREPARACAO", () ->
                "PREPARACAO".equals(campo("fase"))
                        && "2".equals(campo("andar"))
                        && "Orc".equals(campo("inimigo.nome"))
                        && "150".equals(campo("inimigo.hp")));
        ate(3, "Barreira /ready/andar-2 criada e derrotados=1 preservado",
                () -> existe(RAIZ + "/ready/andar-2") && "1".equals(campo("derrotados")));
        ate(3, "Os três terminais anunciam o Andar 2", () -> nos3("Andar 2: Orc (HP 150)"));
    }

    private static void falhaDoLider() throws Exception {
        cena("Falha do líder");
        derruba("A");
        registra("nota", "", "Esperando a sessão de Ana expirar no ZooKeeper", "");
        ate(30, "Bruno assume a liderança em B e C",
                () -> tem("B", "[ELECTION] Líder: Bruno") && tem("C", "[ELECTION] Líder: Bruno"));
        ate(3, "O estado sobrevive à troca no Andar 2: PREPARACAO e derrotados=1", () ->
                "PREPARACAO".equals(campo("fase"))
                        && "2".equals(campo("andar"))
                        && "1".equals(campo("derrotados")));
    }

    private static void novaPartida() throws Exception {
        cena("Nova partida");
        manda("B", "sair");
        manda("C", "sair");
        ate(10, "O lobby esvazia", () -> filhos(RAIZ + "/players").isEmpty());
        ate(3, "A partida anterior continua em /state", () -> existe(RAIZ + "/state"));
        sobe("A");
        Thread.sleep(2500);
        manda("A", "Ana");
        ate(6, "Quem entra no lobby vazio apaga /state, /ready e /queue", () ->
                !existe(RAIZ + "/state")
                        && filhos(RAIZ + "/ready").isEmpty()
                        && filhos(RAIZ + "/queue").isEmpty()
                        && filhos(RAIZ + "/players").size() == 1);
    }

    private static void falhaNoConsumo() throws Exception {
        cena("Preparação rápida");
        passoMs = 700;
        lobbyRapido();
        prontos3();
        passoMs = 1200;

        cena("Falha durante o consumo");
        enviaSemEspera("B", "atacar");
        derruba("A");
        registra("nota", "", "A líder caiu logo depois do envio. Esperando a sessão expirar", "");
        ate(30, "Bruno assume a liderança",
                () -> tem("B", "[ELECTION] Líder: Bruno") && tem("C", "[ELECTION] Líder: Bruno"));
        ate(5, "A ação de Bruno é aplicada uma única vez", () ->
                "65".equals(campo("inimigo.hp"))
                        && conta("C", "Bruno causou") == 1
                        && filhos(RAIZ + "/queue").isEmpty());
        manda("C", "defender");
        ate(6, "A rodada fecha sem esperar Ana", () -> "2".equals(campo("rodada")));
        ate(3, "Ana, desconectada, não sofre dano", () -> "120".equals(pj("Ana", "hp")));
    }

    private static void falhaNaBarreira() throws Exception {
        cena("Preparação rápida");
        passoMs = 700;
        lobbyRapido();
        passoMs = 1200;

        cena("Falha na barreira");
        manda("A", "pronto");
        manda("B", "pronto");
        derruba("C");
        nunca(2, "Logo após a queda, a barreira continua fechada", () -> !"PREPARACAO".equals(campo("fase")));
        registra("nota", "", "Esperando a sessão de Carla expirar no ZooKeeper", "");
        ate(30, "Quando a sessão de Carla expira, a barreira é liberada", () -> "TURNO_JOGADORES".equals(campo("fase")));
        ate(4, "Ana e Bruno recebem Todos prontos",
                () -> tem("A", "[BARRIER] Todos prontos") && tem("B", "[BARRIER] Todos prontos"));
        manda("A", "estado");
        ate(3, "estado marca Carla como desconectada", () -> tem("A", "desconectado"));
    }

    private static void fimDeJogo() throws Exception {
        cena("Preparação rápida");
        passoMs = 700;
        lobbyRapido();
        prontos3();

        cena("Todos defendem até o grupo cair");
        passoMs = 300;
        for (int i = 0; i < 30; i++) {
            if (!"TURNO_JOGADORES".equals(campo("fase"))) break;
            String rodada = campo("rodada");
            for (String p : List.of("A", "B", "C")) {
                String hp = pj(NOMES.get(p), "hp");
                if (!hp.isEmpty() && Integer.parseInt(hp) > 0) {
                    manda(p, "defender");
                }
            }
            espera(6, () -> !rodada.equals(campo("rodada")) || !"TURNO_JOGADORES".equals(campo("fase")));
        }
        passoMs = 1200;
        ate(5, "O último personagem cai e /state passa a FIM", () -> "FIM".equals(campo("fase")));
        ate(5, "Os três terminais mostram o mesmo placar final", () -> nos3("Fim de jogo. Inimigos derrotados: 0"));
    }

    private static void lobbyRapido() throws Exception {
        sobe("A", "B", "C");
        Thread.sleep(2500);
        manda("A", "Ana");
        manda("B", "Bruno");
        manda("C", "Carla");
        manda("A", "escolher guerreiro");
        manda("B", "escolher mago");
        manda("C", "escolher clerigo");
        ate(8, "Partida iniciada nos três terminais", () -> nos3("Partida iniciada"));
    }

    private static void prontos3() throws Exception {
        manda("A", "pronto");
        manda("B", "pronto");
        manda("C", "pronto");
        ate(8, "Todos prontos: rodada 1 aberta",
                () -> "TURNO_JOGADORES".equals(campo("fase")) && "1".equals(campo("rodada")));
    }

    private static void novoJogo(String titulo) throws Exception {
        encerra();
        try {
            ZKUtil.deleteRecursive(zk, RAIZ);
        } catch (KeeperException.NoNodeException ignorado) {}
        if (Files.exists(sessao)) {
            try (var walk = Files.walk(sessao)) {
                walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
            }
        }
        Files.createDirectories(sessao);
        buffersLog.clear();
        registra("jogo", "", titulo, "");
        Thread.sleep(1000);
    }

    private static void cena(String nome) throws InterruptedException {
        registra("cena", "", nome, "");
        Thread.sleep(700);
    }

    private static void sobe(String... jogadores) throws IOException, InterruptedException {
        String javaBin = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
        for (String p : jogadores) {
            Path log = sessao.resolve("out" + p + ".log");
            Files.writeString(log, "", StandardCharsets.UTF_8);
            StringBuffer buf = new StringBuffer();
            buffersLog.put(p, buf);

            Process proc = new ProcessBuilder(
                    javaBin,
                    "-Dfile.encoding=UTF-8",
                    "-Dstdout.encoding=UTF-8",
                    "-Dstderr.encoding=UTF-8",
                    "-cp", classpathCompleto,
                    "dungeonsync.Main")
                    .directory(raizJogo.toFile())
                    .redirectErrorStream(true)
                    .start();

            Thread leitor = new Thread(() -> {
                try (var in = proc.getInputStream();
                     var outArquivo = Files.newOutputStream(log, StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
                    byte[] tmp = new byte[1024];
                    int n;
                    while ((n = in.read(tmp)) != -1) {
                        outArquivo.write(tmp, 0, n);
                        outArquivo.flush();
                        buf.append(new String(tmp, 0, n, StandardCharsets.UTF_8));
                    }
                } catch (IOException ignorado) {}
            });
            leitor.setDaemon(true);
            leitor.start();

            processos.put(p, proc);
            entradas.put(p, new BufferedWriter(new OutputStreamWriter(proc.getOutputStream(), StandardCharsets.UTF_8)));
            Files.writeString(sessao.resolve("pid" + p), String.valueOf(proc.pid()), StandardCharsets.UTF_8);
            registra("processo", p, "iniciado", "");

            Thread.sleep(250);
            if (!proc.isAlive()) {
                System.err.println("=== ERRO AO INICIAR JOGADOR " + p + " ===\n" + buf);
            }
        }
    }

    private static void enviaSemEspera(String p, String cmd) {
        registra("comando", p, cmd, "");
        Process proc = processos.get(p);
        BufferedWriter bw = entradas.get(p);
        if (proc != null && proc.isAlive() && bw != null) {
            try {
                bw.write(cmd);
                bw.newLine();
                bw.flush();
            } catch (IOException ignorado) {}
        }
    }

    private static void manda(String p, String cmd) throws InterruptedException {
        enviaSemEspera(p, cmd);
        Thread.sleep(passoMs);
    }

    private static void juntos(String p1, String cmd1, String p2, String cmd2) throws InterruptedException {
        registra("comando", p1, cmd1, "");
        registra("comando", p2, cmd2, "");
        var f1 = CompletableFuture.runAsync(() -> escreverDireto(p1, cmd1));
        var f2 = CompletableFuture.runAsync(() -> escreverDireto(p2, cmd2));
        CompletableFuture.allOf(f1, f2).join();
        Thread.sleep(passoMs);
    }

    private static void escreverDireto(String p, String cmd) {
        Process proc = processos.get(p);
        BufferedWriter bw = entradas.get(p);
        if (proc != null && proc.isAlive() && bw != null) {
            try {
                bw.write(cmd);
                bw.newLine();
                bw.flush();
            } catch (IOException ignorado) {}
        }
    }

    private static void derruba(String p) {
        registra("processo", p, "kill -9", "");
        Process proc = processos.remove(p);
        entradas.remove(p);
        if (proc != null) {
            proc.destroyForcibly();
        }
    }

    private static void encerra() {
        for (String p : List.of("A", "B", "C")) {
            escreverDireto(p, "sair");
        }
        try { Thread.sleep(800); } catch (InterruptedException ignored) {}
        for (String p : List.of("A", "B", "C")) {
            Process proc = processos.remove(p);
            entradas.remove(p);
            if (proc != null && proc.isAlive()) {
                proc.destroyForcibly();
            }
        }
    }

    private static void ate(int segundos, String desc, Check cond) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(segundos);
        while (System.nanoTime() < limite) {
            try {
                if (cond.test()) {
                    registra("check", "", desc, "sim");
                    ok++;
                    return;
                }
            } catch (Exception ignorado) {}
            Thread.sleep(300);
        }
        registra("check", "", desc, "nao");
        falhas++;
        System.err.println("FALHOU: " + desc);
    }

    private static void nunca(int segundos, String desc, Check cond) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(segundos);
        while (System.nanoTime() < limite) {
            try {
                if (cond.test()) {
                    registra("check", "", desc, "nao");
                    falhas++;
                    System.err.println("FALHOU (condição proibida ocorreu): " + desc);
                    return;
                }
            } catch (Exception ignorado) {}
            Thread.sleep(300);
        }
        registra("check", "", desc, "sim");
        ok++;
    }

    private static void espera(int segundos, Check cond) throws InterruptedException {
        long limite = System.nanoTime() + TimeUnit.SECONDS.toNanos(segundos);
        while (System.nanoTime() < limite) {
            try {
                if (cond.test()) return;
            } catch (Exception ignorado) {}
            Thread.sleep(200);
        }
    }

    private static boolean existe(String caminho) throws Exception {
        return zk.exists(caminho, false) != null;
    }

    private static List<String> filhos(String caminho) throws Exception {
        try {
            List<String> f = new ArrayList<>(zk.getChildren(caminho, false));
            f.sort(Comparator.naturalOrder());
            return f;
        } catch (KeeperException.NoNodeException e) {
            return List.of();
        }
    }

    private static String dados(String caminho) throws Exception {
        try {
            byte[] b = zk.getData(caminho, false, null);
            return b == null ? "" : new String(b, StandardCharsets.UTF_8);
        } catch (KeeperException.NoNodeException e) {
            return "";
        }
    }

    private static Properties estado() throws Exception {
        Properties p = new Properties();
        String d = dados(RAIZ + "/state");
        if (!d.isEmpty()) {
            p.load(new StringReader(d));
        }
        return p;
    }

    private static String campo(String chave) throws Exception {
        return estado().getProperty(chave, "");
    }

    private static String pj(String nome, String attr) throws Exception {
        Properties st = estado();
        for (String k : st.stringPropertyNames()) {
            if (k.startsWith("p.") && k.endsWith(".nome") && nome.equals(st.getProperty(k))) {
                String prefixo = k.substring(0, k.length() - "nome".length());
                return st.getProperty(prefixo + attr, "");
            }
        }
        return "";
    }

    private static String lerLog(String p) {
        StringBuffer buf = buffersLog.get(p);
        return buf != null ? buf.toString() : "";
    }

    private static boolean tem(String p, String trecho) {
        return lerLog(p).contains(trecho);
    }

    private static boolean nos3(String trecho) {
        return tem("A", trecho) && tem("B", trecho) && tem("C", trecho);
    }

    private static int conta(String p, String trecho) {
        String txt = lerLog(p);
        int idx = 0, total = 0;
        while ((idx = txt.indexOf(trecho, idx)) >= 0) {
            total++;
            idx += trecho.length();
        }
        return total;
    }

    private static List<String> extrair(String p, String regex) {
        Matcher m = Pattern.compile(regex).matcher(lerLog(p));
        List<String> res = new ArrayList<>();
        while (m.find()) res.add(m.group(1));
        return res;
    }

    private static synchronized void registra(String tipo, String quem, String texto, String okVal) {
        String json = String.format("{\"t\":%d,\"tipo\":\"%s\",\"quem\":\"%s\",\"texto\":\"%s\",\"ok\":\"%s\"}%n",
                System.currentTimeMillis(), esc(tipo), esc(quem), esc(texto), esc(okVal));
        try {
            Files.writeString(roteiroJsonl, json, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignorado) {}
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }

    private static Path descobrirRaiz() {
        Path atual = Path.of("").toAbsolutePath();
        if (Files.exists(atual.resolve("pom.xml"))) return atual;
        if (atual.getParent() != null && Files.exists(atual.getParent().resolve("pom.xml"))) return atual.getParent();
        return atual;
    }

    @FunctionalInterface
    interface Check {
        boolean test() throws Exception;
    }
}