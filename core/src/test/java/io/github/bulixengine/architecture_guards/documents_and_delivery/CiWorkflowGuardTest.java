package io.github.bulixengine.architecture_guards.documents_and_delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * CI のジョブは、決めたリポジトリで開発者本人が起こした実行だけに限る（BX-342B）。条件の合わないジョブは失敗でなく skip になるので、
 * 条件の書き誤りは「何も検査していないのに落ちない」形で現れる。以前の条件は所有者の名前と比べていて、組織が持つリポジトリでは
 * 全てのジョブが飛ばされた。
 */
class CiWorkflowGuardTest {
    private static final Path WORKFLOWS = Path.of(".github/workflows");
    private static final Pattern JOB = Pattern.compile("(?m)^  ([\\w-]+):[ \\t]*$");
    private static final Pattern USES = Pattern.compile("(?m)^\\s*(?:- )?uses:\\s*(\\S+)");

    static List<String> problems(String name, String yaml) {
        List<String> bad = new ArrayList<>();
        String text = yaml.replace("\r\n", "\n").replaceAll("(?m)^\\s*#.*$", "");
        int jobs = text.indexOf("\njobs:\n");
        if (jobs < 0) return List.of(name + ": jobs が無い");
        String body = text.substring(jobs + 7);
        Matcher m = JOB.matcher(body);
        List<Integer> starts = new ArrayList<>();
        List<String> names = new ArrayList<>();
        while (m.find()) {
            starts.add(m.start());
            names.add(m.group(1));
        }
        if (starts.isEmpty()) bad.add(name + ": ジョブが無い");
        for (int i = 0; i < starts.size(); i++) {
            String job = body.substring(starts.get(i), i + 1 < starts.size() ? starts.get(i + 1) : body.length());
            String at = name + "#" + names.get(i);
            int steps = job.indexOf("\n    steps:");
            String head = steps < 0 ? job : job.substring(0, steps);
            if (!head.contains("github.actor_id == '183931123'")) bad.add(at + ": 実行者を限っていない");
            if (!head.contains("github.repository_id == '")) bad.add(at + ": リポジトリを限っていない");
            if (head.contains("repository_owner")) bad.add(at + ": 所有者の名前と比べている（組織のリポジトリで全て飛ばされる）");
            if (!names.get(i).equals("repository") && !head.contains("github.triggering_actor == github.actor")) bad.add(at + ": 再実行した人を限っていない");
        }
        Matcher u = USES.matcher(text);
        while (u.find()) {
            if (!u.group(1).matches("[\\w./-]+@[0-9a-f]{40}")) bad.add(name + ": 固定していないアクション " + u.group(1));
        }
        return bad;
    }

    @Test
    void everyJobIsLimitedToTheKnownRepositoriesAndActor() throws IOException {
        List<String> bad = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> s = Files.list(WORKFLOWS)) {
            files = s.filter(p -> p.toString().endsWith(".yml")).sorted().toList();
        }
        assertTrue(files.size() >= 2, "ワークフローが見つからない: " + files);
        for (Path f : files) bad.addAll(problems(f.getFileName().toString(), Files.readString(f, StandardCharsets.UTF_8)));
        assertEquals(List.of(), bad);
        assertTrue(Files.readString(WORKFLOWS.resolve("build.yml"), StandardCharsets.UTF_8).contains("\n  repository:"),
                "知らないリポジトリで全ジョブが飛ばされたことを知らせるジョブが build.yml にある");
    }

    @Test
    void guardCatchesEachForm() {
        String ok = "on: push\njobs:\n  a:\n    if: github.repository_id == '1' && github.actor_id == '183931123' && github.triggering_actor == github.actor\n"
                + "    steps:\n      - uses: actions/checkout@" + "0".repeat(40) + "\n";
        assertEquals(List.of(), problems("ok", ok));
        assertFalse(problems("owner", ok.replace("== github.actor\n", "== github.repository_owner\n")).isEmpty());
        assertFalse(problems("open", ok.replaceAll("(?m)^    if:.*\n", "")).isEmpty());
        assertFalse(problems("tag", ok.replace("0".repeat(40), "v6")).isEmpty());
        assertFalse(problems("second", ok + "  b:\n    steps:\n      - run: x\n").isEmpty());
    }
}
