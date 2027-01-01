package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import java.util.Arrays;

/**
 * latency の判定を割る「基準の仕事」（計画書 §1.6 決定 T・§3.4 の BX-173A）。
 *
 * <p>{@code MemoryAndLatencyGate} の latency の子 JVM は、場面を測る前に同じ JVM でこの仕事を測り、上限は
 * 「場面の 1 フレーム ÷ 基準の仕事 1 回」の比で持つ。セッションごとにずれる機械の速さ（クロック・熱・裏の負荷・混成の CPU の
 * 速い核と省電力の核のどちらに載ったか）を、同じ JVM・同じ時刻の決まった仕事で割って減らすためのもの。旧経路・他エンジンとの比ではない
 * （運用ルール 6）。
 *
 * <p><b>どこまで消えるか</b>（BX-173A の実測。i9-12900K。子 JVM を速い核 4 つ／省電力の核 4 つに縛った交互の測り）: 核の種類のずれは
 * エンジンの 1 フレームが 1.87〜2.03 倍、この仕事が約 1.5 倍で、比は 1.24〜1.32 倍に縮む（約 3 分の 2 が消える）。裏の軽い負荷
 * （4 本の計算）はこの仕事に効かず、エンジンの +20〜33% は比にもほぼ残る（+17〜31%）。この仕事そのものの子 JVM ごとの揺れは ±8%。
 * 比はずれを減らすが消しはしないので、上限の比には実測の 2 倍の幅を置き、性能の主張は今までどおり交互 A/B で行う。
 *
 * <p><b>エンジンに依らない</b>: エンジンの型を 1 つも使わないので、エンジンを速く／遅くしても基準は動かない（使うのは JDK の
 * {@code java.lang}・{@code Arrays#sort(int[])}・正規表現だけ。{@code MemoryAndLatencyGateTest} が確かめる）。JDK の共有の
 * 呼び出し口のうち、エンジンの型が流れる口（{@code HashMap}・{@code Comparator}・{@code List}）は使わない。場面と同じ JVM で回すので、
 * それらの口の型の記録を汚して場面の側の JIT を変えないため（基準は場面の前の、まだ何も持たない JVM で測る）。
 *
 * <p><b>中身</b>: エンジンの 1 フレームの費用の形をまねた 8 つ: 小さなオブジェクトの木を作ってたどる（確保と参照の追跡・
 * 3 種の仮想呼び出し）・整数の開番地の表（照合）・浮動小数の行列の積み（配置の計算）・文字の走査（解析）・整数の並べ替え・
 * 保持したオブジェクトの網をたどる・短命の値の確保・JDK の文字の処理（宣言の読み取り）。重みは、速い核と省電力の核・裏の負荷での
 * 遅れ方がエンジンに近い部分（浮動小数・確保・文字の処理）を重くした。どれも入力が決まっており、戻り値の検査和は毎回同じ（{@link #CHECKSUM}）。
 */
final class ReferenceWork {

    /** {@link #once()} の検査和（入力が決まっているので一定。変えたら基準の比が変わるので、基準の表も測り直す）。 */
    static final long CHECKSUM = -636_827_362_145_728_711L;

    private static final int TREE_NODES = 20_000;
    private static final int TABLE_KEYS = 1 << 15;
    private static final int MATRIX_ROWS = 4_000;
    private static final String TEXT_UNIT = "<li class=\"row-a\" style=\"padding: 4px 8px\">alpha beta 1234 gamma</li>\n";
    private static final int TEXT_REPEAT = 1_500;
    private static final int SORT_SIZE = 15_000;

    private static final char[] TEXT = TEXT_UNIT.repeat(TEXT_REPEAT).toCharArray();

    private ReferenceWork() { }

    /** 基準の仕事を 1 回。戻り値は検査和（JIT が仕事を消さないよう、呼び手が必ず使う）。 */
    static long once() {
        long h = 1469598103934665603L;
        h = mix(h, tree());
        h = mix(h, table());
        h = mix(h, matrix());
        h = mix(h, scan());
        h = mix(h, sort());
        h = mix(h, chase());
        h = mix(h, churn());
        h = mix(h, text());
        h = mix(h, text());
        return h;
    }

    /**
     * 基準の仕事の 1 回の時間（ms）。{@code warmup} 回の後に {@code reps} 回測った中央値。検査和が {@link #CHECKSUM} と
     * 違えば例外（仕事が変わったのに基準の表を測り直していない）。
     */
    static double medianMs(int warmup, int reps) {
        long sink = 0;
        for (int i = 0; i < warmup; i++) sink ^= once();
        double[] ms = new double[reps];
        for (int i = 0; i < reps; i++) {
            long t0 = System.nanoTime();
            long c = once();
            ms[i] = (System.nanoTime() - t0) / 1e6;
            if (c != CHECKSUM) throw new IllegalStateException("基準の仕事の検査和が違う: " + c);
            sink ^= c;
        }
        if (sink == 42) System.out.print(""); // 消されないための読み
        Arrays.sort(ms);
        return (reps & 1) == 1 ? ms[reps / 2] : (ms[reps / 2 - 1] + ms[reps / 2]) / 2.0;
    }

    // ---- 6. 保持したオブジェクトの網を、前の読みに依る読みでたどる（参照の追跡） ----

    private static final int CHASE_CELLS = 600_000; // 約 14 MB。GC は網を参照の順に詰めるので、エンジンの木と同じく読みはおおむね前へ進む
    private static final int CHASE_HOPS = 300_000;

    private static final class Cell {
        Cell next;
        final int a;
        final float b;

        Cell(int a, float b) {
            this.a = a;
            this.b = b;
        }
    }

    /** 網は最初に使うときに 1 回だけ組む（決まった乱数の順に 1 つの輪に繋ぐ。以後は読むだけ）。 */
    private static final class Web {
        static final Cell HEAD = build();

        private static Cell build() {
            Cell[] c = new Cell[CHASE_CELLS];
            for (int i = 0; i < c.length; i++) c[i] = new Cell(i * 7, i * 0.5f);
            int[] order = new int[c.length];
            for (int i = 0; i < order.length; i++) order[i] = i;
            long s = 4242;
            for (int i = order.length - 1; i > 0; i--) {
                s = s * 6364136223846793005L + 1442695040888963407L;
                int j = (int) ((s >>> 33) % (i + 1));
                int t = order[i];
                order[i] = order[j];
                order[j] = t;
            }
            for (int i = 0; i < order.length; i++) c[order[i]].next = c[order[(i + 1) % order.length]];
            return c[0];
        }
    }

    private static long chase() {
        Cell p = Web.HEAD;
        long acc = 0;
        for (int i = 0; i < CHASE_HOPS; i++) {
            acc += p.a + (long) p.b;
            p = p.next;
        }
        return acc;
    }

    // ---- 7. 短命の小さな値を大量に作って捨てる（1 フレームごとに捨てる中間の値の確保） ----

    private static final int CHURN_ITEMS = 150_000;

    private record Piece(int key, float x, float y, int[] words) { }

    private static long churn() {
        Piece[] window = new Piece[256];
        long acc = 0;
        for (int i = 0; i < CHURN_ITEMS; i++) {
            int[] w = new int[4 + (i & 7)];
            w[0] = i;
            w[w.length - 1] = i * 3;
            Piece pc = new Piece(i * 31, i * 0.25f, i * 0.5f, w);
            Piece old = window[i & 255];
            if (old != null) acc += old.key() + old.words()[0] + (long) old.x();
            window[i & 255] = pc;
        }
        return acc;
    }

    // ---- 8. JDK の文字の処理（正規表現・数の読み書き・文字列の組み立て。分岐の多い大きなコードを通る） ----

    private static final java.util.regex.Pattern DECL = java.util.regex.Pattern.compile("([a-z-]+)\\s*:\\s*([^;]+);");
    private static final java.util.regex.Pattern NUM = java.util.regex.Pattern.compile("(-?\\d+(?:\\.\\d+)?)(px|em|%)?");
    private static final String[] DECLS = buildDecls();

    private static String[] buildDecls() {
        String[] d = new String[400];
        for (int i = 0; i < d.length; i++) {
            d[i] = "margin: " + (i % 9) + "px " + (i % 5) + ".5em; color: #" + Integer.toHexString(0x100000 + i * 7919)
                    + "; width: " + (10 + i % 90) + "%; line-height: 1." + (i % 10) + "; font-family: serif;";
        }
        return d;
    }

    private static long text() {
        long acc = 0;
        StringBuilder sb = new StringBuilder(256);
        for (String d : DECLS) {
            java.util.regex.Matcher m = DECL.matcher(d);
            while (m.find()) {
                String name = m.group(1), value = m.group(2).trim();
                java.util.regex.Matcher n = NUM.matcher(value);
                while (n.find()) {
                    double v = Double.parseDouble(n.group(1));
                    String unit = n.group(2);
                    sb.setLength(0);
                    sb.append(name).append('=').append(v * 1.5).append(unit == null ? "" : unit);
                    acc += sb.toString().hashCode();
                }
                if (value.startsWith("#")) acc += Integer.parseInt(value.substring(1), 16);
                acc += name.length();
            }
        }
        return acc;
    }

    // ---- 1. 小さなオブジェクトの木（確保・参照の追跡・3 種の仮想呼び出し） ----

    private abstract static class Node {
        final float x, y;
        Node[] kids;
        int n;

        Node(float x, float y) {
            this.x = x;
            this.y = y;
        }

        void add(Node k) {
            if (kids == null) kids = new Node[4];
            else if (n == kids.length) kids = Arrays.copyOf(kids, n * 2);
            kids[n++] = k;
        }

        abstract float weight();
    }

    private static final class BlockNode extends Node {
        final float w, h;

        BlockNode(float x, float y, float w, float h) {
            super(x, y);
            this.w = w;
            this.h = h;
        }

        @Override float weight() { return w * h * 0.001f; }
    }

    private static final class TextNode extends Node {
        final int len;

        TextNode(float x, float y, int len) {
            super(x, y);
            this.len = len;
        }

        @Override float weight() { return len * 0.5f; }
    }

    private static final class InlineNode extends Node {
        final float pad;

        InlineNode(float x, float y, float pad) {
            super(x, y);
            this.pad = pad;
        }

        @Override float weight() { return pad + 1f; }
    }

    private static long tree() {
        Node root = new BlockNode(0, 0, 800, 600);
        Node[] open = new Node[64];
        open[0] = root;
        int depth = 1;
        int seed = 12345;
        for (int i = 1; i < TREE_NODES; i++) {
            seed = seed * 1103515245 + 12345;
            int kind = (seed >>> 16) % 3;
            float x = (seed >>> 8 & 255), y = i * 0.25f;
            Node k = switch (kind) {
                case 0 -> new BlockNode(x, y, 100 + (seed & 63), 20 + (seed >>> 4 & 15));
                case 1 -> new TextNode(x, y, 1 + (seed >>> 3 & 31));
                default -> new InlineNode(x, y, seed >>> 5 & 7);
            };
            open[depth - 1].add(k);
            if (kind == 0 && depth < open.length) open[depth++] = k;
            else if ((seed >>> 20 & 7) == 0 && depth > 1) depth--;
        }
        return Float.floatToIntBits(walk(root, 0f, 0f));
    }

    private static float walk(Node n, float ox, float oy) {
        float s = n.weight() + (n.x + ox) * 0.0001f + (n.y + oy) * 0.00001f;
        for (int i = 0; i < n.n; i++) s += walk(n.kids[i], ox + n.x, oy + n.y) * 0.5f;
        return s;
    }

    // ---- 2. 整数の開番地の表（照合） ----

    private static long table() {
        int cap = TABLE_KEYS * 2;
        int[] keys = new int[cap];
        int[] vals = new int[cap];
        int k = 7;
        for (int i = 0; i < TABLE_KEYS; i++) {
            k = k * 31 + 0x9E3779B9;
            int key = k | 1;
            int at = (key * 0x9E3779B9) >>> 16 & (cap - 1);
            while (keys[at] != 0 && keys[at] != key) at = (at + 1) & (cap - 1);
            keys[at] = key;
            vals[at] += i;
        }
        long hits = 0;
        k = 7;
        for (int i = 0; i < TABLE_KEYS * 2; i++) {
            k = k * 31 + 0x9E3779B9;
            int key = (i & 1) == 0 ? k | 1 : k & ~1;
            int at = (key * 0x9E3779B9) >>> 16 & (cap - 1);
            while (keys[at] != 0) {
                if (keys[at] == key) {
                    hits += vals[at];
                    break;
                }
                at = (at + 1) & (cap - 1);
            }
        }
        return hits;
    }

    // ---- 3. 浮動小数の行列の積み（配置の計算） ----

    private static long matrix() {
        float[] xs = new float[MATRIX_ROWS], ys = new float[MATRIX_ROWS];
        for (int i = 0; i < MATRIX_ROWS; i++) {
            xs[i] = i * 0.5f;
            ys[i] = (i * 7 % 600) * 0.25f;
        }
        float a = 1f, b = 0f, c = 0f, d = 1f, e = 0f, f = 0f;
        float acc = 0;
        for (int round = 0; round < 160; round++) {
            float ca = 0.9995f, sb = 0.0316f;
            float na = a * ca - b * sb, nb = a * sb + b * ca, nc = c * ca - d * sb, nd = c * sb + d * ca;
            a = na; b = nb; c = nc; d = nd;
            e += 0.5f; f -= 0.25f;
            for (int i = 0; i < MATRIX_ROWS; i++) {
                float px = a * xs[i] + c * ys[i] + e, py = b * xs[i] + d * ys[i] + f;
                xs[i] = px * 0.999f;
                ys[i] = py * 0.999f;
                acc += Math.max(px, py) - Math.min(px, py) * 0.5f;
            }
        }
        return Float.floatToIntBits(acc);
    }

    // ---- 4. 文字の走査（解析） ----

    private static long scan() {
        long tags = 0, words = 0, digits = 0, quoted = 0;
        boolean inTag = false, inQuote = false, inWord = false;
        for (int round = 0; round < 3; round++) {
            for (char ch : TEXT) {
                if (inQuote) {
                    if (ch == '"') inQuote = false;
                    else quoted += ch;
                    continue;
                }
                switch (ch) {
                    case '<' -> { inTag = true; tags++; inWord = false; }
                    case '>' -> { inTag = false; inWord = false; }
                    case '"' -> inQuote = inTag;
                    default -> {
                        boolean letter = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || ch == '-';
                        if (ch >= '0' && ch <= '9') digits += ch - '0';
                        if (letter && !inWord) words++;
                        inWord = letter;
                    }
                }
            }
        }
        return tags * 1_000_003L + words * 10_007L + digits * 101L + quoted;
    }

    // ---- 5. 整数の並べ替え ----

    private static long sort() {
        int[] a = new int[SORT_SIZE];
        int s = 99;
        for (int i = 0; i < SORT_SIZE; i++) {
            s = s * 1664525 + 1013904223;
            a[i] = s >>> 4;
        }
        Arrays.sort(a);
        long h = 0;
        for (int i = 0; i < SORT_SIZE; i += 97) h = h * 31 + a[i];
        return h;
    }

    private static long mix(long h, long v) {
        h ^= v;
        h *= 1099511628211L;
        return h ^ (h >>> 29);
    }

    /**
     * 検査和と 1 回の時間を出す（{@link #CHECKSUM} を決めるときと手元の確かめに使う）。引数 {@code parts} は部分ごとの時間も出す
     * （重みを見直すとき、核の種類・裏の負荷で部分ごとの遅れ方を比べる）。
     */
    public static void main(String[] args) {
        long c = once();
        System.out.println("checksum=" + c + (c == CHECKSUM ? "" : "（CHECKSUM と違う）"));
        if (c == CHECKSUM) System.out.printf(java.util.Locale.ROOT, "medianMs=%.3f%n", medianMs(80, 41));
        if (args.length > 0 && args[0].equals("parts")) {
            long[] t = new long[8];
            for (int r = 0; r < 20; r++) {
                long t0 = System.nanoTime(); tree(); long t1 = System.nanoTime(); table(); long t2 = System.nanoTime(); matrix();
                long t3 = System.nanoTime(); scan(); long t4 = System.nanoTime(); sort(); long t5 = System.nanoTime(); chase(); long t6 = System.nanoTime();
                churn(); long t7 = System.nanoTime(); text(); t[7] += r >= 10 ? System.nanoTime() - t7 : 0;
                if (r >= 10) { t[0] += t1 - t0; t[1] += t2 - t1; t[2] += t3 - t2; t[3] += t4 - t3; t[4] += t5 - t4; t[5] += t6 - t5; t[6] += t7 - t6; }
            }
            System.out.printf(java.util.Locale.ROOT, "parts tree=%.2f table=%.2f matrix=%.2f scan=%.2f sort=%.2f chase=%.2f churn=%.2f text=%.2f%n",
                    t[0] / 1e7, t[1] / 1e7, t[2] / 1e7, t[3] / 1e7, t[4] / 1e7, t[5] / 1e7, t[6] / 1e7, t[7] / 1e7);
        }
    }
}
