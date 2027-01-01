package io.github.bulixengine.architecture_guards;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * コンパイルした 1 つのクラスの、メソッドごとの命令が呼ぶメソッド・読み書きする欄・作る物（BX-372）。{@link ClassRefs}（クラスごとの参照）では
 * 分からない「どのメソッドが」「作るのは初期化のときだけか」を、ソースの綴りに依らずに見る。以前の番人はメソッドの本体や 1 行の文字を固定して
 * いて、本体を別のメソッドへ移すと何も見なくなり、名前を変えるだけで落ちた。
 */
public final class MethodRefs {
    private MethodRefs() {}

    /** {@code REF} は、メソッド参照かラムダの本体（{@code invokedynamic} が結ぶメソッド）。 */
    public enum Kind { CALL, REF, READ, WRITE, NEW, NEW_ARRAY }

    /**
     * 1 つの命令。{@code NEW} の {@code name} は空で {@code owner} が作る型、{@code NEW_ARRAY} の {@code owner} は基本型の番号（{@code int} は 10）、
     * {@code constant} は直前に積んだ整数の定数（無ければ -1）。
     */
    public record Site(Kind kind, String owner, String name, String descriptor, int constant) {
        public String brief() {
            return owner.substring(owner.lastIndexOf('/') + 1).replace('$', '.') + (name.isEmpty() ? "" : "#" + name);
        }
    }

    /** {@code type}（内部名 {@code a/b/C}）のメソッドの名前（多重定義は 1 つに集める）ごとの命令。 */
    public static Map<String, List<Site>> of(Path classesRoot, String type) throws IOException {
        if (Files.isRegularFile(classesRoot)) {
            try (FileSystem jar = FileSystems.newFileSystem(classesRoot)) {
                return of(jar.getPath("/"), type);
            }
        }
        try (InputStream in = Files.newInputStream(classesRoot.resolve(type + ".class"))) {
            return read(in);
        }
    }

    /**
     * {@code entries} から同じクラス {@code type} の中の呼び出しをたどって届くメソッド（ラムダの本体 {@code lambda$名前$番号} は、置いたメソッドから
     * 届くとみなす）。
     */
    public static Set<String> reachable(Map<String, List<Site>> methods, String type, List<String> entries) {
        Set<String> seen = new LinkedHashSet<>();
        Deque<String> work = new ArrayDeque<>(entries);
        while (!work.isEmpty()) {
            String m = work.pop();
            if (!methods.containsKey(m) || !seen.add(m)) continue;
            for (Site s : methods.get(m)) if (s.kind() == Kind.CALL && s.owner().equals(type)) work.push(s.name());
            for (String l : methods.keySet()) if (l.startsWith("lambda$" + m + "$")) work.push(l);
        }
        return seen;
    }

    public static Map<String, List<Site>> read(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        if (in.readInt() != 0xCAFEBABE) throw new IOException("クラスファイルでない");
        in.readInt();
        int count = in.readUnsignedShort();
        String[] utf8 = new String[count];
        int[][] pair = new int[count][];
        for (int i = 1; i < count; i++) {
            int tag = in.readUnsignedByte();
            switch (tag) {
                case 1 -> utf8[i] = in.readUTF();
                case 3, 4 -> in.readInt();
                case 5, 6 -> {
                    in.readLong();
                    i++;
                }
                case 7, 8, 16, 19, 20 -> pair[i] = new int[] {in.readUnsignedShort(), 0};
                case 9, 10, 11, 12, 17, 18 -> pair[i] = new int[] {in.readUnsignedShort(), in.readUnsignedShort()};
                case 15 -> pair[i] = new int[] {in.readUnsignedByte(), in.readUnsignedShort(), 0}; // 3 つ目があるのは MethodHandle だけ
                default -> throw new IOException("知らない定数の種類 " + tag);
            }
        }
        in.skipNBytes(6);
        in.skipNBytes(2L * in.readUnsignedShort());
        for (int n = in.readUnsignedShort(); n > 0; n--) { // 欄
            in.skipNBytes(6);
            skipAttributes(in);
        }
        Map<String, List<Site>> out = new TreeMap<>();
        List<Runnable> bodies = new ArrayList<>(); // 結ぶメソッドの表（BootstrapMethods）は、メソッドの後ろにある
        List<int[]> bootstraps = new ArrayList<>();
        for (int n = in.readUnsignedShort(); n > 0; n--) {
            in.skipNBytes(2);
            List<Site> sites = out.computeIfAbsent(utf8[in.readUnsignedShort()], k -> new ArrayList<>());
            in.skipNBytes(2);
            for (int a = in.readUnsignedShort(); a > 0; a--) {
                boolean code = "Code".equals(utf8[in.readUnsignedShort()]);
                byte[] body = in.readNBytes(in.readInt());
                if (code) bodies.add(() -> scan(body, utf8, pair, bootstraps, sites));
            }
        }
        for (int a = in.readUnsignedShort(); a > 0; a--) {
            boolean table = "BootstrapMethods".equals(utf8[in.readUnsignedShort()]);
            int size = in.readInt();
            if (!table) {
                in.skipNBytes(size);
                continue;
            }
            for (int n = in.readUnsignedShort(); n > 0; n--) {
                in.skipNBytes(2);
                int[] args = new int[in.readUnsignedShort()];
                for (int i = 0; i < args.length; i++) args[i] = in.readUnsignedShort();
                bootstraps.add(args);
            }
        }
        bodies.forEach(Runnable::run);
        return out;
    }

    private static void skipAttributes(DataInputStream in) throws IOException {
        for (int a = in.readUnsignedShort(); a > 0; a--) {
            in.skipNBytes(2);
            in.skipNBytes(in.readInt());
        }
    }

    private static void scan(byte[] attribute, String[] utf8, int[][] pair, List<int[]> bootstraps, List<Site> out) {
        byte[] c = Arrays.copyOfRange(attribute, 8, 8 + u4(attribute, 4));
        int constant = -1;
        for (int pc = 0; pc < c.length; ) {
            int op = c[pc] & 0xFF, next = -1;
            switch (op) {
                case 0x10 -> next = c[pc + 1];
                case 0x11 -> next = (short) u2(c, pc + 1);
                case 0xB2, 0xB4 -> out.add(member(Kind.READ, u2(c, pc + 1), utf8, pair));
                case 0xB3, 0xB5 -> out.add(member(Kind.WRITE, u2(c, pc + 1), utf8, pair));
                case 0xB6, 0xB7, 0xB8, 0xB9 -> out.add(member(Kind.CALL, u2(c, pc + 1), utf8, pair));
                case 0xBA -> {
                    for (int arg : bootstraps.get(pair[u2(c, pc + 1)][0])) {
                        if (pair[arg] != null && pair[arg].length == 3) out.add(member(Kind.REF, pair[arg][1], utf8, pair));
                    }
                }
                case 0xBB -> out.add(new Site(Kind.NEW, utf8[pair[u2(c, pc + 1)][0]], "", "", -1));
                case 0xBC -> out.add(new Site(Kind.NEW_ARRAY, Integer.toString(c[pc + 1]), "", "", constant));
                default -> { }
            }
            constant = next;
            pc += length(c, pc, op);
        }
    }

    private static Site member(Kind kind, int index, String[] utf8, int[][] pair) {
        int[] nt = pair[pair[index][1]];
        return new Site(kind, utf8[pair[pair[index][0]][0]], utf8[nt[0]], utf8[nt[1]], -1);
    }

    private static int u2(byte[] c, int at) {
        return (c[at] & 0xFF) << 8 | c[at + 1] & 0xFF;
    }

    private static int u4(byte[] c, int at) {
        return u2(c, at) << 16 | u2(c, at + 2);
    }

    /** 命令の長さ（JVM 仕様 §6.5）。 */
    private static int length(byte[] c, int pc, int op) {
        if (op == 0xAA || op == 0xAB) { // tableswitch・lookupswitch は 4 の倍数に揃えて置く
            int at = (pc & ~3) + 4;
            int end = op == 0xAA ? at + 12 + 4 * (u4(c, at + 8) - u4(c, at + 4) + 1) : at + 8 + 8 * u4(c, at + 4);
            return end - pc;
        }
        if (op == 0xC4) return (c[pc + 1] & 0xFF) == 0x84 ? 6 : 4; // wide
        if (op == 0x10 || op == 0x12 || op >= 0x15 && op <= 0x19 || op >= 0x36 && op <= 0x3A || op == 0xA9 || op == 0xBC) return 2;
        if (op == 0x11 || op == 0x13 || op == 0x14 || op == 0x84 || op >= 0x99 && op <= 0xA8 || op >= 0xB2 && op <= 0xB8 || op == 0xBB || op == 0xBD
                || op == 0xC0 || op == 0xC1 || op == 0xC6 || op == 0xC7) return 3;
        if (op == 0xC5) return 4;
        return op == 0xB9 || op == 0xBA || op == 0xC8 || op == 0xC9 ? 5 : 1;
    }
}
