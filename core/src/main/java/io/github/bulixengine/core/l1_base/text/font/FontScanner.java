package io.github.bulixengine.core.l1_base.text.font;

import io.github.bulixengine.core.l1_base.text.font.SystemFonts.Face;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FaceMetrics;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontVariations;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;
import io.github.bulixengine.core.l1_base.text.font.font_file.SfntFont;
import io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding.Woff;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * OS の書体フォルダを走査し、書体ファイルを 1 つずつ純 Java の sfnt の読み手で開いて {@link Face} の一覧を作る
 * （Windows の 500 ファイル程度で 250〜400 ms）。結果は {@link FontCatalog} がディスクへ書き、次の起動では
 * フォルダが変わっていなければ走査を飛ばす。
 *
 * <p>走査の結果は、一覧と一緒に「中身を列挙したフォルダとその更新時刻」を返す。フォルダの更新時刻は中の項目の
 * 追加・削除・改名で変わるので、目録が古いかどうかを全ファイルを開かずに判定できる（fontconfig のキャッシュと同じ判定）。
 */
public final class FontScanner {

    /** フォルダを掘る深さ（根を 0 として、この深さの項目までを見る）。 */
    static final int MAX_DEPTH = 4;

    /**
     * 走査の規則の版。面の読み方（ファミリ名・太さ・可変フォントの扱い）を変えたら上げる。
     * 目録はこの版が一致するときだけ使う。
     */
    static final int RULES_VERSION = 2;

    private FontScanner() { }

    /**
     * 中身を列挙したフォルダとその更新時刻（ナノ秒、フォルダが無ければ {@link #MISSING}）。
     * 根のフォルダは無くても記録する（後で作られたら目録を捨てる）。
     */
    public record DirStamp(Path dir, long modified) {}

    /** フォルダが無いときの {@link DirStamp#modified}。 */
    public static final long MISSING = Long.MIN_VALUE;

    /** 走査の結果。{@code faces} は根の順、根の中はパスの昇順（同じ入力なら毎回同じ順）。 */
    public record Result(List<Face> faces, List<DirStamp> dirs) {
        public Result {
            faces = List.copyOf(faces);
            dirs = List.copyOf(dirs);
        }
    }

    /** OS ごとの書体フォルダ（利用者ごとの書体フォルダを含む）。 */
    public static List<Path> defaultDirectories() {
        List<Path> dirs = new ArrayList<>();
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String home = System.getProperty("user.home", "");
        if (os.contains("win")) {
            String windir = System.getenv().getOrDefault("WINDIR", "C:\\Windows");
            dirs.add(Path.of(windir, "Fonts"));
            String local = System.getenv("LOCALAPPDATA");
            if (local != null) dirs.add(Path.of(local, "Microsoft", "Windows", "Fonts"));
        } else if (os.contains("mac")) {
            dirs.add(Path.of("/System/Library/Fonts"));
            dirs.add(Path.of("/Library/Fonts"));
            dirs.add(Path.of(home, "Library", "Fonts"));
        } else {
            dirs.add(Path.of("/usr/share/fonts"));
            dirs.add(Path.of("/usr/local/share/fonts"));
            dirs.add(Path.of(home, ".fonts"));
            dirs.add(Path.of(home, ".local", "share", "fonts"));
        }
        return dirs;
    }

    /** フォルダ（下位フォルダを含む）の書体ファイルをすべて読む。読めないファイル・フォルダは飛ばす。 */
    public static Result scan(List<Path> roots) {
        List<Face> faces = new ArrayList<>();
        List<DirStamp> dirs = new ArrayList<>();
        for (Path root : roots) {
            if (!Files.isDirectory(root)) {
                dirs.add(new DirStamp(root, MISSING));
                continue;
            }
            List<Path> files = new ArrayList<>();
            walk(root, files, dirs);
            Collections.sort(files);
            for (Path p : files) readFile(p, faces);
        }
        return new Result(faces, dirs);
    }

    /** {@code dir} の今の更新時刻（{@link DirStamp#modified} と同じ単位）。フォルダでなければ {@link #MISSING}。 */
    static long stamp(Path dir) {
        try {
            BasicFileAttributes a = Files.readAttributes(dir, BasicFileAttributes.class);
            return a.isDirectory() ? nanos(a.lastModifiedTime()) : MISSING;
        } catch (IOException | RuntimeException e) {
            return MISSING;
        }
    }

    /** ファイル（フォルダでなくてよい）の今の更新時刻。読めなければ {@link #MISSING}。 */
    static long fileStamp(Path file) {
        try {
            return nanos(Files.getLastModifiedTime(file));
        } catch (IOException | RuntimeException e) {
            return MISSING;
        }
    }

    private static long nanos(FileTime t) {
        java.time.Instant i = t.toInstant();
        return Math.addExact(Math.multiplyExact(i.getEpochSecond(), 1_000_000_000L), i.getNano());
    }

    private static void walk(Path root, List<Path> files, List<DirStamp> dirs) {
        try {
            Files.walkFileTree(root, EnumSet.noneOf(java.nio.file.FileVisitOption.class), MAX_DEPTH,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                            // 列挙の前に時刻を採る。列挙の後に足されたファイルは、次の起動で時刻の違いとして見つかる
                            dirs.add(new DirStamp(dir, nanos(attrs.lastModifiedTime())));
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            if (!attrs.isDirectory() && isFontFile(file)) files.add(file);
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            return FileVisitResult.CONTINUE; // 読めない項目は無いものとして扱う
                        }
                    });
        } catch (IOException | RuntimeException e) {
            // 根が読めなければ、その根の書体は無いものとして扱う（それまでに集めた分は使う）
        }
    }

    private static boolean isFontFile(Path p) {
        String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
        return n.endsWith(".ttf") || n.endsWith(".otf") || n.endsWith(".ttc") || n.endsWith(".otc");
    }

    // ---- 1 ファイルの読み取り

    private static void readFile(Path path, List<Face> out) {
        FontData data;
        int count;
        try {
            data = FontData.map(path);
            data = Woff.toSfnt(data);
            count = SfntFont.faceCount(data);
        } catch (IOException | MalformedFontException e) {
            return; // 読めないファイルは無いものとして扱う
        }
        for (int i = 0; i < count; i++) {
            try {
                SfntFont font = SfntFont.open(data, i);
                if (font != null) readFace(path, i, font, out);
            } catch (MalformedFontException e) {
                // 壊れた面は飛ばす
            }
        }
    }

    private static void readFace(Path path, int index, SfntFont font, List<Face> out) {
        if (!font.usable()) return;
        String family = font.familyName();
        Set<String> names = font.names().familyNames(family);
        if (names.isEmpty()) return;
        FaceMetrics m = font.metrics;
        int weight = m.hasOs2 ? m.weightClass : 400;
        if (weight < 1 || weight > 1000) weight = 400;
        int widthClass = m.hasOs2 ? m.widthClass : 5;
        boolean italic = m.italic();
        String display = family + " " + font.styleName();
        if (addNamedInstances(path, index, font, names, family, widthClass, italic, out)) return;
        out.add(new Face(path, index, names, display, weight, italic, widthClass));
    }

    /**
     * 可変フォントは名前付きインスタンス（Thin〜Black）を別々の面として載せる。
     * Chrome（Windows）も可変フォントをこの単位で照合する（600 を指定しても SemiBold が無ければ Bold になる）。
     */
    private static boolean addNamedInstances(Path path, int index, SfntFont font, Set<String> names, String family,
                                             int widthClass, boolean italic, List<Face> out) {
        List<FontVariations.Axis> axes = FontVariations.axes(font.face());
        List<FontVariations.Instance> instances = FontVariations.instances(font.face());
        if (axes.isEmpty() || instances.isEmpty()) return false;
        int wghtAxis = -1, italAxis = -1;
        for (int a = 0; a < axes.size(); a++) {
            if (axes.get(a).tag() == TAG_WGHT) wghtAxis = a;
            if (axes.get(a).tag() == TAG_ITAL) italAxis = a;
        }
        for (int s = 0; s < instances.size(); s++) {
            float[] coords = instances.get(s).coords();
            int weight = wghtAxis >= 0 && wghtAxis < coords.length ? Math.round(coords[wghtAxis]) : 400;
            boolean instItalic = italic || (italAxis >= 0 && italAxis < coords.length && coords[italAxis] >= 1f);
            out.add(new Face(path, ((long) (s + 1) << 16) | index, names, family + " #" + (s + 1), weight, instItalic, widthClass));
        }
        return true;
    }

    private static final int TAG_WGHT = FontData.tag("wght");
    private static final int TAG_ITAL = FontData.tag("ital");
}
