package io.github.bulixengine.core.l3_layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxDivision;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * 子の塊（{@link BoxChildren#CHUNK} 個ずつの並び）の切れ目は編集の履歴で決まるので、どこで切っても同じ配置になる（BX-390。不具合 14）。
 * 同じ箱の木を、いつもの分け方・1 個ずつ・乱数の長さの 3 通りに切って組み、全ての箱と行の位置を比べる。
 *
 * <p>以前は 2 つの所で違った。①flex の余りを割った 1 つ分が 1/64 px の格子から外れ、塊の上端（丸めない累積）と塊の中の位置（丸めた値）の和が
 * 切れ目で変わった。②塊の頭にある流れの外の箱の静的位置が、前の塊の終わりの余白を飛ばして上がった（編集しなくても 33 個目の子で起きた）。</p>
 */
class ChunkDivisionTest {
    private static final int W = 397, H = 600;

    private static LayoutFragment lay(io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode boxes) {
        return new FragmentLayout(FormattingEngines.session(FontResolver.FALLBACK)).layout(boxes, W, H);
    }

    /** 文書を 3 通りに切って比べ、違えば最初の違いの行を返す（同じなら null）。 */
    private static String difference(String html, long seed) {
        SpikeView v = new SpikeView(html, W, H);
        v.frame();
        List<String> usual = SpikeView.dump(lay(BoxDivision.divide(v.boxRoot(), () -> BoxChildren.CHUNK)));
        Random r = new Random(seed);
        for (IntSupplier sizes : List.<IntSupplier>of(() -> 1, () -> 1 + r.nextInt(4))) {
            List<String> divided = SpikeView.dump(lay(BoxDivision.divide(v.boxRoot(), sizes)));
            if (usual.equals(divided)) continue;
            for (int i = 0; i < Math.min(usual.size(), divided.size()); i++) {
                if (!usual.get(i).equals(divided.get(i))) return usual.get(i).trim() + " | " + divided.get(i).trim();
            }
            return usual.size() + " 行 | " + divided.size() + " 行";
        }
        return null;
    }

    private static void allSame(Map<String, String> docs) {
        Map<String, String> bad = new ConcurrentHashMap<>();
        docs.entrySet().parallelStream().forEach(e -> {
            String d = difference(e.getValue(), e.getKey().hashCode());
            if (d != null) bad.put(e.getKey(), d);
        });
        assertTrue(bad.isEmpty(), bad.size() + " / " + docs.size() + " 文書の配置が塊の切れ目で変わる: " + new TreeMap<>(bad).entrySet().stream().limit(8).toList());
    }

    /** 余りを割り切れない大きさで、flex・grid の全ての揃えと項目の形を組み合わせる。 */
    @Test
    void sharesOfFreeSpaceDoNotDependOnTheDivision() {
        String[] boxes = {"flex;flex-wrap:wrap;height:101px", "flex;flex-wrap:wrap-reverse;height:101px", "flex;flex-direction:column;height:101px",
                "flex;flex-direction:column-reverse;height:101px", "flex;flex-direction:column;flex-wrap:wrap;height:101px", "flex;flex-wrap:wrap",
                "grid;grid-template-columns:1fr 1fr;height:101px", "grid;grid-template-columns:1fr 1fr 1fr;grid-auto-rows:33.33%;height:101px",
                "grid;grid-template-columns:1fr 1fr;grid-auto-rows:1fr;height:101px"};
        String[] items = {"width:90px", "width:90px;flex:1", "width:90px;font-size:17px;align-self:baseline", "width:90px;margin:auto",
                "width:90px;line-height:1.37;font-size:11.3px;padding:.7px 1.3px"};
        Map<String, String> docs = new TreeMap<>();
        for (String box : boxes) {
            for (String align : new String[]{"normal", "center", "end", "space-between", "space-around", "space-evenly", "stretch"}) {
                for (String item : items) {
                    for (int n : new int[]{3, 4, 7}) {
                        StringBuilder sb = new StringBuilder("<style>body{margin:0;font-size:13px}</style><div style='width:200px;gap:2px;display:").append(box)
                                .append(";align-content:").append(align).append(";justify-content:").append(align).append("'>");
                        for (int i = 0; i < n; i++) sb.append("<div style='").append(item).append(i % 3 == 1 ? ";padding-top:1.3px'>x" : "'>x").append(i).append("</div>");
                        docs.put(box + " | " + align + " | " + item + " | " + n, sb.append("</div><p>after</p>").toString());
                    }
                }
            }
        }
        allSame(docs);
    }

    /** ブロックの流れの頭・間・終わりに、流れの外の箱・素通しの箱・余白・高さ 0 の独立した箱を並べる全ての順（長さ 4）。 */
    @Test
    void marginsAcrossTheDivisionReachEveryKindOfChild() {
        String[] kinds = {"<p>t</p>", "<div class=o></div>", "<div style='margin:7px 0 -3px'></div>", "<div style='margin-top:9px'><div class=o></div></div>",
                "<div style='height:0;overflow:hidden;margin-bottom:5px'></div>", "<div style='margin:-6px 0 11px;height:4px'></div>"};
        Map<String, String> docs = new TreeMap<>();
        int n = kinds.length;
        for (int code = 0; code < n * n * n * n; code++) {
            String kids = kinds[code % n] + kinds[code / n % n] + kinds[code / n / n % n] + kinds[code / n / n / n];
            for (String edge : new String[]{"", "padding-top:1px"}) {
                docs.put(code + edge, "<style>.o{position:absolute;width:5px;height:5px}</style><div style='" + edge + "'>" + kids + "</div><p>after</p>");
            }
        }
        allSame(docs);
    }

    /** 見本と WPT のスモークの文書。 */
    @Test
    void realDocumentsDoNotDependOnTheDivision() throws IOException {
        Map<String, String> docs = new TreeMap<>();
        for (String root : List.of("core-demo/src/main/resources", "core/src/test/resources/wpt/smoke/tree")) {
            List<Path> files = new ArrayList<>();
            try (Stream<Path> walk = Files.walk(Path.of(root))) {
                walk.filter(p -> p.toString().endsWith(".html")).forEach(files::add);
            }
            for (Path p : files) docs.put(p.toString(), Files.readString(p));
        }
        assertTrue(docs.size() > 1000, "文書が見つからない: " + docs.size());
        allSame(docs);
    }

    /** 編集しない文書でも、33 個目の子（2 つ目の塊の頭）の流れの外の箱は前の兄弟の下の余白の下に来る。 */
    @Test
    void anOutOfFlowBoxAtTheHeadOfTheSecondChunkSitsBelowThePreviousMargin() {
        for (int before : new int[]{BoxChildren.CHUNK - 1, BoxChildren.CHUNK}) {
            StringBuilder sb = new StringBuilder("<style>body{margin:0}.r{height:10px}</style>");
            for (int i = 1; i < before; i++) sb.append("<div class=r></div>");
            sb.append("<div class=r style='margin-bottom:20px'></div><div id=a style='position:absolute;height:3px'></div>");
            SpikeView v = new SpikeView("<html><head></head><body>" + sb + "</body></html>", W, H);
            String line = SpikeView.dump(v.frame()).stream().filter(l -> l.contains("div#a ")).findFirst().orElseThrow();
            assertEquals(before * 10 + 20, Float.parseFloat(line.trim().split(" ")[1].split(",")[1]), 0.001, line);
        }
    }

    /** 分けた 1 つ分は格子の上にあり、足し合わせても元を超えない。初めの {@code i} 個分は、最後で元の長さに戻る（{@link LayoutUnit#share}）。 */
    @Test
    void aShareStaysOnTheGridAndNeverExceedsTheTotal() {
        Random r = new Random(14);
        for (int k = 0; k < 20_000; k++) {
            float total = (r.nextInt(1 << 20) - (1 << 19)) / 64f;
            int n = 1 + r.nextInt(40);
            float share = LayoutUnit.share(total, n);
            assertEquals(LayoutUnit.snap(share), share, 0f, total + " / " + n);
            assertTrue(Math.abs(share * n) <= Math.abs(total), total + " / " + n + " = " + share);
            assertTrue(Math.abs(total - share * n) < n / 64f, "残りは 1 つにつき 1 目盛り未満: " + total + " / " + n);
            assertEquals(0f, LayoutUnit.share(total, n, 0));
            assertEquals(total, LayoutUnit.share(total, n, n), 0f, total + " / " + n);
            int i = r.nextInt(n);
            float one = LayoutUnit.share(total, n, i + 1) - LayoutUnit.share(total, n, i);
            assertTrue(Math.abs(one - total / n) < 1 / 64f, i + " 番目の取り分は 1 目盛り未満しか違わない: " + total + " / " + n + " = " + one);
        }
        assertEquals(0.5f, LayoutUnit.share(1, 2));
        assertEquals(Float.POSITIVE_INFINITY, LayoutUnit.share(Float.POSITIVE_INFINITY, 3));
    }
}
