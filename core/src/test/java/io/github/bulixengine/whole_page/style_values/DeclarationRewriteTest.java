package io.github.bulixengine.whole_page.style_values;

import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.wpt.WptReftestRatchetTest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import org.junit.jupiter.api.Test;

/**
 * {@code docs/COVERAGE.html} §2 の部品の検証: 機能（宣言・要素）が、他の部品だけで書いた宣言へ書き直せるか（割れるか）を画素で確かめる。
 * 素因数（描くときの画素の単位と式）は {@code core.l4_paint.software_renderer.PaintCostFormulaTest} が確かめる。
 *
 * <p>各組は A（調べる機能を使った文書）と B（同じ結果を他の部品だけで書いた文書）。書き直しは宣言と DOM だけから決まる静的な規則で、
 * レイアウトの結果を見て書いた値を含めない（1 つの出力は絶対配置の箱でいつでも作れるので、1 枚の一致は何も示さない）。だから組は
 * 寸法・値を変えた族で持ち、族の全てで一致したときだけ「割れる」とする。1 つでも違えば、その書き直しは成り立たない（部品の証拠、または
 * 余りの証拠）。期待（{@link Expect}）は文書の主張で、結果が変わったら文書を直す。</p>
 *
 * <p>描画は {@link WptReftestRatchetTest#render} と同じ経路（800×600、白い地に合成して比べる）。結果の表は
 * {@code build/declaration-rewrite/report.tsv}、違った組の画像は同じ場所に出す。</p>
 */
class DeclarationRewriteTest {
    /**
     * 文書の主張: 割れる（族の全てで一致）/ 割れない（どこかで違う）/ 仕様では割れるが、エンジンがその機能だけの経路で描いて結果が
     * ずれている（不具合。直したら REDUCES へ移す）。
     */
    enum Expect { REDUCES, DIFFERS, DEVIATES }

    /** 一致とみなす差（事前乗算の丸めの順が違うだけの ±1）。 */
    static final int ROUNDING = 1;

    record Case(String id, String claim, Expect expect, int members, IntFunction<String> a, IntFunction<String> b) {}

    record Result(Case c, int matched, int maxDiff, int pixels) {
        boolean reduces() { return matched == c.members; }
    }

    static final Path OUT = Path.of("build/declaration-rewrite");
    static final String PNG = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAG0lEQVR4nGP4z8AARAwLwAiFA+F+OMEARCgcAInbEVlQ+3eaAAAAAElFTkSuQmCC";
    static final int[] W = {160, 333, 560};
    static final String[] RADII = {"24px", "40px", "8px 36px 20px 0"}; // 楕円の角はフィルタの元の縁の被覆率が近似なので SoftShapesTest で数値積分と比べる

    static String doc(String style, String body) {
        return "<!DOCTYPE html><html><head><style>body{margin:0;font:16px sans-serif}" + style + "</style></head><body>" + body + "</body></html>";
    }

    static String abs(int x, int y, int w, int h, String css) {
        return "<div style=\"position:absolute;left:" + x + "px;top:" + y + "px;width:" + w + "px;height:" + h + "px;" + css + "\"></div>";
    }

    static Case c(String id, String claim, Expect e, int n, IntFunction<String> a, IntFunction<String> b) {
        return new Case(id, claim, e, n, a, b);
    }

    static List<Case> cases() {
        List<Case> l = new ArrayList<>();
        // ---- 描画（D）
        l.add(c("D1<D2", "単色の塗り = 1 色のグラデーションの塗り", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"width:" + W[i] + "px;height:80px;background:#c03\"></div>"),
                i -> doc("", "<div style=\"width:" + W[i] + "px;height:80px;background-image:linear-gradient(#c03,#c03)\"></div>")));
        l.add(c("D3=D1x4", "実線の枠線 = 4 つの矩形の塗り", Expect.REDUCES, 3,
                i -> doc("", abs(20, 20, W[i], 60, "border:10px solid #36c")),
                i -> doc("", abs(20, 20, W[i] + 20, 10, "background:#36c") + abs(20, 90, W[i] + 20, 10, "background:#36c")
                        + abs(20, 30, 10, 60, "background:#36c") + abs(30 + W[i], 30, 10, 60, "background:#36c"))));
        l.add(c("D4ring=D4-D4", "角丸の枠線 = 外の角丸の塗り − 内の角丸の塗り", Expect.REDUCES, 3,
                i -> doc("", abs(20, 20, W[i], 60, "border:10px solid #36c;border-radius:20px")),
                i -> doc("", abs(20, 20, W[i] + 20, 80, "background:#36c;border-radius:20px") + abs(30, 30, W[i], 60, "background:#fff;border-radius:10px"))));
        l.add(c("CIRCLE=ROUNDED", "円の枠線（50%）= 角丸の枠線（半径を px で）", Expect.REDUCES, 3,
                i -> doc("", abs(20, 20, new int[]{100, 61, 150}[i], new int[]{100, 61, 150}[i], "border:10px solid #36c;border-radius:50%")),
                i -> doc("", abs(20, 20, new int[]{100, 61, 150}[i], new int[]{100, 61, 150}[i],
                        "border:10px solid #36c;border-radius:" + (new int[]{100, 61, 150}[i] + 20) / 2f + "px"))));
        l.add(c("D5=D1*Y3", "箱の影 = 箱の塗り＋ぼかしのフィルタ（影は形を 2 次元でガウスぼかしした絵。BX-322 ③）", Expect.REDUCES, 3,
                i -> doc("", abs(60, 60, W[i], 80, "background:#000;box-shadow:0 0 20px #000")),
                i -> doc("", abs(60, 60, W[i], 80, "background:#000;filter:blur(10px)") + abs(60, 60, W[i], 80, "background:#000"))));
        // 影は箱の下へずらして離す（箱の角の縁の画素は、影を抜く穴と箱の塗りの被覆率が重なり、フィルタの絵と比べられない。Chrome も同じ）。
        // σ は 12 未満（フィルタが縮めた格子で近似しない範囲）
        l.add(c("D5round=D4*Y3", "角丸の箱の影 = 角丸の塗り＋ぼかしのフィルタ（角は 2 次元のガウス。楕円の角を含む。BX-322 ③）", Expect.REDUCES, 3,
                i -> doc("", abs(60, 40, W[i], 80, "background:#000;border-radius:" + RADII[i] + ";box-shadow:0 200px " + new int[]{20, 12, 22}[i] + "px #000")),
                i -> doc("", abs(60, 240, W[i], 80, "background:#000;border-radius:" + RADII[i] + ";filter:blur(" + new int[]{10, 6, 11}[i] + "px)")
                        + abs(60, 40, W[i], 80, "background:#000;border-radius:" + RADII[i]))));
        l.add(c("drop-shadow=D1*Y3", "drop-shadow()（3 つ目は標準偏差）= 塗り＋ぼかしのフィルタ", Expect.REDUCES, 3,
                i -> doc("", abs(60, 60, W[i], 80, "background:#000;filter:drop-shadow(0 0 10px #000)")),
                i -> doc("", abs(60, 60, W[i], 80, "background:#000;filter:blur(10px)") + abs(60, 60, W[i], 80, "background:#000"))));
        l.add(c("D5spread=D4ring", "ぼかしの無い広がりの影 = 枠線（影は枠線ボックスの外だけ。透明な箱の内側には描かない）", Expect.REDUCES, 3,
                i -> doc("", abs(60, 60, W[i], 80, "box-shadow:0 0 0 " + new int[]{10, 4, 7}[i] + "px #36c;border-radius:" + new int[]{0, 12, 20}[i] + "px")),
                i -> {
                    int sp = new int[]{10, 4, 7}[i], r = new int[]{0, 12, 20}[i];
                    return doc("", abs(60 - sp, 60 - sp, W[i], 80, "border:" + sp + "px solid #36c;border-radius:" + (r == 0 ? 0 : r + sp) + "px"));
                }));
        l.add(c("D7=D2", "画像の要素 = 背景画像の塗り", Expect.REDUCES, 3,
                i -> doc("", "<img src=\"" + PNG + "\" style=\"display:block;width:" + W[i] / 2 + "px;height:64px\">"),
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:64px;background:url(" + PNG + ") 0 0/100% 100% no-repeat\"></div>")));
        // ---- 層（Y）
        String pair = abs(0, 0, 120, 80, "background:#c03") + abs(60, 40, 120, 80, "background:#36c");
        l.add(c("Y2=Y3", "opacity = filter: opacity()", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"position:relative;opacity:" + new float[]{.5f, .25f, .8f}[i] + "\">" + pair + "</div>"),
                i -> doc("", "<div style=\"position:relative;filter:opacity(" + new float[]{.5f, .25f, .8f}[i] + ")\">" + pair + "</div>")));
        l.add(c("S6group!=each", "まとめて合成（層の opacity）≠ 子ごとの opacity（重なりで違う）", Expect.DIFFERS, 1,
                i -> doc("", "<div style=\"position:relative;opacity:.5\">" + pair + "</div>"),
                i -> doc(".e>div{opacity:.5}", "<div class=e style=\"position:relative\">" + pair + "</div>")));
        l.add(c("Y2=Y5", "opacity = 一様なマスク", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"position:relative;width:200px;height:140px;opacity:" + new float[]{.5f, .25f, .8f}[i] + "\">" + pair + "</div>"),
                i -> {
                    float o = new float[]{.5f, .25f, .8f}[i];
                    return doc("", "<div style=\"position:relative;width:200px;height:140px;mask-image:linear-gradient(rgba(0,0,0," + o + "),rgba(0,0,0," + o + "))\">" + pair + "</div>");
                }));
        String big = "<div style=\"width:400px;height:300px;background:linear-gradient(90deg,#c03,#36c)\"></div>";
        l.add(c("Y4=clip-path", "overflow: hidden = clip-path: inset(0)", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:100px;overflow:hidden\">" + big + "</div>"),
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:100px;clip-path:inset(0)\">" + big + "</div>")));
        l.add(c("Y4=Y5", "overflow: hidden = 不透明な一様なマスク", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:100px;overflow:hidden\">" + big + "</div>"),
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:100px;mask-image:linear-gradient(#000,#000)\">" + big + "</div>")));
        l.add(c("Y4round=clip-path", "角丸の切り抜き = clip-path: inset(0 round r)", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:100px;overflow:hidden;border-radius:30px\">" + big + "</div>"),
                i -> doc("", "<div style=\"width:" + W[i] / 2 + "px;height:100px;clip-path:inset(0 round 30px)\">" + big + "</div>")));
        String rainbow = "<div style=\"width:300px;height:60px;background:linear-gradient(90deg,red,yellow,lime,cyan,blue,magenta)\"></div>";
        l.add(c("Y3gray=Y3sat", "grayscale(1) = saturate(0)（どちらも色の行列）", Expect.REDUCES, 1,
                i -> doc("", "<div style=\"filter:grayscale(1)\">" + rainbow + "</div>"),
                i -> doc("", "<div style=\"filter:saturate(0)\">" + rainbow + "</div>")));
        l.add(c("Y1translate=L6", "translate() = 相対配置のずらし", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"width:100px;height:50px;background:#36c;transform:translate(" + 7 * (i + 1) + "px," + 11 * (i + 1) + "px)\"></div>"),
                i -> doc("", "<div style=\"width:100px;height:50px;background:#36c;position:relative;left:" + 7 * (i + 1) + "px;top:" + 11 * (i + 1) + "px\"></div>")));
        l.add(c("Y6=Y4*L6", "スクロール = 切り抜き＋中身のずらし（ずれの量はスクロールの状態）", Expect.REDUCES, 3,
                i -> doc("", "<div id=s data-scroll=\"" + 37 * i + "\" style=\"width:200px;height:100px;overflow:auto;scrollbar-width:none\">" + big + "</div>"),
                i -> doc("", "<div style=\"width:200px;height:100px;overflow:hidden\"><div style=\"position:relative;top:-" + 37 * i + "px\">" + big + "</div></div>")));
        l.add(c("Y7=G1order", "z-index による重なりの順 = 文書順の入れ替え", Expect.REDUCES, 1,
                i -> doc("", "<div style=\"position:relative\">" + abs(0, 0, 120, 80, "background:#c03;z-index:1") + abs(60, 40, 120, 80, "background:#36c") + "</div>"),
                i -> doc("", "<div style=\"position:relative\">" + abs(60, 40, 120, 80, "background:#36c") + abs(0, 0, 120, 80, "background:#c03") + "</div>")));
        // ---- 流れ（L）
        String kids = "<div style=\"height:30px;background:#c03\"></div><div style=\"height:50px;background:#36c\"></div><div style=\"height:20px;background:#3a3\"></div>";
        l.add(c("L1=L3col", "ブロックの流れ = 縦向きの flex（余白なし）", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"width:" + W[i] + "px\">" + kids + "</div>"),
                i -> doc("", "<div style=\"width:" + W[i] + "px;display:flex;flex-direction:column\">" + kids + "</div>")));
        String mkids = "<div style=\"height:30px;background:#c03;margin:" + 20 + "px 0\"></div><div style=\"height:50px;background:#36c;margin:30px 0\"></div>";
        l.add(c("L1!=L3col+margin", "ブロックの流れ ≠ 縦向きの flex（余白の相殺がある）", Expect.DIFFERS, 1,
                i -> doc("", "<div style=\"display:flow-root;width:200px\">" + mkids + "</div>"),
                i -> doc("", "<div style=\"display:flex;flex-direction:column;width:200px\">" + mkids + "</div>")));
        l.add(c("L1=L3col+collapse", "ブロックの流れ = 縦向きの flex＋余白の相殺を宣言で済ませる書き換え", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"display:flow-root;width:" + W[i] + "px\"><div style=\"height:30px;background:#c03;margin:20px 0\"></div>"
                        + "<div style=\"height:50px;background:#36c;margin:" + (10 + 15 * i) + "px 0\"></div></div>"),
                i -> doc("", "<div style=\"display:flex;flex-direction:column;width:" + W[i] + "px\"><div style=\"height:30px;background:#c03;margin:20px 0 0\"></div>"
                        + "<div style=\"height:50px;background:#36c;margin:" + Math.max(20, 10 + 15 * i) + "px 0 " + (10 + 15 * i) + "px\"></div></div>")));
        String three = "<div style=\"height:40px;background:#c03\"></div><div style=\"height:40px;background:#36c\"></div><div style=\"height:40px;background:#3a3\"></div>";
        l.add(c("L3=L4", "flex: 1 の並び = 1fr の列", Expect.REDUCES, 3,
                i -> doc(".f>div{flex:1}", "<div class=f style=\"display:flex;width:" + W[i] + "px\">" + three + "</div>"),
                i -> doc("", "<div style=\"display:grid;grid-template-columns:1fr 1fr 1fr;width:" + W[i] + "px\">" + three + "</div>")));
        String wraps = "<div style=\"width:300px;height:30px;background:#c03\"></div><div style=\"width:200px;height:30px;background:#36c\"></div>"
                + "<div style=\"width:250px;height:30px;background:#3a3\"></div>";
        l.add(c("L3wrap!=L4", "折り返す flex ≠ grid の自動配置（行の切れ目がレイアウトの結果に依る）", Expect.DIFFERS, 3,
                i -> doc("", "<div style=\"display:flex;flex-wrap:wrap;align-items:start;width:" + new int[]{800, 520, 333}[i] + "px\">" + wraps + "</div>"),
                i -> doc("", "<div style=\"display:grid;grid-template-columns:repeat(auto-fill,minmax(250px,max-content));align-items:start;width:"
                        + new int[]{800, 520, 333}[i] + "px\">" + wraps + "</div>")));
        String cells = "<td style=\"height:40px;background:#c03;padding:0\"></td><td style=\"height:40px;background:#36c;padding:0\"></td>";
        l.add(c("L5fixed=L4", "固定の表 = 等分の grid", Expect.REDUCES, 3,
                i -> doc("", "<table style=\"table-layout:fixed;border-spacing:0;width:" + W[i] + "px\"><tr>" + cells + "</tr></table>"),
                i -> doc("", "<div style=\"display:grid;grid-template-columns:1fr 1fr;width:" + W[i] + "px\"><div style=\"height:40px;background:#c03\"></div>"
                        + "<div style=\"height:40px;background:#36c\"></div></div>")));
        l.add(c("L5auto!=L4", "自動の表 ≠ auto の grid（列幅の配り方が違う）", Expect.DIFFERS, 3,
                i -> doc("td{padding:0}", "<table style=\"border-spacing:0;width:" + W[i] + "px\"><tr><td style=\"background:#c03\">a</td><td style=\"background:#36c\">longer words here</td></tr></table>"),
                i -> doc("", "<div style=\"display:grid;grid-template-columns:auto auto;width:" + W[i] + "px\"><div style=\"background:#c03\">a</div>"
                        + "<div style=\"background:#36c\">longer words here</div></div>")));
        l.add(c("L8=B1", "置換要素の内在の寸法 = 箱の寸法＋aspect-ratio", Expect.REDUCES, 3,
                i -> doc("", "<canvas width=100 height=50 style=\"display:block;background:#c03;" + new String[]{"", "width:200px", "height:30px"}[i] + "\"></canvas>"),
                i -> doc("", "<div style=\"background:#c03;aspect-ratio:2;" + new String[]{"width:100px", "width:200px", "height:30px"}[i] + "\"></div>")));
        // ---- 生成（G）
        l.add(c("G2=G1", "無名の箱 = 明示の要素で包む", Expect.REDUCES, 3,
                i -> doc("p{margin:0}", "<div style=\"width:" + W[i] + "px\">Some text <p>para</p> tail text</div>"),
                i -> doc("p{margin:0}", "<div style=\"width:" + W[i] + "px\"><div>Some text </div><p>para</p><div> tail text</div></div>")));
        l.add(c("G3=G1", "::before の文字列 = 要素の文字", Expect.REDUCES, 3,
                i -> doc(".x::before{content:'Hello '}", "<p class=x style=\"width:" + W[i] + "px\">world wide</p>"),
                i -> doc("", "<p style=\"width:" + W[i] + "px\"><span>Hello </span>world wide</p>")));
        l.add(c("G3counter=G1", "カウンタ = 文書順に数えた番号の文字（数える畳み込みが残る）", Expect.REDUCES, 2,
                i -> doc("body{counter-reset:n}.i::before{counter-increment:n;content:counter(n) '. '}", "<div class=i>x</div>".repeat(new int[]{3, 12}[i])),
                i -> {
                    StringBuilder sb = new StringBuilder();
                    for (int k = 1; k <= new int[]{3, 12}[i]; k++) sb.append("<div><span>").append(k).append(". </span>x</div>");
                    return doc("", sb.toString());
                }));
        // ---- 照合・値（C・V）
        l.add(c("C1only=C1first*last", ":only-child = :first-child:last-child", Expect.REDUCES, 2,
                i -> doc("li:only-child{background:#c03}", "<ul>" + "<li>x</li>".repeat(i + 1) + "</ul>"),
                i -> doc("li:first-child:last-child{background:#c03}", "<ul>" + "<li>x</li>".repeat(i + 1) + "</ul>")));
        l.add(c("V3=V1", "単位 = px の定数倍（in・vw・em）", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"height:20px;background:#36c;width:" + new String[]{"2in", "10vw", "3em"}[i] + "\"></div>"),
                i -> doc("", "<div style=\"height:20px;background:#36c;width:" + new String[]{"192px", "80px", "48px"}[i] + "\"></div>")));
        l.add(c("V2=V1", "色の関数 = sRGB の値", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"height:20px;width:100px;background:" + new String[]{"hsl(120 100% 50%)", "hwb(240 0% 0%)", "color-mix(in srgb, #ff0000 50%, #0000ff)"}[i] + "\"></div>"),
                i -> doc("", "<div style=\"height:20px;width:100px;background:" + new String[]{"rgb(0,255,0)", "rgb(0,0,255)", "rgb(128,0,128)"}[i] + "\"></div>")));
        l.add(c("logical=physical", "論理プロパティ = 物理プロパティ（横書き・左から右）", Expect.REDUCES, 3,
                i -> doc("", "<div style=\"height:20px;background:#36c;margin-inline-start:" + 13 * i + "px;padding-block-end:" + 7 * i + "px\"></div>"),
                i -> doc("", "<div style=\"height:20px;background:#36c;margin-left:" + 13 * i + "px;padding-bottom:" + 7 * i + "px\"></div>")));
        // ---- 要素（分子・余り）
        l.add(c("b=span", "<b> = font-weight: bold の span（UA スタイルだけ）", Expect.REDUCES, 3,
                i -> doc("", "<p style=\"width:" + W[i] + "px\">plain <b>bold words</b> tail</p>"),
                i -> doc("", "<p style=\"width:" + W[i] + "px\">plain <span style=\"font-weight:bold\">bold words</span> tail</p>")));
        l.add(c("span-name-residue", "語の続き（capitalize）は要素の名前に依らない（span と strong。名前を見る余りで違う）", Expect.DEVIATES, 1,
                i -> doc("", "<p style=\"text-transform:capitalize\">foo<span>bar</span> baz</p>"),
                i -> doc("", "<p style=\"text-transform:capitalize\">foo<strong style=\"font-weight:normal\">bar</strong> baz</p>")));
        l.add(c("PROGRESS=D1*D4", "<progress> = 角丸の塗り 2 枚", Expect.REDUCES, 3,
                i -> doc("", "<progress value=\"" + new String[]{"0.25", "0.5", "1"}[i] + "\" max=1 style=\"display:block;position:absolute;left:10px;top:10px\"></progress>"),
                i -> doc("", abs(10, 10, 160, 16, "background:#efefef;border-radius:8px") + abs(10, 10, new int[]{40, 80, 160}[i], 16,
                        "background:#0075ff;border-radius:" + (i == 2 ? "8px" : "8px 0 0 8px")))));
        l.add(c("BUTTON=NODE", "<button> = UA スタイルの箱と文字", Expect.REDUCES, 2,
                i -> doc("", "<button style=\"position:absolute;left:10px;top:10px\">" + new String[]{"OK", "Cancel this"}[i] + "</button>"),
                i -> doc("", "<div style=\"position:absolute;left:10px;top:10px;display:inline-block;box-sizing:border-box;background:#efefef;color:black;"
                        + "border:1px solid #767676;border-radius:2px;padding:1px 6px;font:13.333333px Arial,sans-serif;text-align:center\">"
                        + new String[]{"OK", "Cancel this"}[i] + "</div>")));
        return l;
    }

    static Pixmap render(String html) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("id=s data-scroll=\"(\\d+)\"").matcher(html);
        if (!m.find() || m.group(1).equals("0")) return WptReftestRatchetTest.render(html);
        int y = Integer.parseInt(m.group(1));
        int w = WptReftestRatchetTest.W, h = WptReftestRatchetTest.H;
        io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().updateHost(x -> x.withPixelSizeFallback(io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.ImageSizes.STANDARD));
        io.github.bulixengine.core.l5_host.document_loading.Document doc = DocumentLoader.parseDocument(html, "", w, h);
        io.github.bulixengine.core.l2_document.dom.InteractionState state = new io.github.bulixengine.core.l2_document.dom.InteractionState();
        if (doc.root instanceof io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument hd) hd.setInteractionState(state);
        io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState scroll = new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState();
        scroll.setScroll(doc.root.getElementById("s"), 0, y);
        io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend b = new io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend(w, h, 1f).clearColor(0xFFFFFFFF); // render と同じ白い地
        b.render(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, w, h, Map.of(), scroll, WptReftestRatchetTest.FONTS, state)
                .renderFrameAt(WptReftestRatchetTest.T0));
        return b.pixmap();
    }

    static Result run(Case c) throws IOException {
        int matched = 0, maxDiff = 0, pixels = 0;
        for (int i = 0; i < c.members; i++) {
            Pixmap a = render(c.a.apply(i)), b = render(c.b.apply(i));
            int diffPx = 0, md = 0;
            for (int y = 0; y < WptReftestRatchetTest.H; y++) {
                for (int x = 0; x < WptReftestRatchetTest.W; x++) {
                    int p = WptReftestRatchetTest.overWhite(a.get(x, y)), q = WptReftestRatchetTest.overWhite(b.get(x, y));
                    if (p == q) continue;
                    diffPx++;
                    for (int sh = 0; sh < 24; sh += 8) md = Math.max(md, Math.abs(((p >>> sh) & 0xFF) - ((q >>> sh) & 0xFF)));
                }
            }
            if (md <= ROUNDING) {
                matched++;
            } else {
                String name = c.id.replaceAll("[^A-Za-z0-9=+-]", "_") + "-" + i;
                WptReftestRatchetTest.writePng(a, OUT.resolve(name + "-a.png"));
                WptReftestRatchetTest.writePng(b, OUT.resolve(name + "-b.png"));
            }
            maxDiff = Math.max(maxDiff, md);
            pixels = Math.max(pixels, diffPx);
        }
        return new Result(c, matched, maxDiff, pixels);
    }

    @Test
    void rewritesHoldAsTheDocumentSays() throws IOException {
        Files.createDirectories(OUT);
        try (var old = Files.newDirectoryStream(OUT, "*.png")) {
            for (Path f : old) Files.delete(f); // 前の実行の画像を残さない
        }
        StringBuilder tsv = new StringBuilder("id\tclaim\texpect\tmatched\tmembers\tmaxDiff\tdiffPixels\n");
        List<String> wrong = new ArrayList<>();
        for (Case c : cases()) {
            Result r = run(c);
            tsv.append(String.join("\t", c.id, c.claim, c.expect.name(), "" + r.matched, "" + c.members, "" + r.maxDiff, "" + r.pixels)).append('\n');
            if (r.reduces() != (c.expect == Expect.REDUCES)) wrong.add(c.id + "（" + r.matched + "/" + c.members + " 一致、最大差 " + r.maxDiff + "）");
        }
        Files.writeString(OUT.resolve("report.tsv"), tsv, StandardCharsets.UTF_8);
        System.out.print(tsv);
        assertEquals(List.of(), wrong, "文書（COVERAGE.html §2）の主張と結果が違う組");
    }
}
