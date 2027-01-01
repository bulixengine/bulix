package io.github.bulixengine.test_support.renderer_checks;

import io.github.bulixengine.web.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;

import java.util.List;
import java.util.function.Consumer;

/**
 * 背景を読む効果（{@code backdrop-filter}）のあるシーンを変える手順（BX-313I。計画書 §3.5）。CPU（{@code BackdropDamageTest}）・GL
 * （{@code GlBackdropDamageTest}）・Vulkan（{@code :core-vulkan} の {@code VkBackdropDamageTest}）が、差分で描いた画素を毎フレーム全面で描いた
 * 画素と比べ（{@link PartialRepaintCheck#script}）、温まった後に全面にしないことを確かめる。
 *
 * <p>手順は効果の下・読む範囲の縁（貼る形の外でぼかしが届く所）・効果より上・離れた所の変化、効果の移動・出入り・強さの変化・取り外し、
 * 重なる効果への伝播と描く順の入れ替え、スクロールコンテナの中の効果、不透明度のグループの中の効果、保つ層（{@code will-change}）の
 * 変化、変形した効果。</p>
 */
public final class BackdropDamageScenes {
    private BackdropDamageScenes() { }

    public static final int W = 400, H = 300;

    /** 1 つの場面: 文書と、1 フレームごとに 1 つずつ行う変更。 */
    public record Scene(String name, String html, List<Consumer<StandaloneHost>> steps) {
        @Override public String toString() { return name; }
    }

    private static final String BASE = "<style>body{margin:0;background:linear-gradient(90deg,#123,#9ab 60%,#fd8)}"
            + ".b{position:absolute}"
            + ".card{position:absolute;left:120px;top:40px;width:160px;height:120px;background:rgba(255,255,255,.08);"
            + "backdrop-filter:blur(8px)}";

    private static Element el(StandaloneHost h, String id) {
        return h.document().getElementById(id);
    }

    /** {@code id} の要素の {@code style} の宣言 {@code prop} を {@code value} にする（無ければ足す）。 */
    private static Consumer<StandaloneHost> set(String id, String prop, String value) {
        return h -> {
            Element e = el(h, id);
            String s = e.getAttribute("style");
            s = s == null ? "" : s.replaceAll("(^|;)" + prop + ":[^;]*", "");
            e.setAttribute("style", (s.isEmpty() || s.endsWith(";") ? s : s + ";") + prop + ":" + value);
        };
    }

    /** 色を交互に変える {@code n} 回の手順。 */
    private static List<Consumer<StandaloneHost>> tint(String id, int n) {
        Consumer<StandaloneHost>[] steps = steps(n);
        for (int i = 0; i < n; i++) steps[i] = set(id, "background", (i & 1) == 0 ? "#0c4" : "#e21");
        return List.of(steps);
    }

    @SuppressWarnings("unchecked")
    private static Consumer<StandaloneHost>[] steps(int n) {
        return new Consumer[n];
    }

    /**
     * 効果より上に描く白い蓋の箱（{@code z-index: 9}）: 板の読む範囲の縁（貼る形の外でぼかしが届く所）と、動いた後の縁に置く。差分のフレームが
     * 読む範囲を描き直さなければ、範囲の外の前のフレームの画素（蓋を含む）を読み、蓋の色が板に滲む（全面の描画は蓋を読まない）。
     */
    private static String lids(int[]... boxes) {
        StringBuilder b = new StringBuilder();
        for (int[] r : boxes) {
            b.append("<div class=b style='z-index:9;background:#fff;left:").append(r[0]).append("px;top:").append(r[1]).append("px;width:")
                    .append(r[2]).append("px;height:").append(r[3]).append("px'></div>");
        }
        return b.toString();
    }

    /** 板（left 120・top 40・160×120・ぼかし 8px）の読む範囲の縁と、右・下へ動いた後の縁の蓋。 */
    private static final String LIDS = lids(new int[]{296, 100, 12, 20}, new int[]{318, 120, 12, 20}, new int[]{200, 168, 30, 12},
            new int[]{200, 196, 30, 12}, new int[]{98, 60, 12, 20}, new int[]{200, 20, 30, 12});

    public static List<Scene> all() {
        String box = "<div id=u class=b style='left:150px;top:80px;width:40px;height:40px;background:#e21'></div>";
        String card = "<div id=c class=card style=''>glass</div>" + LIDS;
        return List.of(
                new Scene("under", BASE + "</style>" + box + card, tint("u", 4)),
                // 貼る形の右の縁（280px）の外で、ぼかしの届く幅（3σ = 24px）の中
                new Scene("edge", BASE + "</style><div id=u class=b style='left:286px;top:60px;width:10px;height:30px;background:#e21'></div>"
                        + card, tint("u", 4)),
                // 効果より後に描く（上に重なる）箱が読む範囲に掛かる
                new Scene("above", BASE + "</style>" + card
                        + "<div id=u class=b style='left:262px;top:150px;width:40px;height:30px;background:#e21'></div>", tint("u", 4)),
                new Scene("far", BASE + "</style>" + card
                        + "<div id=u class=b style='left:370px;top:270px;width:10px;height:10px;background:#e21'></div>", tint("u", 4)),
                new Scene("move", BASE + "</style>" + box + card,
                        List.of(set("c", "left", "130px"), set("c", "left", "150px"), set("c", "top", "70px"), set("c", "left", "120px"))),
                new Scene("enter-leave", BASE + "</style>" + box + card,
                        List.of(set("c", "backdrop-filter", "none"), set("c", "backdrop-filter", "blur(8px)"), set("c", "display", "none"),
                                set("c", "display", "block"), set("c", "backdrop-filter", "blur(3px) drop-shadow(6px 4px 2px #000)"))),
                new Scene("strength", BASE + "</style>" + box + card,
                        List.of(set("c", "backdrop-filter", "blur(3px)"), set("c", "backdrop-filter", "blur(14px)"),
                                set("c", "backdrop-filter", "blur(14px) grayscale(1)"))),
                new Scene("remove", BASE + "</style>" + box + card,
                        List.of(h -> el(h, "c").remove(), set("u", "background", "#0c4"), h -> {
                            Element c = h.document().createElement("div");
                            c.setAttribute("id", "c");
                            c.setAttribute("class", "card");
                            c.setAttribute("style", "left:100px");
                            h.document().getBody().appendChild(c);
                        }, set("u", "background", "#e21"))),
                // 下の変化は A の読む範囲だけに掛かり、A の出力が B の読む範囲に掛かる
                new Scene("overlap", BASE + "#a{left:40px;top:40px;width:140px;height:100px;backdrop-filter:blur(6px)}"
                        + "#d{left:150px;top:100px;width:140px;height:100px;backdrop-filter:blur(6px);background:rgba(0,0,0,.1)}</style>"
                        + "<div id=u class=b style='left:60px;top:50px;width:30px;height:30px;background:#e21'></div>"
                        + "<div id=a class=card style=''></div><div id=d class=card style=''></div>"
                        + lids(new int[]{296, 130, 10, 30}, new int[]{190, 204, 30, 10}), tint("u", 4)),
                new Scene("order", BASE + "#a{left:40px;top:40px;width:140px;height:100px;backdrop-filter:blur(6px);background:rgba(255,0,0,.2)}"
                        + "#d{left:120px;top:90px;width:140px;height:100px;backdrop-filter:blur(6px);background:rgba(0,0,255,.2)}</style>" + box
                        + "<div id=a class=card style='z-index:1'></div><div id=d class=card style='z-index:2'></div>"
                        + lids(new int[]{266, 120, 10, 30}, new int[]{20, 60, 10, 30}),
                        List.of(set("a", "z-index", "3"), set("d", "z-index", "4"), set("a", "z-index", "5"))),
                new Scene("scroll", BASE + "#s{left:20px;top:20px;width:200px;height:150px;overflow:auto}"
                        + "#s i{display:block;height:30px}#s i:nth-child(odd){background:#c63}#s i:nth-child(even){background:#36c}"
                        + "#in{position:absolute;left:130px;top:100px;width:70px;height:60px;backdrop-filter:blur(6px)}"
                        + "#out{left:190px;top:60px;width:100px;height:80px;backdrop-filter:blur(10px)}</style>"
                        + "<div id=s class=b><div style='position:relative'>" + "<i></i>".repeat(20) + "<div id=in></div></div></div>"
                        + "<div id=out class=card style=''></div>"
                        // スクロールコンテナ（20〜220 × 20〜170）の外で、中の板の読む範囲が届く所
                        + lids(new int[]{224, 100, 10, 40}, new int[]{60, 4, 200, 10}, new int[]{60, 174, 200, 10}),
                        List.of(h -> el(h, "s").setScrollTop(30), h -> el(h, "s").setScrollTop(90), h -> el(h, "s").setScrollTop(0),
                                h -> el(h, "s").setScrollTop(200), h -> el(h, "s").setScrollTop(95))),
                new Scene("group", BASE + "#g{left:100px;top:30px;width:220px;height:160px;opacity:.8;background:rgba(0,0,0,.2)}</style>" + box
                        + "<div id=g class=b><div id=c class=card style='left:20px;top:10px'></div>"
                        + "<div id=v class=b style='left:40px;top:60px;width:30px;height:30px;background:#ff0'></div></div>" + LIDS,
                        List.of(set("v", "background", "#0ff"), set("u", "background", "#0c4"), set("v", "background", "#ff0"))),
                new Scene("retained", BASE + "#u{will-change:transform}</style>" + box + card, tint("u", 4)),
                // 届く幅（3σ = 90px）が CPU の描き直すタイル（64px）より広い: 古い入力がタイルの丸めで偶然覆われない
                new Scene("wide-move", BASE + "#w{left:60px;top:20px;width:120px;height:60px;backdrop-filter:blur(30px)}</style>" + box
                        + "<div id=w class=card style=''></div>" + lids(new int[]{60, 200, 140, 40}),
                        List.of(set("w", "top", "100px"), set("w", "top", "20px"), set("w", "top", "110px"))),
                // 中の板は前のフレームに見えなかった（記録が無い）所から、スクロールコンテナの下の縁へ出る
                new Scene("wide-scroll", BASE + "#s{left:20px;top:20px;width:200px;height:150px;overflow:auto}"
                        + "#s i{display:block;height:30px}#s i:nth-child(odd){background:#c63}#s i:nth-child(even){background:#36c}"
                        + "#in{position:absolute;left:40px;top:100px;width:120px;height:60px;backdrop-filter:blur(30px)}</style>"
                        + "<div id=s class=b><div style='position:relative'>" + "<i></i>".repeat(20) + "<div id=in></div></div></div>"
                        + lids(new int[]{60, 200, 140, 40}),
                        List.of(h -> el(h, "s").setScrollTop(200), h -> el(h, "s").setScrollTop(0), h -> el(h, "s").setScrollTop(200),
                                h -> el(h, "s").setScrollTop(10))),
                // 両方向を切る箱（下りない）ごと動く: 中の板の読む範囲は箱の枠の外へ出る
                new Scene("clipped-move", BASE + "#k{left:20px;top:20px;width:200px;height:100px;overflow:hidden;background:#246}"
                        + "#k .card{left:40px;top:50px;width:120px;height:60px;backdrop-filter:blur(30px)}</style>"
                        + "<div id=k class=b style=''><i style='display:block;margin:30px 0 0 60px;width:40px;height:40px;background:#fd0'></i>"
                        + "<div class=card></div></div>" + lids(new int[]{60, 262, 140, 30}),
                        List.of(set("k", "top", "100px"), set("k", "top", "20px"), set("k", "top", "100px"))),
                new Scene("transformed", BASE + "#c{transform:rotate(12deg) scale(1.2)}</style>" + box + card,
                        List.of(set("u", "background", "#0c4"), set("u", "left", "300px"), set("u", "left", "330px"), set("u", "background", "#e21"))));
    }
}
