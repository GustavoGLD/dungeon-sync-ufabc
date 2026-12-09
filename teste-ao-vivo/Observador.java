import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.StringReader;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.apache.zookeeper.KeeperException;
import org.apache.zookeeper.ZKUtil;
import org.apache.zookeeper.ZooKeeper;
import org.apache.zookeeper.data.Stat;

/** Serve a página do teste ao vivo e, a cada pedido, uma foto do ZooKeeper, dos terminais e do roteiro. */
public class Observador {
    private static final String RAIZ = "/dungeonsync";
    private static final Map<String, String> ARQUIVOS = Map.of(
            "index.html", "text/html; charset=utf-8",
            "pagina.css", "text/css; charset=utf-8",
            "pagina.js", "text/javascript; charset=utf-8");
    private static final List<String> TERMINAIS = List.of("A", "B", "C");

    private static Path pasta;
    private static Path execucao;
    private static ZooKeeper zk;
    private static Process roteiro;

    public static void main(String[] args) throws IOException {
        pasta = Path.of(args[0]);
        execucao = Path.of(args[1]);
        var http = HttpServer.create(new InetSocketAddress("127.0.0.1", Integer.parseInt(args[2])), 0);
        http.createContext("/estado", t -> responder(t, "application/json", foto()));
        http.createContext("/limpar", t -> acao(t, Observador::limpar));
        http.createContext("/iniciar", t -> acao(t, Observador::iniciar));
        http.createContext("/", Observador::arquivo);
        http.start();
    }

    private static void arquivo(HttpExchange t) throws IOException {
        String nome = t.getRequestURI().getPath().equals("/") ? "index.html" : t.getRequestURI().getPath().substring(1);
        if (!ARQUIVOS.containsKey(nome)) {
            t.sendResponseHeaders(404, -1);
            t.close();
            return;
        }
        responder(t, ARQUIVOS.get(nome), Files.readString(pasta.resolve(nome)));
    }

    /** POST com cabeçalho próprio: outro site aberto no navegador não consegue disparar a ação. */
    private static void acao(HttpExchange t, Supplier<String> executar) throws IOException {
        if (!t.getRequestMethod().equals("POST") || !t.getRequestHeaders().containsKey("X-Teste-Ao-Vivo")) {
            t.sendResponseHeaders(403, -1);
            t.close();
            return;
        }
        responder(t, "text/plain; charset=utf-8", executar.get());
    }

    private static void responder(HttpExchange t, String tipo, String corpo) throws IOException {
        byte[] b = corpo.getBytes(StandardCharsets.UTF_8);
        t.getResponseHeaders().set("Content-Type", tipo);
        t.getResponseHeaders().set("Cache-Control", "no-store");
        t.sendResponseHeaders(200, b.length);
        try (var saida = t.getResponseBody()) {
            saida.write(b);
        }
    }

    private static synchronized String iniciar() {
        if (roteiro != null && roteiro.isAlive()) {
            return "já está rodando";
        }
        try {
            roteiro = new ProcessBuilder("bash", pasta.resolve("roteiro.sh").toString()).redirectErrorStream(true)
                    .redirectOutput(execucao.resolve("roteiro.out").toFile()).start();
            return "iniciado";
        } catch (IOException e) {
            return "erro: " + e.getMessage();
        }
    }

    private static synchronized String limpar() {
        try {
            ZKUtil.deleteRecursive(conexao(), RAIZ);
            return "ok";
        } catch (KeeperException.NoNodeException vazio) {
            return "vazio";
        } catch (Exception e) {
            return "erro: " + e;
        }
    }

    private static ZooKeeper conexao() throws IOException {
        if (zk == null || !zk.getState().isAlive()) {
            zk = new ZooKeeper("127.0.0.1:2181", 15_000, evento -> { });
        }
        return zk;
    }

    private static synchronized String foto() {
        var j = new StringJoiner(",", "{", "}").add("\"agora\":" + System.currentTimeMillis());
        try {
            conexao();
            zookeeper(j);
            j.add("\"zk\":true");
        } catch (Exception e) {
            j.add("\"zk\":false").add("\"erro\":" + texto(e.toString()));
        }
        var terminais = new StringJoiner(",", "{", "}");
        TERMINAIS.forEach(p -> terminais.add(texto(p) + ":" + terminal(p)));
        return j.add("\"terminais\":" + terminais)
                .add("\"roteiro\":[" + String.join(",", linhas(execucao.resolve("roteiro.jsonl"))) + "]")
                .add("\"rodando\":" + (roteiro != null && roteiro.isAlive()))
                .toString();
    }

    private static void zookeeper(StringJoiner j) throws Exception {
        var jogadores = new StringJoiner(",", "[", "]");
        for (String id : filhos(RAIZ + "/players")) {
            jogadores.add("{\"id\":" + texto(id) + ",\"nome\":" + texto(dados(RAIZ + "/players/" + id, null)) + "}");
        }
        var classes = new StringJoiner(",", "{", "}");
        for (String c : filhos(RAIZ + "/classes")) {
            classes.add(texto(c) + ":" + texto(dados(RAIZ + "/classes/" + c, null)));
        }
        var prontos = new StringJoiner(",", "{", "}");
        for (String andar : filhos(RAIZ + "/ready")) {
            prontos.add(texto(andar) + ":" + lista(filhos(RAIZ + "/ready/" + andar)));
        }
        var fila = new StringJoiner(",", "[", "]");
        for (String item : filhos(RAIZ + "/queue")) {
            fila.add("{\"id\":" + texto(item) + ",\"acao\":" + propriedades(dados(RAIZ + "/queue/" + item, null)) + "}");
        }
        var stat = new Stat();
        String estado = dados(RAIZ + "/state", stat);
        j.add("\"jogadores\":" + jogadores).add("\"classes\":" + classes).add("\"prontos\":" + prontos)
                .add("\"fila\":" + fila)
                .add("\"estado\":" + (estado == null ? "null" : propriedades(estado)))
                .add("\"versao\":" + (estado == null ? -1 : stat.getVersion()))
                .add("\"locks\":{\"classes\":" + lista(filhos(RAIZ + "/locks/classes"))
                        + ",\"chest\":" + lista(filhos(RAIZ + "/locks/chest")) + "}");
    }

    private static String terminal(String p) {
        Path sessao = execucao.resolve("sessao");
        String pid = linhas(sessao.resolve("pid" + p)).stream().findFirst().orElse("").trim();
        boolean vivo = !pid.isEmpty() && ProcessHandle.of(Long.parseLong(pid)).map(ProcessHandle::isAlive).orElse(false);
        var saida = linhas(sessao.resolve("out" + p + ".log")).stream()
                .filter(l -> !l.contains("SLF4J") && !l.isBlank()).toList();
        return "{\"pid\":" + texto(pid) + ",\"vivo\":" + vivo + ",\"linhas\":" + lista(saida) + "}";
    }

    private static List<String> linhas(Path arquivo) {
        try {
            String conteudo = new String(Files.readAllBytes(arquivo), StandardCharsets.UTF_8);
            return conteudo.isEmpty() ? List.of() : List.of(conteudo.split("\n"));
        } catch (IOException e) {
            return List.of();
        }
    }

    private static List<String> filhos(String caminho) throws Exception {
        try {
            var nomes = new ArrayList<>(zk.getChildren(caminho, false));
            Collections.sort(nomes);
            return nomes;
        } catch (KeeperException.NoNodeException e) {
            return List.of();
        }
    }

    private static String dados(String caminho, Stat stat) throws Exception {
        try {
            byte[] b = zk.getData(caminho, false, stat);
            return b == null ? "" : new String(b, StandardCharsets.UTF_8);
        } catch (KeeperException.NoNodeException e) {
            return null;
        }
    }

    private static String propriedades(String conteudo) throws IOException {
        var p = new Properties();
        p.load(new StringReader(conteudo == null ? "" : conteudo));
        var j = new StringJoiner(",", "{", "}");
        new TreeMap<>(p).forEach((k, v) -> j.add(texto((String) k) + ":" + texto((String) v)));
        return j.toString();
    }

    private static String lista(List<String> itens) {
        var j = new StringJoiner(",", "[", "]");
        itens.forEach(i -> j.add(texto(i)));
        return j.toString();
    }

    private static String texto(String v) {
        if (v == null) {
            return "null";
        }
        var b = new StringBuilder("\"");
        for (char c : v.toCharArray()) {
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> b.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return b.append('"').toString();
    }
}
