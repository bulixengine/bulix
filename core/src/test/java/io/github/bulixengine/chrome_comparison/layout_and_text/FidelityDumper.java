package io.github.bulixengine.chrome_comparison.layout_and_text;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;

import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;

/**
 * 忠実度コーパスをエンジンに通して、ブラウザ側と同じ形式のジオメトリを出す。
 *
 * ブラウザ側（preview/fidelity-dump.html）は同じコーパスを getBoundingClientRect で
 * 同形式に出す。両者を {@code WebFidelityTest} が突き合わせる。
 * 形式は 1 行 1 要素の {@code "<id> <x> <y> <w> <h> <z>"} で、id 属性を持つ要素だけを
 * 文書順に並べる（擬似要素やテキストノードは id を持たないので自然に落ちる）。
 * JSON ではなく行指向にしているのは、パーサを持たずに差分が読めるようにするため。
 *
 * <p>{@code z} は描画順の列。要素の矩形の中心で、その要素より<b>上に描かれている</b>
 * id 付き要素の数（0 = 最前面）。中心が自分に当たらない（大きさ 0・ビューポート外・
 * 祖先の overflow で切られている）ときは -1。ブラウザ側は同じ点で
 * {@code elementsFromPoint} を引き、id 付き要素だけを数える。
 * 全要素の大域的な順位ではなく「重なっている相手との前後」だけを測るのは、
 * 重ならない要素どうしの順序がブラウザから観測できないため。
 */
public final class FidelityDumper {

    /** コーパスのビューポート。ケース側の期待値もこの寸法で書かれている。 */
    static final int VIEWPORT_W = 320;
    static final int VIEWPORT_H = 200;

    private static final String CASE_DIR = "/io/github/bulixengine/preview/fidelity/cases/";
    private static final String CASE_INDEX = "/io/github/bulixengine/preview/fidelity/cases.txt";

    private FidelityDumper() {}

    /** 索引ファイルに並んだケース名。ブラウザ側もこの同じ索引を読む。 */
    public static List<String> caseNames() {
        List<String> names = new ArrayList<>();
        for (String line : readResource(CASE_INDEX).split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) names.add(trimmed);
        }
        return names;
    }

    public static String caseHtml(String caseName) {
        return readResource(CASE_DIR + caseName + ".html");
    }

    /** ケースをレイアウトして、id 付き要素の幾何・スクロール量・計算値を文書順に返す。 */
    public static Map<String, Snapshot> dump(String caseName) {
        // ケースは body の中身として書かれている。ブラウザ側（fidelity-dump.html）と同じく、
        // パーサが html / head / body を暗黙に補う（BX-012。BX-011 まではここで包んでいた）
        Document doc = DocumentLoader.parseDocument(caseHtml(caseName), "", VIEWPORT_W, VIEWPORT_H);
        io.github.bulixengine.core.l2_document.dom.InteractionState state = new io.github.bulixengine.core.l2_document.dom.InteractionState();
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, Map.of(),
                new ScrollState(), FontResolver.FALLBACK, state).scene());

        // 描画順は本番の描画と同じ並べ替えから取る（BX-010 で描画モデルを替えてもこの経路のまま）
        List<TestBoxes.Box> painted = paintOrder(root, TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, java.util.Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState())));

        // ルート箱はパーサが作る合成ノード（html_root）なので、著者が書いた要素だけを拾う。
        // 辿るのは要素ツリー: display: contents の要素は箱を作らないが、ブラウザ側も
        // getBoundingClientRect の 0 矩形として出すので、ダンプからは落とさない
        Set<String> authored = authoredIds(caseHtml(caseName));
        Map<String, TestBoxes.Box> boxes = new LinkedHashMap<>();
        for (TestBoxes.Box child : TestBoxes.elements(root)) collect(child, authored, boxes);

        List<TestBoxes.Box> paintedWithId = new ArrayList<>();
        for (TestBoxes.Box box : painted) {
            if (boxes.containsValue(box)) paintedWithId.add(box);
        }

        List<String> caseProps = declaredProperties(caseHtml(caseName));

        Map<String, Snapshot> snapshots = new LinkedHashMap<>();
        boxes.forEach((id, box) -> snapshots.put(id, createSnapshot(box, paintedWithId, caseProps)));
        // display: contents の要素は箱を作らない。ブラウザは getBoundingClientRect の 0 矩形・描画順 -1 として出すので、同じ形で足す
        for (String id : authored) {
            if (snapshots.containsKey(id)) continue;
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode n = doc.root.getElementById(id);
            io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle cs = n == null ? null : state.computedStyleOf(n);
            if (cs == null || !"contents".equals(cs.get(CssProperty.DISPLAY))) continue;
            Map<String, String> computed = new LinkedHashMap<>();
            computed.put("display", "contents");
            computed.put("position", cs.getOrDefault(CssProperty.POSITION, "static"));
            computed.put("box-sizing", cs.getOrDefault(CssProperty.BOX_SIZING, "content-box"));
            computed.put("overflow", "visible");
            snapshots.put(id, new Snapshot(0, 0, 0, 0, -1, 0, 0, 0, 0, computed));
        }
        return snapshots;
    }

    private static Snapshot createSnapshot(TestBoxes.Box box, List<TestBoxes.Box> paintedWithId, List<String> caseProps) {
        float x = box.x();
        float y = box.y();
        float w = box.w();
        float h = box.h();
        int z = stackDepthAtCenter(box, paintedWithId);

        boolean isInlineNonBfc = box.display() != null && box.display().isInlineLevel() && box.display().inner() == io.github.bulixengine.core.l2_document.box_tree.box_types.Display.Inner.FLOW;
        boolean collapsedTable = box.isCollapsedTable();
        float cw = isInlineNonBfc ? 0 : collapsedTable ? w : Math.max(0, w - box.bL() - box.bR());
        float ch = isInlineNonBfc ? 0 : collapsedTable ? h : Math.max(0, h - box.bT() - box.bB());

        float sw = isInlineNonBfc ? 0 : collapsedTable ? (box.scrollWidth() > 0 ? box.scrollWidth() : w)
                : Math.max(cw, (box.scrollWidth() > 0 ? box.scrollWidth() : w) - box.bL() - box.bR());
        float sh = isInlineNonBfc ? 0 : collapsedTable ? (box.scrollHeight() > 0 ? box.scrollHeight() : h)
                : Math.max(ch, (box.scrollHeight() > 0 ? box.scrollHeight() : h) - box.bT() - box.bB());

        Map<String, String> computed = new LinkedHashMap<>();
        computed.put("display", computeDisplay(box));
        computed.put("position", box.style().getOrDefault(CssProperty.POSITION, "static"));
        computed.put("box-sizing", box.style().getOrDefault(CssProperty.BOX_SIZING, "content-box"));
        computed.put("overflow", computeOverflow(box));

        Set<String> allProps = new LinkedHashSet<>(caseProps);
        String elProps = box.node != null ? box.node.getAttribute("data-fidelity-properties") : null;
        if (elProps != null) {
            for (String p : elProps.split(",")) {
                String trimmed = p.trim().toLowerCase(java.util.Locale.ROOT);
                if (!trimmed.isEmpty()) allProps.add(trimmed);
            }
        }
        for (String p : allProps) {
            if (!computed.containsKey(p)) {
                String val = box.style().typed().cssomProperty(p);
                if (val == null) val = box.style().get(p);
                if (val != null) computed.put(p, val.trim());
            }
        }

        return new Snapshot(x, y, w, h, z, sw, sh, cw, ch, computed);
    }

    private static String computeDisplay(TestBoxes.Box box) {
        String disp = box.style().get(CssProperty.DISPLAY);
        if (disp != null) return disp.trim().toLowerCase(java.util.Locale.ROOT);
        if (box.display() != null) {
            if (box.display().isInlineLevel()) return "inline";
            return "block";
        }
        return "block";
    }

    private static String computeOverflow(TestBoxes.Box box) {
        String ox = box.style().get(CssProperty.OVERFLOW_X);
        String oy = box.style().get(CssProperty.OVERFLOW_Y);
        String o = box.style().get(CssProperty.OVERFLOW);
        if (ox != null && oy != null) {
            return ox.equals(oy) ? ox : ox + " " + oy;
        }
        if (o != null) return o;
        if (ox != null) return ox;
        if (oy != null) return oy;
        return "visible";
    }

    private static void collect(TestBoxes.Box box, Set<String> authored, Map<String, TestBoxes.Box> out) {
        String id = box.node != null ? box.node.getAttribute("id") : null;
        if (id != null && authored.contains(id)) out.putIfAbsent(id, box);
        for (TestBoxes.Box child : TestBoxes.elements(box)) collect(child, authored, out);
    }

    /**
     * ケースの原文に書かれた id。
     *
     * 何が壊れていたか: パーサは id の無い要素にも {@code gen_N} を id 属性として振るため、
     * 属性の有無で拾うと著者が書いていない要素まで数え、描画順の列（z）が
     * ブラウザ側（{@code [id]} は著者の id だけ）とずれた。
     */
    private static Set<String> authoredIds(String html) {
        Set<String> ids = new HashSet<>();
        Matcher m = AUTHORED_ID.matcher(html);
        while (m.find()) ids.add(m.group(1));
        return ids;
    }

    private static final Pattern AUTHORED_ID = Pattern.compile("\\bid\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern CASE_PROPERTIES = Pattern.compile(
            "(?:<meta\\s+name=[\"']fidelity-properties[\"']\\s+content=[\"']([^\"']+)[\"']|<!--\\s*fidelity-properties:\\s*([^>]+)-->)");

    /**
     * ケースの HTML から宣言された追加プロパティのリストを抽出する。
     * ケース全体の meta / コメントに加え、要素ごとの {@code data-fidelity-properties} も読む
     * （ブラウザ側の fidelity-dump.html と同じ 2 経路）。
     */
    public static List<String> declaredProperties(String html) {
        List<String> props = new ArrayList<>();
        Matcher m = CASE_PROPERTIES.matcher(html);
        while (m.find()) addProperties(props, m.group(1) != null ? m.group(1) : m.group(2));

        Matcher element = ELEMENT_PROPERTIES.matcher(html);
        while (element.find()) addProperties(props, element.group(1));
        return props;
    }

    private static void addProperties(List<String> props, String raw) {
        if (raw == null) return;
        for (String p : raw.split(",")) {
            String trimmed = p.trim().toLowerCase(Locale.ROOT);
            if (!trimmed.isEmpty() && !props.contains(trimmed)) props.add(trimmed);
        }
    }

    private static final Pattern ELEMENT_PROPERTIES = Pattern.compile(
            "data-fidelity-properties\\s*=\\s*[\"']([^\"']+)[\"']");

    /** 中心点で自分より後に描かれる（= 上に重なる）id 付き要素の数。当たらなければ -1。 */
    private static int stackDepthAtCenter(TestBoxes.Box box, List<TestBoxes.Box> paintOrder) {
        int index = paintOrder.indexOf(box);
        float cx = box.x() + box.w() / 2f;
        float cy = box.y() + box.h() / 2f;
        if (index < 0 || !hits(box, cx, cy)) return -1;
        int above = 0;
        for (int i = index + 1; i < paintOrder.size(); i++) {
            if (hits(paintOrder.get(i), cx, cy)) above++;
        }
        return above;
    }

    /**
     * 矩形が点を含み、かつビューポート内で、祖先の overflow クリップで切られていないこと。
     * 行に分かれたインラインボックスは断片で当たる（断片の間の隙間には当たらない。ブラウザと同じ）。
     */
    private static boolean hits(TestBoxes.Box box, float px, float py) {
        if (px < 0 || py < 0 || px >= VIEWPORT_W || py >= VIEWPORT_H) return false;
        if (!contains(box.x(), box.y(), box.w(), box.h(), px, py)) return false;
        if (!box.runs().isEmpty()) {
            float opX = box.runsX(), opY = box.runsY();
            if (box.runs().stream().noneMatch(f -> contains(f.x() + opX, f.y() + opY, f.w(), f.h(), px, py))) {
                return false;
            }
        }
        for (TestBoxes.Box a = box.paintParent(); a != null; a = a.paintParent()) {
            String tag = a.tag;
            if ("root".equals(tag) || "html".equals(tag) || "body".equals(tag)) continue;
            if (a.style().overflowX() == io.github.bulixengine.core.l2_document.css.keyword_types.Overflow.VISIBLE
                    && a.style().overflowY() == io.github.bulixengine.core.l2_document.css.keyword_types.Overflow.VISIBLE) continue;
            // クリップは padding box（ボーダーの内側）。描画側の computeChildClipRect と同じ
            if (!contains(a.x() + a.bL(), a.y() + a.bT(), a.w() - a.bL() - a.bR(), a.h() - a.bT() - a.bB(), px, py)) return false;
        }
        return true;
    }

    private static boolean contains(float x, float y, float w, float h, float px, float py) {
        return w > 0 && h > 0 && px >= x && px < x + w && py >= y && py < y + h;
    }

    /** 期待値ファイル（と、ブラウザ側の出力）の読み取り。旧 6 列形式と拡張形式の両方を解釈する。 */
    public static Map<String, Snapshot> parseDump(String text) {
        Map<String, Snapshot> snapshots = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue;
            List<String> parts = splitFields(trimmed);
            if (parts.size() < 6) throw new IllegalArgumentException("ダンプ行の列数が 6 未満: " + trimmed);
            String id = parts.get(0);
            float x = Float.parseFloat(parts.get(1));
            float y = Float.parseFloat(parts.get(2));
            float w = Float.parseFloat(parts.get(3));
            float h = Float.parseFloat(parts.get(4));
            int z = Integer.parseInt(parts.get(5));
            float sw = w, sh = h, cw = w, ch = h;
            Map<String, String> computed = new LinkedHashMap<>();
            for (int i = 6; i < parts.size(); i++) {
                int eq = parts.get(i).indexOf('=');
                if (eq > 0) {
                    String k = parts.get(i).substring(0, eq);
                    String v = parts.get(i).substring(eq + 1);
                    switch (k) {
                        case "sw", "scrollWidth" -> sw = Float.parseFloat(v);
                        case "sh", "scrollHeight" -> sh = Float.parseFloat(v);
                        case "cw", "clientWidth" -> cw = Float.parseFloat(v);
                        case "ch", "clientHeight" -> ch = Float.parseFloat(v);
                        default -> computed.put(k, v);
                    }
                }
            }
            snapshots.put(id, new Snapshot(x, y, w, h, z, sw, sh, cw, ch, computed));
        }
        return snapshots;
    }

    public static String format(Map<String, Snapshot> snapshots) {
        StringBuilder sb = new StringBuilder();
        snapshots.forEach((id, s) -> {
            sb.append(id).append(' ')
                    .append(number(s.x)).append(' ')
                    .append(number(s.y)).append(' ')
                    .append(number(s.w)).append(' ')
                    .append(number(s.h)).append(' ')
                    .append(s.z).append(' ')
                    .append("sw=").append(number(s.scrollWidth)).append(' ')
                    .append("sh=").append(number(s.scrollHeight)).append(' ')
                    .append("cw=").append(number(s.clientWidth)).append(' ')
                    .append("ch=").append(number(s.clientHeight));
            s.computed.forEach((k, v) -> sb.append(' ').append(k).append('=').append(quoteValue(v)));
            sb.append('\n');
        });
        return sb.toString();
    }

    /**
     * 計算値は空白を含む（{@code rgb(10, 20, 30)}・{@code matrix(1, 0, 0, 1, 0, 0)}）。
     * 列の区切りと衝突しないよう、空白・引用符・バックスラッシュを含む値は二重引用符で包む。
     * ブラウザ側（fidelity-dump.html）の {@code formatValue} と同じ規則。
     */
    public static String quoteValue(String value) {
        boolean needsQuotes = value.chars().anyMatch(Character::isWhitespace)
                || value.indexOf('"') >= 0 || value.indexOf('\\') >= 0;
        if (!needsQuotes) return value;
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /** 1 行を、二重引用符の内側の空白を保ったままフィールドに分ける。 */
    public static List<String> splitFields(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean escaped = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
            } else if (inQuotes && c == '\\') {
                escaped = true;
            } else if (c == '"') {
                inQuotes = !inQuotes;
            } else if (!inQuotes && Character.isWhitespace(c)) {
                if (!current.isEmpty()) {
                    fields.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (inQuotes) throw new IllegalArgumentException("閉じていない引用符がある: " + line);
        if (escaped) current.append('\\');
        if (!current.isEmpty()) fields.add(current.toString());
        return fields;
    }

    /** 整数なら小数点を付けずに書く（ブラウザ側の出力と並べて読めるように）。 */
    public static String number(float v) {
        if (v == Math.rint(v)) return Integer.toString((int) v);
        return String.format(Locale.ROOT, "%.2f", v);
    }

    private static String readResource(String path) {
        try (InputStream is = FidelityDumper.class.getResourceAsStream(path)) {
            if (is == null) throw new IllegalStateException("忠実度コーパスのリソースが無い: " + path);
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 幾何・描画順・スクロール量・計算値をすべて保持するスナップショット。 */
    public record Snapshot(
            float x, float y, float w, float h, int z,
            float scrollWidth, float scrollHeight, float clientWidth, float clientHeight,
            Map<String, String> computed
    ) {
        /** 互換用コンストラクタ（幾何と描画順のみ）。 */
        Snapshot(float x, float y, float w, float h, int z) {
            this(x, y, w, h, z, w, h, w, h, Map.of());
        }

        public float field(String name) {
            return switch (name) {
                case "x" -> x;
                case "y" -> y;
                case "w" -> w;
                case "h" -> h;
                case "z" -> z;
                case "scrollWidth", "sw" -> scrollWidth;
                case "scrollHeight", "sh" -> scrollHeight;
                case "clientWidth", "cw" -> clientWidth;
                case "clientHeight", "ch" -> clientHeight;
                default -> throw new IllegalArgumentException("未知の数値フィールド: " + name);
            };
        }

        public String computedValue(String property) {
            return computed.get(property);
        }
    }

    static final String[] NUMERIC_FIELDS = {"x", "y", "w", "h", "z", "scrollWidth", "scrollHeight", "clientWidth", "clientHeight"};
    public static final String[] GEOMETRY_FIELDS = {"x", "y", "w", "h", "z"};
    static final String[] FIELDS = NUMERIC_FIELDS;

    /**
     * 幾何は ±0.5px、スクロール量は ±1.0px、描画順は完全一致。
     */
    public static float tolerance(String field) {
        return switch (field) {
            case "z" -> 0f;
            case "x", "y", "w", "h" -> 0.5f;
            case "scrollWidth", "scrollHeight", "clientWidth", "clientHeight", "sw", "sh", "cw", "ch" -> 1.0f;
            default -> 0f;
        };
    }

    /**
     * 箱を描いた順（箱の節の最初の表示項目の順。項目を持たない箱は含まない）。旧経路の {@code DisplayListBuilder.paintOrder} の代わりに、
     * 描いた結果（表示リスト）から読む。
     */
    private static List<TestBoxes.Box> paintOrder(TestBoxes.Box root, List<TestItem> items) {
        java.util.Map<String, Integer> first = new java.util.HashMap<>();
        for (int i = 0; i < items.size(); i++) first.putIfAbsent(items.get(i).baseId(), i);
        List<TestBoxes.Box> all = new java.util.ArrayList<>();
        collectAll(root, all);
        all.removeIf(b -> b.isAnonymous || b.node == null || !first.containsKey(b.node.getId()));
        all.sort(java.util.Comparator.comparingInt(b -> first.get(b.node.getId())));
        return all;
    }

    private static void collectAll(TestBoxes.Box b, List<TestBoxes.Box> out) {
        out.add(b);
        for (TestBoxes.Box c : b.paintChildren()) collectAll(c, out);
    }
}
