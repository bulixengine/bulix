import com.sun.source.tree.MethodTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreeScanner;
import com.sun.source.util.Trees;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.ToolProvider;

/**
 * Git 管理下の本番 Java を構文解析し、本体の表記が一致するメソッドとコンストラクタを TSV に書く。
 * リポジトリ直下で java scripts/code-inspection/FindDuplicateMethods.java build/duplicates.tsv を実行する。
 * 型の解決はしないので、同名の参照先が同じかどうかは呼び出し元も含めて確認する。
 */
class FindDuplicateMethods {
    private record Group(int size, List<String> locations) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("出力先の TSV を指定してください");
        var git = new ProcessBuilder("git", "ls-files", "-z", "*/src/main/java/*.java")
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String paths = new String(git.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (git.waitFor() != 0 || paths.isEmpty()) throw new IllegalStateException("本番 Java の一覧を取得できません");
        List<Path> files = new ArrayList<>();
        for (String name : paths.split("\0")) {
            Path path = Path.of(name);
            try (var reader = Files.newBufferedReader(path)) {
                String first = reader.readLine();
                if (first == null || !first.startsWith("// 生成物")) files.add(path);
            }
        }

        Map<String, Group> groups = new HashMap<>();
        int[] count = {0};
        var compiler = ToolProvider.getSystemJavaCompiler();
        try (var fm = compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            var task = (JavacTask) compiler.getTask(null, fm, diagnostic -> {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) throw new IllegalArgumentException(diagnostic.toString());
            }, List.of("-proc:none"), null, fm.getJavaFileObjectsFromPaths(files));
            var positions = Trees.instance(task).getSourcePositions();
            for (var unit : task.parse()) {
                String file = Path.of("").toAbsolutePath().relativize(Path.of(unit.getSourceFile().toUri()))
                        .toString().replace('\\', '/');
                new TreeScanner<Void, Void>() {
                    @Override public Void visitMethod(MethodTree method, Void unused) {
                        if (method.getBody() != null) {
                            count[0]++;
                            String body = method.getBody().toString();
                            int size = body.replaceAll("\\s+", "").length();
                            if (size >= 40) {
                                long line = unit.getLineMap().getLineNumber(positions.getStartPosition(unit, method));
                                groups.computeIfAbsent(body, k -> new Group(size, new ArrayList<>()))
                                        .locations.add(file + ":" + line + "#" + method.getName());
                            }
                        }
                        return super.visitMethod(method, unused);
                    }
                }.scan(unit, null);
            }
        }
        var matches = groups.values().stream().filter(g -> g.locations.size() > 1)
                .sorted(Comparator.comparingInt(Group::size).reversed().thenComparing(g -> g.locations.getFirst()))
                .toList();
        var rows = new ArrayList<String>();
        rows.add("本体の文字数\t宣言数\t宣言位置（ファイル:行#名前）");
        for (var group : matches) {
            rows.add(group.size + "\t" + group.locations.size() + "\t" + String.join(" | ", group.locations));
        }
        Path output = Path.of(args[0]);
        Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output, String.join("\n", rows) + "\n");
        System.out.printf("%d files, %d bodies, %d groups, %d matching declarations%n",
                files.size(), count[0], matches.size(), matches.stream().mapToInt(g -> g.locations.size()).sum());
    }
}
