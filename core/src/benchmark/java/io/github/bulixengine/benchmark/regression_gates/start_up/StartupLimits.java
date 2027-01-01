package io.github.bulixengine.benchmark.regression_gates.start_up;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 起動の検査の表（基準の公開版と、上限の比）。
 *
 * @param baseVersion 基準の版
 * @param baseSha256  その版の JAR の SHA-256
 * @param rows        文書 → 測る項目ごとの上限
 */
public record StartupLimits(String baseVersion, String baseSha256, Map<String, List<Row>> rows) {
    private static final Path PATH = Path.of("core/src/benchmark/baselines/start-up.txt");

    /** 1 行の検査: 測る項目 {@code metric}（{@link StartupProbe} の出力の名前）と、上限の比。 */
    public record Row(String metric, double limit) { }

    public static StartupLimits read() throws IOException {
        String version = "", sha = "";
        Map<String, List<Row>> rows = new LinkedHashMap<>();
        for (String line : Files.readAllLines(PATH)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] f = line.trim().split("\\s+");
            if (f[0].equals("base")) {
                version = f[1];
                sha = f[2];
            } else {
                rows.computeIfAbsent(f[0], k -> new ArrayList<>()).add(new Row(f[1], Double.parseDouble(f[2])));
            }
        }
        return new StartupLimits(version, sha, rows);
    }

    /** {@code version} の JAR が記録と同じバイトか（記録の無い版は見ない）。違えば投げる。 */
    public void requireSameJar(String version, Path jar) throws IOException {
        if (version.equals(baseVersion) && !baseSha256.equals(sha256(jar))) throw new IllegalStateException("基準の JAR が記録と違う: " + jar);
    }

    private static String sha256(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
