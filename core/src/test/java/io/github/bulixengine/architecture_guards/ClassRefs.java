package io.github.bulixengine.architecture_guards;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * BX-330 ①: 番人を名前・正規表現でなく型の参照で判定するための、コンパイルしたクラスの定数プールの読み手。
 *
 * <p>javac は欄の読み・メソッドの呼び出し・メソッド参照（{@code X::m}）を、受け手の式の静的な型を持ち主にした参照
 * （{@code CONSTANT_Fieldref}・{@code Methodref}・{@code InterfaceMethodref}）として定数プールに書く。局所の名前に受けても、
 * 別のパッケージの補助を通しても、ソースの綴りに依らず持ち主の型で数えられる（以前の番人は {@code node.tag} のような名前の綴りだけを見て、
 * 局所の名前・別名・補助を通した読みを数えなかった。計画書 §1.5 ⑤）。</p>
 *
 * <p>入れ子のクラス（{@code Outer$Inner.class}）は外側のソースのファイルに数える。</p>
 */
public final class ClassRefs {
    private ClassRefs() {}

    /** 定数プールの 1 つの欄・メソッドの参照（{@code owner} は内部名 {@code a/b/C}）。 */
    public record Member(String owner, String name, String descriptor, boolean field) {
        /** {@code C#name}（持ち主の単純名）。 */
        public String brief() {
            return owner.substring(owner.lastIndexOf('/') + 1).replace('$', '.') + "#" + name;
        }
    }

    /**
     * 1 つのクラスファイルが参照する欄・メソッドと型。{@code strings} は定数プールの全ての UTF-8 の定数（記述子・総称の署名・
     * ラムダの型の記述子・文字列の定数を含む。BX-359: 公開 API の型が署名や本体で内部の型を名指すかを、型の参照の外まで見る）。
     */
    public record Refs(Set<Member> members, Set<String> classes, Set<String> strings) {}

    /** {@code :core} の本体のクラスの出力（クラスの根の場所か jar。{@link #scan} はどちらも読む）。 */
    public static Path mainClasses() {
        try {
            return Path.of(EngineContext.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * {@code pkgDir}（{@code io/github/bulixengine/core/l4_paint} の形。下のパッケージも含む）のクラスを、ソースのファイル
     * （{@code core/l4_paint/X.java} の形。{@code io/github/bulixengine/} からの相対）ごとに集めた参照。
     */
    public static Map<String, Refs> scan(Path classesRoot, String pkgDir) throws IOException {
        if (Files.isRegularFile(classesRoot)) {
            // テストは本体を jar で読む（:core の test の classpath）。jar の中を同じ形で歩く
            try (FileSystem jar = FileSystems.newFileSystem(classesRoot)) {
                return scan(jar.getPath("/"), pkgDir);
            }
        }
        Map<String, Refs> out = new TreeMap<>();
        Path dir = classesRoot.resolve(pkgDir);
        if (!Files.isDirectory(dir)) return out;
        List<Path> files;
        try (Stream<Path> s = Files.walk(dir)) {
            files = s.filter(p -> p.toString().endsWith(".class")).sorted().toList();
        }
        for (Path f : files) {
            String rel = classesRoot.relativize(f).toString().replace('\\', '/');
            rel = rel.substring(0, rel.length() - ".class".length());
            int dollar = rel.indexOf('$', rel.lastIndexOf('/'));
            String source = (dollar < 0 ? rel : rel.substring(0, dollar)) + ".java";
            source = source.startsWith("io/github/bulixengine/") ? source.substring("io/github/bulixengine/".length()) : source;
            Refs r;
            try (InputStream in = Files.newInputStream(f)) {
                r = read(in);
            }
            Refs acc = out.computeIfAbsent(source, k -> new Refs(new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>()));
            acc.members.addAll(r.members);
            acc.classes.addAll(r.classes);
            acc.strings.addAll(r.strings);
        }
        return out;
    }

    /** {@code pkgDir}（{@link #scan} と同じ形。下のパッケージも含む）の本体の型の全て（入れ子の型も。初期化はしない）。 */
    public static List<Class<?>> types(String pkgDir) throws IOException {
        Path root = mainClasses();
        if (!Files.isRegularFile(root)) return types(root, pkgDir);
        try (FileSystem jar = FileSystems.newFileSystem(root)) {
            return types(jar.getPath("/"), pkgDir);
        }
    }

    private static List<Class<?>> types(Path root, String pkgDir) throws IOException {
        List<Class<?>> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(root.resolve(pkgDir))) {
            for (Path p : (Iterable<Path>) s.sorted()::iterator) {
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (!rel.endsWith(".class") || rel.endsWith("-info.class")) continue;
                out.add(Class.forName(rel.substring(0, rel.length() - ".class".length()).replace('/', '.'), false, ClassRefs.class.getClassLoader()));
            }
        } catch (ClassNotFoundException e) {
            throw new IOException(e);
        }
        return out;
    }

    /** 1 つのクラスファイルの定数プールを読む。 */
    public static Refs read(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        if (in.readInt() != 0xCAFEBABE) throw new IOException("クラスファイルでない");
        in.readUnsignedShort();
        in.readUnsignedShort();
        int count = in.readUnsignedShort();
        String[] utf8 = new String[count];
        int[] classNameIndex = new int[count];
        int[][] memberRef = new int[count][];
        boolean[] isField = new boolean[count];
        int[][] nameAndType = new int[count][];
        for (int i = 1; i < count; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 3, 4 -> in.readInt();
                case 5, 6 -> {
                    in.readLong();
                    i++;
                }
                case 7 -> classNameIndex[i] = in.readUnsignedShort();
                case 8, 16, 19, 20 -> in.readUnsignedShort();
                case 9, 10, 11 -> {
                    memberRef[i] = new int[] {in.readUnsignedShort(), in.readUnsignedShort()};
                    isField[i] = tag == 9;
                }
                case 12 -> nameAndType[i] = new int[] {in.readUnsignedShort(), in.readUnsignedShort()};
                case 15 -> {
                    in.readUnsignedByte();
                    in.readUnsignedShort();
                }
                case 17, 18 -> in.readInt();
                default -> throw new IOException("知らない定数の種類 " + tag);
            }
        }
        Set<Member> members = new LinkedHashSet<>();
        Set<String> classes = new LinkedHashSet<>();
        Set<String> strings = new LinkedHashSet<>();
        for (int i = 1; i < count; i++) {
            if (utf8[i] != null) strings.add(utf8[i]);
            if (classNameIndex[i] != 0) classes.add(utf8[classNameIndex[i]]);
            if (memberRef[i] != null) {
                String owner = utf8[classNameIndex[memberRef[i][0]]];
                int[] nt = nameAndType[memberRef[i][1]];
                members.add(new Member(owner, utf8[nt[0]], utf8[nt[1]], isField[i]));
            }
        }
        return new Refs(members, classes, strings);
    }

    /** 参照のうち持ち主が {@code ownerPrefixes} のどれかで始まるもの（{@code C#name} の並び）。 */
    static List<String> membersOf(Refs r, List<String> ownerPrefixes) {
        List<String> out = new ArrayList<>();
        for (Member m : r.members) {
            for (String p : ownerPrefixes) {
                if (m.owner.startsWith(p)) {
                    out.add(m.brief());
                    break;
                }
            }
        }
        return out;
    }
}
