import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * 配布用の枝 {@code main} の木を、開発の枝 {@code dev} の 1 つのコミットから作る（決定 CC・BX-251）。JDK と git だけで動く。
 *
 * <pre>
 *   java scripts/release/MakeDistribution.java &lt;コミット&gt; &lt;版&gt; --out &lt;空のディレクトリ&gt;    木を書き出すだけ（組み立てを試す）
 *   java scripts/release/MakeDistribution.java &lt;コミット&gt; &lt;版&gt; --branch main            手元の枝に 1 コミット積む（push はしない）
 * </pre>
 *
 * 入れるのは許す一覧 {@code scripts/release/distribution/files.txt} のファイルと、{@code scripts/release/distribution/main/} の下の {@code main} だけの
 * ファイル。どれも（一覧も）作業木でなく指定したコミットから読むので、手元の未コミットの変更・改行の設定に依らない。変えるのは
 * 3 つだけ: {@code gradle.properties} の {@code engine_version}、文書の中のエンジンの座標の版、配布に無いファイルを指す文書の
 * 相対リンク（{@code dev} の URL へ。{@code dev} にも無ければ止まる）。
 *
 * <p>{@code --branch} は作業木と index に触れずにコミットを作る。元のコミットは {@code dev} の履歴に在るものだけを受け、メッセージに記す。
 */
public final class MakeDistribution {
    static final String LIST = "scripts/release/distribution/files.txt";
    static final String OVERLAY = "scripts/release/distribution/main/";
    static final String BLOB_URL = "https://github.com/bulixengine/bulix/blob/dev/";
    static final String TREE_URL = "https://github.com/bulixengine/bulix/tree/dev/";
    /** 配布に入ってはならない道（一覧を広げすぎたときに止める）。 */
    static final Pattern DEV_ONLY = Pattern.compile("(^|/)dev\\.gradle$|/src/(test|benchmark)/|^core-demo/|^gradle/core-|^docs/plan/");
    private static final Pattern VERSION = Pattern.compile("\\d+\\.\\d+\\.\\d+(-(alpha|beta|rc)\\.\\d+)?");
    /** Markdown のリンク・画像と、HTML のタグの中の href・src（文の中に書いた属性の例は拾わない）。 */
    private static final Pattern LINK = Pattern.compile("(\\]\\()([^)\\s]+)(\\))|(<[a-zA-Z][^<>]*?\\s(?:href|src)=\")([^\"]+)(\")");

    /** 木の 1 つのファイル。{@code blob} は元のコミットの blob の番号（中身を変えたファイルは null）。 */
    record Entry(String mode, byte[] bytes, String blob) {
        Entry with(String text) {
            byte[] b = text.getBytes(StandardCharsets.UTF_8);
            return java.util.Arrays.equals(b, bytes) ? this : new Entry(mode, b, null);
        }
    }

    private final Path repo;

    MakeDistribution(Path repo) {
        this.repo = repo;
    }

    /** 使い方・入力の誤り（1 行を表示して終了コード 1）。 */
    static final class Refused extends RuntimeException {
        Refused(String message) {
            super(message);
        }
    }

    public static void main(String[] args) throws IOException {
        System.setOut(new java.io.PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8));
        try {
            if (args.length != 4) throw new Refused("使い方: MakeDistribution <コミット> <版> (--out <ディレクトリ> | --branch <枝>)");
            MakeDistribution m = new MakeDistribution(Path.of("").toAbsolutePath());
            String commit = m.text("rev-parse", "--verify", "--end-of-options", args[0] + "^{commit}").strip();
            Map<String, Entry> tree = m.tree(commit, args[1]);
            switch (args[2]) {
                case "--out" -> {
                    write(tree, Path.of(args[3]));
                    System.out.println("配布の木 " + tree.size() + " ファイル（" + commit + "・版 " + args[1] + "）: " + Path.of(args[3]).toAbsolutePath());
                }
                case "--branch" -> System.out.println("refs/heads/" + args[3] + " = " + m.commit(tree, commit, args[1], args[3]) + "（"
                        + tree.size() + " ファイル。元 " + commit + "）。push はしていない");
                default -> throw new Refused("知らない引数: " + args[2]);
            }
        } catch (Refused e) {
            System.out.println("止めた: " + e.getMessage());
            System.exit(1);
        }
    }

    // ---- 木を作る ----

    Map<String, Entry> tree(String commit, String version) throws IOException {
        if (!VERSION.matcher(version).matches()) throw new Refused("版は 2.0.0 か 2.0.0-alpha.1 の形: " + version);
        Map<String, String[]> source = listing(commit);
        if (!source.containsKey(LIST)) throw new Refused(commit + " に " + LIST + " が無い");
        String list = new String(blobs(Map.of(LIST, source.get(LIST))).get(LIST).bytes(), StandardCharsets.UTF_8);
        Map<String, String[]> wanted = new TreeMap<>();
        for (String line : list.lines().map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList()) {
            int before = wanted.size();
            source.forEach((path, blob) -> {
                if (line.endsWith("/") ? path.startsWith(line) : path.equals(line)) wanted.put(path, blob);
            });
            if (wanted.size() == before) throw new Refused("許す一覧の行に新しく当たるファイルが無い: " + line);
        }
        List<String> devOnly = wanted.keySet().stream().filter(p -> DEV_ONLY.matcher(p).find()).toList();
        if (!devOnly.isEmpty()) throw new Refused("開発だけのファイルが許す一覧に当たる: " + devOnly);
        source.forEach((path, blob) -> {
            if (!path.startsWith(OVERLAY)) return;
            String to = path.substring(OVERLAY.length());
            if (wanted.put(to, blob) != null) throw new Refused("main だけのファイルが許す一覧のファイルと重なる: " + to);
        });
        Map<String, Entry> tree = blobs(wanted);
        String old = setVersion(tree, version);
        List<String> broken = new ArrayList<>();
        for (Map.Entry<String, Entry> e : tree.entrySet()) {
            String path = e.getKey();
            if (!path.endsWith(".md") && !(path.startsWith("docs/") && path.endsWith(".html"))) continue;
            String text = new String(e.getValue().bytes(), StandardCharsets.UTF_8);
            text = text.replaceAll("(io\\.github\\.bulixengine:bulix-[a-z]+:)" + Pattern.quote(old) + "(?![\\w.-])", "$1" + version);
            text = links(path, text, tree.keySet(), source.keySet(), broken);
            e.setValue(e.getValue().with(text));
        }
        if (!broken.isEmpty()) throw new Refused("dev にも無いファイルへのリンク: " + broken);
        return tree;
    }

    /** gradle.properties の版を置き換え、元の版を返す。 */
    private static String setVersion(Map<String, Entry> tree, String version) {
        Entry e = tree.get("gradle.properties");
        if (e == null) throw new Refused("gradle.properties が許す一覧に無い");
        String text = new String(e.bytes(), StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("(?m)^engine_version=(\\S+)$").matcher(text);
        if (!m.find()) throw new Refused("gradle.properties に engine_version が無い");
        String old = m.group(1);
        text = text.substring(0, m.start(1)) + version + text.substring(m.end(1));
        tree.put("gradle.properties", e.with(text));
        return old;
    }

    /** 配布に無いファイルを指す相対リンクを dev の URL にする。 */
    static String links(String doc, String text, Set<String> kept, Set<String> source, List<String> broken) {
        Matcher m = LINK.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            int g = m.group(2) != null ? 1 : 4;
            String target = m.group(g + 1);
            String url = target;
            if (!target.matches("(?i)[a-z][a-z0-9+.-]*:.*|//.*|#.*")) {
                int cut = indexOfAny(target);
                String path = resolve(doc, cut < 0 ? target : target.substring(0, cut));
                String rest = cut < 0 ? "" : target.substring(cut);
                String dir = path.isEmpty() || path.endsWith("/") ? path : path + "/";
                if (!kept.contains(path) && kept.stream().noneMatch(k -> k.startsWith(dir))) {
                    if (source.contains(path)) url = BLOB_URL + path + rest;
                    else if (source.stream().anyMatch(k -> k.startsWith(dir))) url = TREE_URL + path + rest;
                    else broken.add(doc + " → " + target);
                }
            }
            m.appendReplacement(out, Matcher.quoteReplacement(m.group(g) + url + m.group(g + 2)));
        }
        return m.appendTail(out).toString();
    }

    private static int indexOfAny(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) == '#' || s.charAt(i) == '?') return i;
        return -1;
    }

    /** 文書 {@code doc} からの相対の道を、リポジトリ直下からの道にする。 */
    private static String resolve(String doc, String target) {
        List<String> parts = new ArrayList<>(List.of(doc.split("/")));
        parts.removeLast();
        for (String p : target.split("/")) {
            if (p.equals("..")) {
                if (parts.isEmpty()) return target;
                parts.removeLast();
            } else if (!p.isEmpty() && !p.equals(".")) parts.add(p);
        }
        return String.join("/", parts);
    }

    // ---- 書き出す ----

    static void write(Map<String, Entry> tree, Path out) throws IOException {
        if (Files.exists(out)) {
            try (Stream<Path> s = Files.list(out)) {
                if (s.findAny().isPresent()) throw new Refused("出力先が空でない: " + out);
            }
        }
        for (Map.Entry<String, Entry> e : tree.entrySet()) {
            Path file = out.resolve(e.getKey());
            Files.createDirectories(file.getParent());
            Files.write(file, e.getValue().bytes());
            if (e.getValue().mode().equals("100755")) file.toFile().setExecutable(true);
        }
    }

    /** 枝 {@code branch} の先に、この木のコミットを 1 つ積む（枝が無ければ親なし）。 */
    String commit(Map<String, Entry> tree, String source, String version, String branch) throws IOException {
        String ref = "refs/heads/" + branch;
        if (branch.equals("dev") || run(null, null, "check-ref-format", ref).code() != 0) throw new Refused("配布の枝にできない名前: " + branch);
        if (run(null, null, "merge-base", "--is-ancestor", source, "refs/heads/dev").code() != 0) {
            throw new Refused(source + " は dev の履歴に無い（全件の試験が緑の dev のコミットから作る）");
        }
        if (text("worktree", "list", "--porcelain").lines().anyMatch(("branch " + ref)::equals)) {
            throw new Refused(branch + " を取り出している作業木がある（取り出したままでは作業木とずれる）");
        }
        Result tip = run(null, null, "rev-parse", "--verify", "--quiet", ref + "^{commit}");
        String parent = tip.code() == 0 ? tip.text().strip() : null;
        Path index = Files.createTempFile("bulix-distribution", ".index");
        try {
            Files.delete(index); // git は空のファイルを index と認めない
            Map<String, String> env = Map.of("GIT_INDEX_FILE", index.toString());
            StringBuilder info = new StringBuilder();
            for (Map.Entry<String, Entry> e : tree.entrySet()) {
                String blob = e.getValue().blob();
                String id = blob != null ? blob : ok(run(null, e.getValue().bytes(), "hash-object", "-w", "--stdin")).strip();
                info.append(e.getValue().mode()).append(' ').append(id).append('\t').append(e.getKey()).append('\0');
            }
            ok(run(env, info.toString().getBytes(StandardCharsets.UTF_8), "update-index", "-z", "--index-info"));
            String treeId = ok(run(env, null, "write-tree")).strip();
            String message = "release: Bulix " + version + " の配布の木\n\n- dev の " + source + " から scripts/release/MakeDistribution.java が生成\n\nSource-Commit: "
                    + source + "\n";
            List<String> cmd = new ArrayList<>(List.of("commit-tree", treeId));
            if (parent != null) cmd.addAll(List.of("-p", parent));
            cmd.addAll(List.of("-F", "-"));
            String made = ok(run(null, message.getBytes(StandardCharsets.UTF_8), cmd.toArray(String[]::new))).strip();
            // 作っている間に枝が動いていたら上書きしない（古い値を渡す。枝が無いときは 0 の並び）
            ok(run(null, null, "update-ref", "-m", "distribution " + version, ref, made, parent == null ? "0".repeat(made.length()) : parent));
            return made;
        } finally {
            Files.deleteIfExists(index);
        }
    }

    // ---- git ----

    /** コミットの全ファイル: 道 → {モード, blob}。 */
    private Map<String, String[]> listing(String commit) throws IOException {
        Map<String, String[]> out = new TreeMap<>();
        for (String line : text("ls-tree", "-r", "-z", "--full-tree", commit).split("\0")) {
            int tab = line.indexOf('\t');
            if (tab < 0) continue;
            String[] meta = line.substring(0, tab).split(" ");
            if (meta[1].equals("blob")) out.put(line.substring(tab + 1), new String[]{meta[0], meta[2]});
        }
        return out;
    }

    /** blob の中身をそのままのバイトで読む（改行の変換を通さない）。 */
    private Map<String, Entry> blobs(Map<String, String[]> files) throws IOException {
        StringBuilder ids = new StringBuilder();
        Set<String> unique = new TreeSet<>();
        files.values().forEach(b -> unique.add(b[1]));
        unique.forEach(id -> ids.append(id).append('\n'));
        byte[] all = checked(run(null, ids.toString().getBytes(StandardCharsets.US_ASCII), "cat-file", "--batch"));
        Map<String, byte[]> byId = new HashMap<>();
        for (int at = 0; at < all.length; ) {
            int nl = at;
            while (all[nl] != '\n') nl++;
            String[] head = new String(all, at, nl - at, StandardCharsets.US_ASCII).split(" ");
            if (head.length != 3) throw new IOException("git cat-file: " + String.join(" ", head));
            int size = Integer.parseInt(head[2]);
            byId.put(head[0], java.util.Arrays.copyOfRange(all, nl + 1, nl + 1 + size));
            at = nl + 1 + size + 1;
        }
        Map<String, Entry> out = new TreeMap<>();
        files.forEach((path, b) -> out.put(path, new Entry(b[0], byId.get(b[1]), b[1])));
        return out;
    }

    private record Result(int code, byte[] out) {
        String text() {
            return new String(out, StandardCharsets.UTF_8);
        }
    }

    private String text(String... args) throws IOException {
        return ok(run(null, null, args));
    }

    private static String ok(Result r) throws IOException {
        return new String(checked(r), StandardCharsets.UTF_8);
    }

    private static byte[] checked(Result r) throws IOException {
        if (r.code() != 0) throw new Refused("git が失敗した（" + r.code() + "）");
        return r.out();
    }

    private Result run(Map<String, String> env, byte[] input, String... args) throws IOException {
        List<String> cmd = new ArrayList<>(List.of("git"));
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(repo.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT);
        if (env != null) pb.environment().putAll(env);
        Process p = pb.start();
        // 入力と出力を同時に流す（片方だけ進めると、git の出力が詰まって互いに待つ）
        Thread feed = Thread.ofVirtual().start(() -> {
            try (OutputStream o = p.getOutputStream()) {
                if (input != null) o.write(input);
            } catch (IOException ignored) {
                // git が先に終わった。終了コードで分かる
            }
        });
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        p.getInputStream().transferTo(out);
        try {
            feed.join();
            return new Result(p.waitFor(), out.toByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
