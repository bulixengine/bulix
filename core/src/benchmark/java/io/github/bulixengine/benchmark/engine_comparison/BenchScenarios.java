package io.github.bulixengine.benchmark.engine_comparison;

import io.github.bulixengine.benchmark.workloads.Workloads;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.bulixengine.benchmark.engine_comparison.BenchScenario.Backend;
import io.github.bulixengine.benchmark.engine_comparison.BenchScenario.Input;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * Chrome と交互に測る場面の一覧（計画書 BX-331。{@code run-matrix.sh pair} が回す行）。両側が読む文書の本文はここで 1 回だけ作り
 * （{@link #documentText}）、{@link #exportJson} が Chrome 側へ写す。行を足すときは両側の入力の実装（{@link CoreTrial} と
 * {@code chrome-trial.js}）が種類を知っていることを {@code BenchScenariosTest} が確かめる。
 */
public final class BenchScenarios {
    private BenchScenarios() { }

    /** 両側に強制する書体（文書の最初の {@code <style>} の先頭に {@code font-family: … !important} を足す）。 */
    public static final String FONT = "Arial";
    /** 定常の場面の計測の窓（両側で同じフレーム数）。 */
    static final int FRAMES = 300;
    /** 本エンジンの暖機（JIT の安定まで）。 */
    static final int CORE_WARMUP = 600;
    /** Chrome の暖機（文書の読み込み後のフレーム）。 */
    static final int CHROME_WARMUP = 60;
    /** ホイールの値の周期（下へ 3 目盛り・上へ 3 目盛り）。暖機はこの周期 × {@link BenchScenario#WHEEL_EVERY} の倍数にする。 */
    static final List<String> WHEEL_NOTCHES = List.of("1", "1", "1", "-1", "-1", "-1");
    /** ホイールの暖機（両側で同じ。周期 36 フレームの倍数）。 */
    static final int WHEEL_WARMUP = 36 * 5;

    /** 表示の照合の走りの長さと、記録するフレーム（BX-353）。 */
    static final int CHECK_FRAMES = 48;
    static final List<Integer> CHECK_AT = List.of(23, 47);
    /**
     * 照合の既定の許容（BX-353）: 矩形 1 px、升の色の差 32 を超える升が 1% まで。2026-12-18 の開発機（Chrome 159・Arial・40 場面）で決めた:
     * 矩形の差は最大 0.36 px（補間の途中の位置 0.20 px）、升の色の差は書体のヒンティングの違いで文字の多い升が 11〜32、ホイールの途中の
     * フレームだけ 54 の升が 0.3%。場面ごとの例外は {@link #check} で理由とともに書く。
     */
    static final float RECT_PX = 1f;
    static final int CELL_LEVEL = 32;
    static final double CELL_SHARE = 0.01;
    /**
     * varied-list の矩形の許容（BX-353）: 行ごとに文字の大きさが違い {@code line-height: normal} の行の高さの丸め（1/64 px 未満）が行を重ねて
     * 累積し、300 行目（約 21,500 px 下・画面の外）で 3 px 違う。画面の中の行は 0.0 px で揃う。
     */
    static final float VARIED_RECT_PX = 4f;

    private static final List<String> TEXT_VALUES = textValues();
    /** 表・grid・flex の 1 件の文字の値（列の幅を変えない短い文字）。 */
    private static final List<String> CELL_VALUES = List.of("Cell A 0", "Cell B 1", "Cell A 2", "Cell B 3");
    private static final List<String> COLOR_VALUES = List.of("color:#112233", "color:#223344");
    private static final List<String> FONT_SIZE_VALUES = List.of("font-size:16px", "font-size:15px");
    private static final String LIST_HOVER_CSS = "li:hover { background: #eef; }";

    private static final List<BenchScenario> ALL = build();
    private static final List<BenchScenario> WITH_CPU_COPIES = withCpuCopies(ALL);

    /** 全行（登録の順）。開発機の {@code pair} はこの一覧を測る。 */
    public static List<BenchScenario> all() {
        return ALL;
    }

    /**
     * 全行に、GL の場面の CPU 描画の写し（{@link BenchScenario#onCpu}）を足した一覧（低性能 PC で CPU・GPU の両方を測る。BX-353。
     * {@code run-matrix.sh} の {@code PAIR_CPU=all}）。CPU の行が既にある場面は足さない。
     */
    public static List<BenchScenario> withCpuCopies() {
        return WITH_CPU_COPIES;
    }

    /** 測る一覧: 環境変数 {@code PAIR_CPU=all} なら {@link #withCpuCopies}、無ければ {@link #all}（{@code CompareRunMain} が読む）。 */
    public static List<BenchScenario> catalog(boolean cpuCopies) {
        return cpuCopies ? WITH_CPU_COPIES : ALL;
    }

    /** 名前で引く（CPU の写しも引ける）。 */
    public static BenchScenario byId(String id) {
        for (BenchScenario s : WITH_CPU_COPIES) if (s.id().equals(id)) return s;
        throw new IllegalArgumentException("未知の場面: " + id);
    }

    private static List<BenchScenario> withCpuCopies(List<BenchScenario> base) {
        List<BenchScenario> out = new ArrayList<>(base);
        java.util.Set<String> ids = new java.util.HashSet<>();
        for (BenchScenario s : base) ids.add(s.id());
        for (BenchScenario s : base) {
            if (s.backend() != Backend.GL) continue;
            BenchScenario c = s.onCpu();
            if (ids.add(c.id())) out.add(c);
        }
        return List.copyOf(out);
    }

    private static List<BenchScenario> build() {
        List<BenchScenario> out = new ArrayList<>();
        String sc = Workloads.SHOWCASE, ll = "large-list-2000", vl = "varied-list-2000";
        // 主な場面（GL / Chrome の GPU）。§4.6 の hover・スクロール・入力・アニメーション・開く
        out.add(steady(sc, Input.HOVER, Backend.GL, 1f, List.of(".btn@0", ".btn@1"), List.of(), ""));
        out.add(steady(sc, Input.TEXT, Backend.GL, 1f, List.of(".brand-title"), TEXT_VALUES, ""));
        out.add(steady(sc, Input.STYLE, Backend.GL, 1f, List.of(".btn@0"), COLOR_VALUES, ""));
        out.add(steady(sc, Input.RESIZE, Backend.GL, 1f, List.of(), List.of(), ""));
        out.add(open(sc));
        // ポインタは本物の入力なので、見えている行を往復する（画面外の行は指せない）。showcase は 800×600 でスクロールする箱が無いので直接のスクロールの行を置かない
        out.add(steady(ll, Input.HOVER, Backend.GL, 1f, List.of("#item-5", "#item-6"), List.of(), LIST_HOVER_CSS));
        out.add(steady(ll, Input.SCROLL, Backend.GL, 1f, List.of("#scroller"), triangle(4, 400), ""));
        out.add(wheel(ll));
        out.add(steady(ll, Input.TEXT, Backend.GL, 1f, List.of("#item-250"), TEXT_VALUES, ""));
        out.add(steady(ll, Input.CHILD, Backend.GL, 1f, List.of("ul", "#item-250"), List.of(), ""));
        out.add(steady(ll, Input.STYLE, Backend.GL, 1f, List.of("body"), FONT_SIZE_VALUES, "").renamed("fontsize"));
        out.add(steady(ll, Input.RESIZE, Backend.GL, 1f, List.of(), List.of(), ""));
        out.add(steady(vl, Input.SCROLL, Backend.GL, 1f, List.of("#scroller"), triangle(4, 400), ""));
        out.add(wheel(vl));
        out.add(steady(vl, Input.STYLE, Backend.GL, 1f, List.of("body"), COLOR_VALUES, "").renamed("inherited"));
        out.add(steady(vl, Input.CHILD, Backend.GL, 1f, List.of("ul", "#item-250"), List.of(), ""));
        out.add(steady(vl, Input.STYLE, Backend.GL, 1f, List.of("body"), FONT_SIZE_VALUES, "").renamed("fontsize"));
        out.add(steady(vl, Input.RESIZE, Backend.GL, 1f, List.of(), List.of(), ""));
        out.add(steady("animation_test.html", Input.IDLE, Backend.GL, 1f, List.of(), List.of(), ""));
        out.add(open("voidwave.html"));
        // BX-353 の大きな表・grid・flex（計画書 BX-354 の負荷）: 見えている 1 件の文字・hover・見えている行の前の挿入と削除・スクロール・
        // CSSOM の問い（scrollTop を変えてすぐに画面外の行の矩形を読む。BX-352）
        for (String doc : List.of("table-2000", "grid-2000", "flex-2000")) {
            String parent = doc.startsWith(Workloads.TABLE) ? "tbody" : doc.startsWith(Workloads.GRID) ? "#grid" : "#list";
            String text = doc.startsWith(Workloads.TABLE) ? "#item-10 td" : "#item-10";
            out.add(steady(doc, Input.TEXT, Backend.GL, 1f, List.of(text), CELL_VALUES, ""));
            out.add(steady(doc, Input.HOVER, Backend.GL, 1f, List.of("#item-5", "#item-6"), List.of(), ""));
            out.add(steady(doc, Input.CHILD, Backend.GL, 1f, List.of(parent, "#item-10"), List.of(BenchScenario.CLONE), ""));
            out.add(steady(doc, Input.SCROLL, Backend.GL, 1f, List.of("#scroller"), triangle(4, 400), ""));
            out.add(steady(doc, Input.QUERY, Backend.GL, 1f, List.of("#scroller", "#item-300"), triangle(4, 400), ""));
        }
        // §4.5 の CPU 描画の表（Chrome は --disable-gpu）
        out.add(steady(ll, Input.SCROLL, Backend.CPU, 1f, List.of("#scroller"), triangle(4, 400), ""));
        out.add(steady(vl, Input.SCROLL, Backend.CPU, 1f, List.of("#scroller"), triangle(4, 400), ""));
        out.add(steady(sc, Input.HOVER, Backend.CPU, 1f, List.of(".btn@0", ".btn@1"), List.of(), ""));
        out.add(steady(sc, Input.HOVER, Backend.CPU, 2f, List.of(".btn@0", ".btn@1"), List.of(), ""));
        out.add(steady(vl, Input.STYLE, Backend.CPU, 1f, List.of("body"), FONT_SIZE_VALUES, "").renamed("fontsize"));
        List<String> ids = new ArrayList<>();
        for (BenchScenario s : out) {
            if (ids.contains(s.id())) throw new IllegalStateException("場面の名前が重なる: " + s.id());
            ids.add(s.id());
        }
        return List.copyOf(out);
    }

    private static BenchScenario steady(String doc, Input input, Backend be, float dpr, List<String> targets, List<String> values, String css) {
        return new BenchScenario(id(doc, input.name().toLowerCase(), be, dpr), doc, input, be, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, dpr,
                FRAMES, CORE_WARMUP, CHROME_WARMUP, targets, probeFor(doc), values, css, check(doc, CHECK_FRAMES, CHECK_AT));
    }

    private static BenchScenario wheel(String doc) {
        return new BenchScenario(id(doc, "wheel", Backend.GL, 1f), doc, Input.WHEEL, Backend.GL, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, 1f,
                FRAMES, WHEEL_WARMUP, WHEEL_WARMUP, List.of("#scroller"), probeFor(doc), WHEEL_NOTCHES, "", check(doc, CHECK_FRAMES, CHECK_AT));
    }

    /** 開く: 窓は 20 回（各回で文書の解析から最初のフレームまで）。暖機は本エンジンが 50 回、Chrome が 3 回。照合は最初のフレーム。 */
    private static BenchScenario open(String doc) {
        return new BenchScenario(id(doc, "open", Backend.GL, 1f), doc, Input.OPEN, Backend.GL, Workloads.VIEWPORT_W, Workloads.VIEWPORT_H, 1f,
                20, 50, 3, List.of(), probeFor(doc), List.of(), "", check(doc, 1, List.of(0)));
    }

    private static String probeFor(String doc) {
        return Workloads.isList(doc) || Workloads.isContainer(doc) ? "#item-300" : doc.equals(Workloads.SHOWCASE) ? ".btn@0" : "body";
    }

    /** 文書ごとの照合の矩形（見えている要素と、見えていない 1 つ）と既定の許容。 */
    private static BenchScenario.Check check(String doc, int frames, List<Integer> at) {
        List<String> rects;
        if (Workloads.isList(doc)) rects = List.of("#scroller", "#item-1", "#item-5", "#item-6", "#item-12", "#item-300");
        else if (Workloads.isContainer(doc)) rects = List.of("#scroller", "#item-1", "#item-9", "#item-10", "#item-11", "#item-300");
        else if (doc.equals(Workloads.SHOWCASE)) rects = List.of(".btn@0", ".btn@1", ".brand-title", ".product-card@0", ".product-card@3", ".panel@0");
        else if (doc.equals("animation_test.html")) rects = List.of(".lane-linear", ".lane-ease", ".lane-ease-in", ".lane-cubic", ".dir-normal", ".dir-reverse");
        else if (doc.equals("voidwave.html")) rects = List.of(".wrap@0", ".shot-img@0", ".plan-li@0", ".tag@0");
        else rects = List.of("body");
        float rectPx = doc.startsWith(Workloads.VARIED_LIST + "-") ? VARIED_RECT_PX : RECT_PX;
        return new BenchScenario.Check(rects, frames, at, rectPx, CELL_LEVEL, CELL_SHARE);
    }

    private static String id(String doc, String kind, Backend be, float dpr) {
        return doc + "/" + kind + "/" + be.name().toLowerCase() + (dpr == 1f ? "" : "@" + (dpr == (int) dpr ? String.valueOf((int) dpr) : String.valueOf(dpr)));
    }

    /** 0 から {@code range} まで {@code step} ずつ下へ、また 0 まで戻る三角波（1 周期）。 */
    static List<String> triangle(int step, int range) {
        List<String> v = new ArrayList<>();
        for (int y = 0; y < range; y += step) v.add(String.valueOf(y));
        for (int y = range; y > 0; y -= step) v.add(String.valueOf(y));
        return List.copyOf(v);
    }

    private static List<String> textValues() {
        List<String> v = new ArrayList<>();
        for (int k = 0; k < 8; k++) v.add(((k & 1) == 0 ? "Row item A with text " : "Row item B with text ") + k);
        return List.copyOf(v);
    }

    /**
     * 両側が読む文書の本文: {@link Workloads#html} に場面の追加の規則（最初の {@code </style>} の前）と、書体の強制
     * （{@link Workloads#withFont}）を足したもの。本エンジンはこの文字列を、Chrome は {@link #exportJson} が書いた同じ文字列のファイルを読む。
     */
    public static String documentText(BenchScenario s) {
        String html = Workloads.html(s.doc());
        if (!s.extraCss().isEmpty()) {
            int i = html.indexOf("</style>");
            html = i >= 0 ? html.substring(0, i) + " " + s.extraCss() + html.substring(i) : html + "<style>" + s.extraCss() + "</style>";
        }
        html = Workloads.withFont(html, FONT);
        // 本エンジンは常に標準のモードで組む。doctype の無い生成の文書は Chrome では互換モード（quirks）になり、行の高さや
        // 裸の :hover（リンクだけに当たる）が変わって仕事が揃わない（BX-331 の照合で見つけた）ので、無ければ先頭に足す
        return html.stripLeading().regionMatches(true, 0, "<!doctype", 0, 9) ? html : "<!DOCTYPE html>" + html;
    }

    /** 文書の本文の要約（UTF-8 の SHA-256 の先頭 16 桁）。両側の記録の {@code work.docHash}。 */
    public static String hash(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 文書のファイル名（{@code /} を含まない）。 */
    public static String docFile(BenchScenario s) {
        return s.id().replace('/', '_').replace('@', '-') + ".html";
    }

    /**
     * Chrome 側へ写す: {@code dir/scenarios.json}（全行の定義）と、行ごとの文書の本文（{@link #docFile}）。
     * Chrome 側はこの写しだけを読み、場面の規則を自分で持たない。
     */
    public static void exportJson(Path dir, List<BenchScenario> scenarios) throws IOException {
        Files.createDirectories(dir);
        JsonArray arr = new JsonArray();
        for (BenchScenario s : scenarios) {
            String text = documentText(s);
            Files.writeString(dir.resolve(docFile(s)), text, StandardCharsets.UTF_8);
            arr.add(toJson(s, text));
        }
        JsonObject root = new JsonObject();
        root.addProperty("schema", TrialRecord.SCHEMA);
        root.addProperty("wheelNotchPx", BenchScenario.WHEEL_NOTCH_PX);
        root.addProperty("wheelEvery", BenchScenario.WHEEL_EVERY);
        root.addProperty("wheelSettleFrames", BenchScenario.WHEEL_SETTLE_FRAMES);
        root.addProperty("font", FONT);
        root.add("scenarios", arr);
        Files.writeString(dir.resolve("scenarios.json"), new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
    }

    static JsonObject toJson(BenchScenario s, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("id", s.id());
        o.addProperty("doc", s.doc());
        o.addProperty("docFile", docFile(s));
        o.addProperty("docHash", hash(text));
        o.addProperty("input", s.input().name());
        o.addProperty("mode", s.chromeMode());
        o.addProperty("width", s.width());
        o.addProperty("height", s.height());
        o.addProperty("dpr", s.dpr());
        o.addProperty("frames", s.frames());
        o.addProperty("warmup", s.chromeWarmup());
        o.addProperty("probe", s.probe());
        o.addProperty("expectedInputs", s.expectedInputs());
        o.add("targets", strings(s.targets()));
        o.add("values", strings(s.values()));
        JsonObject c = new JsonObject();
        c.add("rects", strings(s.check().rects()));
        c.addProperty("frames", s.check().frames());
        JsonArray at = new JsonArray();
        for (int k : s.check().at()) at.add(k);
        c.add("at", at);
        c.addProperty("cellPx", BenchScenario.Check.CELL_PX);
        o.add("check", c);
        return o;
    }

    private static JsonArray strings(List<String> v) {
        JsonArray a = new JsonArray();
        for (String s : v) a.add(s);
        return a;
    }
}
