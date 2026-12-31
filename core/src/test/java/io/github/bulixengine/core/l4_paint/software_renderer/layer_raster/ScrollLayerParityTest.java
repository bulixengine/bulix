package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * スクロールの中身の保つ層（BX-313F。計画書 §3.5 の BX-313F）: スクロールしたコンテナの中身を補間の層と同じ置き場・簿記で 1 層に持ち、スクロールでは
 * 重ねる位置だけを変え、窓がタイルを越えたら画素をずらして入った帯だけを描く。どのフレームも、同じ状態を一から描いた描画器（同じ層割りを値で
 * 決める）と画素で一致すること: 入れ子・部分的に画面の外・端数の dpr・背景のフィルター・保持を断念する場合・補間の層の中のスクロール。
 */
class ScrollLayerParityTest {
    private static final int W = 360, H = 300;

    private static String rows(int n, String extra) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) {
            b.append("<div class=row style='").append(extra).append("'>row ").append(i).append(" text ").append(i * 37 % 91).append("</div>");
        }
        return b.toString();
    }

    private static final String STYLE = "<style>body{margin:0;font:13px sans-serif;background:#123}"
            + ".row{height:22px;margin:2px;padding:2px 6px;background:rgba(230,230,255,.8);color:#223;border:1px solid #99a;border-radius:5px}"
            + ".row:nth-child(3n){background:rgba(255,220,200,.7)}";

    /** 枠の中だけ縦にスクロールするコンテナ（{@code box} の追加の宣言）。 */
    private static String box(String boxCss, String inner) {
        return STYLE + "#box{position:absolute;left:40px;top:50px;width:220px;height:180px;overflow-y:auto;background:#ccd;" + boxCss + "}</style>"
                + "<div id=box>" + inner + "</div><div style='position:absolute;left:280px;top:20px;width:60px;height:60px;background:#c33'>side</div>";
    }

    // ---- 場合 ----

    @Test
    void aSquareContainerMatchesFreshRenders() {
        Result r = scroll(box("", rows(60, "")), 1f, 170, 120, 1, 40, 2.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen, "中身の層を保っていない");
        assertTrue(r.shifts > 0, "窓をずらして使っていない（タイルを越えるスクロール）");
        assertTrue(r.fullRedraws * 3 < r.frames, "スクロールのたびに中身の全部を描き直した: " + r.fullRedraws + " / " + r.frames);
    }

    @Test
    void aRoundedBorderedContainerMatchesFreshRenders() {
        // 丸い切り取りの縁で、半透明の行が重なる（層に溜めてから切るのと項目ごとに切るのとで丸めが違う所。一から描いても同じ層割り）
        Result r = scroll(box("border-radius:22px;border:3px solid #446;", rows(60, "")), 1f, 170, 120, 2, 40, 2.0);
        r.assertSame();
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void fractionalDevicePixelRatiosMatchFreshRenders() {
        for (float dpr : new float[]{1.25f, 1.5f}) {
            // 端数の CSS px ずつ: 中身の移動量はデバイス画素の整数倍に丸め、層は錨の位置の端数を画素に持つ
            Result r = scroll(box("left:41.3px;top:50.6px;border-radius:9px;", rows(60, "")), dpr, 170, 120, 3, 40, 0.85);
            r.assertSame();
            assertTrue(r.scrollLayerSeen && r.shifts > 0, "dpr " + dpr + ": 中身の層をずらして使っていない");
            // 位置の端数は 1/256 画素に丸める（以前は float の誤差で端数が揺れ、ほぼ毎フレーム層の全部を描き直した）
            assertTrue(r.fullRedraws * 3 < r.frames, "dpr " + dpr + ": スクロールのたびに中身の全部を描き直した: " + r.fullRedraws);
        }
    }

    @Test
    void aContainerPartlyOutsideTheViewportMatchesFreshRenders() {
        Result r = scroll(box("left:-60px;top:160px;height:260px;", rows(80, "")), 1f, 60, 220, 4, 40, 2.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void nestedScrollersMatchFreshRenders() {
        String inner = "<div id=inner style='height:90px;margin:6px;overflow-y:auto;background:#eec;border-radius:6px'>" + rows(20, "") + "</div>";
        String html = box("", rows(5, "") + inner + rows(40, ""));
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(170, 100);
            t.wheel(new Random(5), 10, 1.5); // 外側をスクロールする
            t.v.mouseMove(150, 130);
            t.wheel(new Random(6), 20, 1.0); // 内側に入った所で回す（内側か外側のどちらかがスクロールする）
            t.v.mouseMove(150, 70);
            t.wheel(new Random(7), 10, 1.0);
            t.result().assertSame();
        }
    }

    @Test
    void aBackdropFilterOverTheScrollerMatchesFreshRenders() {
        String glass = "<div style='position:absolute;left:120px;top:90px;width:180px;height:90px;border-radius:14px;"
                + "background:rgba(255,255,255,.1);backdrop-filter:blur(6px)'>glass</div>";
        Result r = scroll(box("", rows(60, "")) + glass, 1f, 80, 200, 8, 30, 1.5);
        r.assertSame();
    }

    @Test
    void aBackdropFilterInsideTheContentIsNotLayeredAndMatchesFreshRenders() {
        String inner = rows(6, "") + "<div style='height:40px;margin:4px;background:rgba(255,255,255,.2);backdrop-filter:blur(3px)'>glass</div>"
                + rows(40, "");
        Result r = scroll(box("", inner), 1f, 170, 120, 9, 30, 1.5);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(!r.scrollLayerSeen, "背景を読む子孫を持つ中身を層にした（層の中では下の絵を読めない）");
    }

    @Test
    void descendantsThatDoNotMoveWithTheContentKeepItUnlayeredAndMatchFreshRenders() {
        // 中身と一緒に動かない子孫（sticky・包含ブロックが外にある絶対配置）を持つ中身は層にしない。層に入れると、スクロールで一緒に動いた。
        // fixed の箱はシーンを組むときにビューポートの層へ出る（中身に残らない）ので、中身は層にしてよい。どれも絵は合う
        String[][] stays = {
                {"", "<div style='position:sticky;top:0;height:22px;background:#a63;color:#fff'>sticky head</div>", "refused"},
                {"", "<div style='position:fixed;left:300px;top:200px;width:40px;height:40px;background:#3a6'>fixed</div>", "either"},
                // 位置指定でないコンテナの中の絶対配置: 包含ブロックは初期包含ブロックで、シーンを組むときに根の重ねの文脈へ出る（中身に残らない）
                // ので、中身は層にしてよい（BX-313K から流れの段に分かれる中身も層にする）。層にしない描画器と絵が合うこと
                {"position:static;margin:50px 0 0 40px;", "<div style='position:absolute;left:290px;top:120px;width:50px;height:30px;background:#36a'>escapes</div>", "either"},
        };
        for (String[] stay : stays) {
            Result r = scroll(box(stay[0], rows(10, "") + stay[1] + rows(50, "")), 1f, 170, 120, 15, 30, 2.0);
            r.assertSame();
            r.assertNearPlain();
            if (stay[2].equals("refused")) assertTrue(!r.scrollLayerSeen, "中身と一緒に動かない子孫を持つ中身を層にした: " + stay[1]);
        }
    }

    /** 位置指定でない（重ねの文脈を作らない）スクロールコンテナ: 中身の文字は祖先のインラインの段で描かれる（BX-313K）。 */
    private static String flowBox(String boxCss, String inner, String after) {
        return STYLE + "#box{width:220px;height:180px;margin:50px 0 0 40px;overflow-y:auto;background:#ccd;" + boxCss + "}</style>"
                + "<div id=box>" + inner + "</div>" + after;
    }

    @Test
    void aBlockContainerWithFlowContentIsLayeredAndMatchesFreshRenders() {
        // 中身の文字・float・インラインブロックが祖先の段に分かれて描かれても、間に描く流れの箱が切り取りに重ならなければ中身を続けて描いて層にする
        String inner = rows(8, "") + "<div style='float:right;width:60px;height:50px;margin:4px;background:rgba(200,80,80,.6)'>float</div>"
                + "<p>text beside <span style='display:inline-block;width:40px;height:16px;background:#8a8'></span> the float</p>" + rows(50, "");
        String after = "<div style='height:30px;margin:6px 0 0 40px;width:220px;background:#a9c'>after</div><p>more text</p>";
        Result r = scroll(flowBox("", inner, after), 1f, 150, 140, 12, 40, 2.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen, "流れの段に分かれる中身を層にしていない");
        assertTrue(r.shifts > 0 && r.fullRedraws * 3 < r.frames, "中身の層をずらして使っていない: shifts=" + r.shifts + " full=" + r.fullRedraws);
    }

    @Test
    void aFlowBoxReachingIntoTheContainerKeepsItUnlayeredAndMatchesFreshRenders() {
        // 後ろの兄弟（負の余白）・float・前の文字の影が切り取りに入る: 中身の段の間に描かれるので、描く順のまま描いて層にしない
        String[] intruders = {
                "<div style='margin:-40px 0 0 60px;width:120px;height:60px;background:rgba(0,0,255,.4)'>over</div>",
                "<div style='height:0'><div style='float:left;margin:-60px 0 0 90px;width:80px;height:50px;background:rgba(0,160,0,.5)'>fl</div></div>",
        };
        for (String in : intruders) {
            Result r = scroll(flowBox("", rows(60, ""), in), 1f, 150, 140, 13, 30, 2.0);
            r.assertSame();
            r.assertNearPlain();
            assertTrue(!r.scrollLayerSeen, "切り取りに入る流れの箱があるのに中身を層にした: " + in);
        }
        String before = "<p style='height:0;margin:0;text-shadow:0 70px 0 #c33;font:20px sans-serif'>shadow over the box</p>";
        Result r = scroll(before + flowBox("", rows(60, ""), ""), 1f, 150, 140, 14, 30, 2.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(!r.scrollLayerSeen, "前の文字の影が切り取りに入るのに中身を層にした");
    }

    @Test
    void aBlockContainerInsideAScrolledBlockContainerMatchesFreshRenders() {
        // 外もブロックのスクロールコンテナ: 外の中身の流れの箱は外のスクロールで動くので、外の切り取りと比べる
        String inner = "<div id=inner style='height:100px;margin:6px;overflow-y:auto;background:#eec'>" + rows(20, "") + "</div>";
        String html = flowBox("", rows(4, "") + inner + rows(40, ""), "<p>below</p>");
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(150, 80);
            t.wheel(new Random(15), 10, 1.0);
            t.v.mouseMove(150, 150);
            t.wheel(new Random(16), 20, 1.0);
            Result r = t.result();
            r.assertSame();
            r.assertNearPlain();
            assertTrue(r.scrollLayerSeen, "入れ子のブロックのコンテナの中身を層にしていない");
        }
    }

    @Test
    void aLayeredContainerInsideAScrolledContainerDrawsTheStripsItsWindowExposes() {
        // 外のコンテナ（中身はスクロール 0 で組む）をスクロールした後で、中の層の窓がタイルを越えてずれる: 出た帯を描く範囲は中の箱の組む座標
        // （ビューポート + 外のスクロール量）で引く。以前はビューポートの座標のまま引き、帯を飛ばした（窓の半分が中の背景のままになった）
        String inner = "<div id=inner style='position:relative;height:100px;margin:6px;overflow-y:auto;background:#eec'>" + rows(20, "") + "</div>";
        String html = flowBox("", rows(4, "") + inner + rows(40, ""), "<p>below</p>");
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(150, 80);
            t.wheel(new Random(15), 10, 1.0);
            t.v.mouseMove(150, 150);
            t.wheel(new Random(16), 20, 1.0);
            Result r = t.result();
            r.assertSame();
            r.assertNearPlain();
            assertTrue(r.scrollLayerSeen && r.shifts > 0, "前提: 中の層の窓をずらした");
        }
    }

    /** ホバーで持ち上がるカードの格子（z-index の無い位置指定の段へ出る子孫を持つ流れの中身。BX-313K）。 */
    private static final String CARDS = ".card{display:inline-block;width:92px;height:58px;margin:4px;background:#fff;border-radius:6px;"
            + "box-shadow:0 1px 3px rgba(0,0,0,.3);transition:transform .1s,box-shadow .1s}"
            + ".card:hover{transform:translateY(-3px);box-shadow:0 6px 10px rgba(0,0,0,.4)}.tag{position:relative;left:4px;top:2px;color:#a33}";

    private static String cards(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append("<div class=card>card ").append(i).append(i % 3 == 0 ? " <span class=tag>new</span>" : "").append("</div>");
        return b.toString();
    }

    @Test
    void positionedDescendantsPaintedWithTheContentKeepTheLayerAndMatchFreshRenders() {
        // 変形したカード（重ねの文脈）と相対配置の札は文書の位置指定の段で描くが、中身との間に切り取りへ塗る箱が無いので中身と続けて描いて層に
        // する（以前はコンテナを層にせず、スクロールのたびに枠の全部を描き直した。BX-313K の scrolllive）
        // 後の文字は文字の余白（行の高さ）の外に置く（後の文字は中身の位置指定の段より前に描く）。後の位置指定の箱は中身の後に描くので重なってよい
        String html = flowBox("", cards(60), "<p style='margin-top:40px'>after</p><div style='position:relative;margin:-90px 0 0 120px;width:60px;"
                + "height:40px;background:rgba(0,0,200,.4)'>later</div>").replace("</style>", CARDS + "</style>");
        try (Twin t = new Twin(html, 1f)) {
            // 先にスクロールして中身の層を持つ（スクロール 0 のときは持ち上がるカードが補間の層になり、端数の位置で重ねて層を保たない絵と少し違う）
            t.v.ui().scrollState().setScroll(t.v.root().getElementById("box"), 0f, 200f);
            t.frame();
            t.v.mouseMove(150, 120);
            t.wheel(new Random(21), 30, 1.0);
            for (int i = 0; i < 6; i++) t.frame(); // 補間を終える
            Result r = t.result();
            r.assertSame();
            r.assertNearPlain();
            assertTrue(r.scrollLayerSeen && r.shifts > 0, "位置指定の段へ出る子孫のあるコンテナを層にしていない");
            assertTrue(r.fullRedraws * 3 < r.frames, "中身の層を毎回描き直した: full=" + r.fullRedraws + " frames=" + r.frames);
        }
    }

    @Test
    void aPositionedBoxPaintedBetweenTheContentAndItsPositionedDescendantsKeepsItUnlayered() {
        // 木の順でコンテナより前の位置指定の箱は、中身の流れの段より上・中身の位置指定の段より下に描く: 切り取りに重なれば中身を続けて描けない
        String before = "<div style='position:relative;height:0'><div style='position:absolute;left:60px;top:70px;width:90px;height:60px;"
                + "background:rgba(0,0,255,.45)'>between</div></div>";
        // 補間は止める: スクロールで止まったポインタの下に別のカードが来ると :hover を当て直し（BX-353）、補間の途中のカードは端数の位置の層に
        // なって層を保たない絵と少し違う（上の試験の注のとおり。ここで見たいのは中身を層にしない判定）
        String html = (before + flowBox("", cards(60), "")).replace("</style>", CARDS + ".card{transition:none}</style>");
        Result r = scroll(html, 1f, 150, 120, 22, 30, 1.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(!r.scrollLayerSeen, "中身の段の間に描く位置指定の箱があるのに中身を層にした");
    }

    @Test
    void contentChangesInsideTheLayerRedrawOnlyTheirArea() {
        // スクロールしないフレームの中身の違い（ホバー）は、中身の層のその所だけを描き直す（以前は層の全部。BX-313K）
        String html = box("", rows(60, "")).replace("</style>", ".row:hover{background:#f80}</style>");
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(170, 120);
            t.wheel(new Random(14), 6, 1.0);
            long redraws = t.be.retainer().fullRedraws;
            for (int i = 0; i < 8; i++) {
                t.v.mouseMove(170, 70 + i * 15);
                t.frame();
            }
            Result r = t.result();
            r.assertSame();
            assertTrue(r.scrollLayerSeen);
            assertEquals(redraws, t.be.retainer().fullRedraws, "中身の一部の変化で中身の層の全部を描き直した");
        }
    }

    @Test
    void hoverTransitionsEndingInsideTheLayerRedrawOnlyTheirArea() {
        // card-grid-3000:scrolllive の形: ホバーで変形する行（重ねの文脈）の補間が中身の層の中で終わるフレームも、層の全部を描き直さない
        // （以前は動かした補間が終わると、終わった後の位置を求めずに層の全部を描き直した。BX-313K）
        String html = STYLE + "#box{margin:50px 0 0 40px;width:220px;height:180px;overflow-y:auto;background:#ccd}"
                + ".row{transition:transform 60ms linear}.row:hover{transform:translateY(90px)}</style>"
                + "<div id=box><div>" + rows(60, "") + "</div></div>";
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(170, 120);
            t.wheel(new Random(14), 6, 1.0);
            for (int i = 0; i < 6; i++) t.frame(); // 最初のホバーの補間が終わるまで
            long redraws = t.be.retainer().fullRedraws;
            for (int i = 0; i < 24; i++) {
                if (i % 6 == 0) t.v.mouseMove(170, 70 + i * 5);
                t.frame();
            }
            // 補間より長い間隔の後のフレームで終える: 止まった後の位置が前に描いた位置から遠い（範囲を足さないと古い画素が残る）
            for (int y : new int[]{200, 90, 150}) {
                t.v.mouseMove(170, y);
                t.frame();
                t.frame(200);
            }
            Result r = t.result();
            r.assertSame(); // 層を保たない絵とは比べない（補間の途中の端数の位置の角丸の縁は、層に描いてから切るので丸めが違う）
            assertTrue(r.scrollLayerSeen);
            assertEquals(redraws, t.be.retainer().fullRedraws, "ホバーの補間の終わりで中身の層の全部を描き直した");
        }
    }

    @Test
    void aRefusedLayerizationStillMatchesFreshRenders() {
        // 透明な塗りの上で背景を読む板（CPU の置き場は不透明でない背景を読んだ層割りを保たない。BX-322 ⑤）: 中身の層も保てず、ふつうに描く
        String glass = "<div style='position:absolute;left:100px;top:80px;width:150px;height:80px;background:rgba(255,255,255,.08);"
                + "backdrop-filter:blur(4px)'>glass</div>";
        String html = box("", rows(60, "")).replace("background:#123", "") + glass;
        Result r = scroll(html, 1f, 70, 200, 10, 30, 1.5);
        r.assertSame();
    }

    @Test
    void aScrollerInsideAnAnimatedLayerMatchesFreshRenders() {
        // 以前は子孫にスクロールコンテナのある層を保たなかった（scrollsBelow）。今は保ち、中でスクロールしたフレームは層の全部を描き直す
        String html = STYLE + "@keyframes sway{from{transform:translateX(0)}to{transform:translateX(30px)}}"
                + "#card{position:absolute;left:30px;top:40px;width:240px;height:220px;background:#eef;animation:sway 2s linear infinite alternate}"
                + "#box{width:200px;height:160px;margin:10px;overflow-y:auto;background:#ccd}</style>"
                + "<div id=card><div id=box>" + rows(60, "") + "</div></div>";
        Result r = scroll(html, 1f, 140, 130, 11, 30, 1.0);
        r.assertSame();
        assertTrue(r.motionLayerSeen, "スクロールコンテナを含む補間の層を保っていない");
    }

    @Test
    void clipsOfBoxesInsideTheContentStayInsideTheLayer() {
        // 中身の中の overflow:hidden の箱（錨を持たない箱も）の切り取りは層の中で掛ける（層の外の持ち主として落とさない）。幅 0 まで縮んだ札は見えない
        String card = "<div style='display:flex;gap:6px;margin:4px;width:120px;border:1px solid #445'><span style='flex-shrink:0;white-space:nowrap'>TOP RATED BADGE</span>"
                + "<span style='white-space:nowrap;overflow:hidden;text-overflow:ellipsis;min-width:0;color:#fff'>Fitness and GPS</span></div>";
        Result r = scroll(box("", (card + rows(2, "")).repeat(15)), 1f, 170, 120, 13, 20, 1.0);
        r.assertSame();
        r.assertNearPlain(); // 以前は錨の無い札の切り取りを層の外の持ち主として落とし、縮んだ札の文字が見えた
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void hoverChangesWhileScrollingMatchFreshRenders() {
        String html = box("", rows(60, "")).replace("</style>", ".row:hover{background:#f80}</style>");
        Result r = scroll(html, 1f, 170, 120, 12, 40, 1.0);
        r.assertSame();
        r.assertNearPlain();
        assertTrue(r.scrollLayerSeen);
    }

    @Test
    void changesAwayFromTheScrollerKeepItsLayerAndStayPartial() {
        // 描き直す範囲がコンテナに掛からないフレームは、中身の層を描き直さず部分の描き直しのまま重ねる
        String html = box("", rows(60, "")).replace("</style>", "#far{position:absolute;left:280px;top:250px;width:50px;height:30px;background:#f00}</style>")
                + "<div id=far></div>";
        try (Twin t = new Twin(html, 1f)) {
            t.v.mouseMove(170, 120);
            t.wheel(new Random(14), 6, 1.0);
            long full = t.be.fullFrames(), redraws = t.be.retainer().fullRedraws;
            for (int i = 0; i < 8; i++) {
                t.v.document().getElementById("far").setAttribute("style", "background:" + (i % 2 == 0 ? "#0f0" : "#00f"));
                t.frame();
            }
            Result r = t.result();
            r.assertSame();
            assertTrue(r.scrollLayerSeen);
            assertEquals(full, t.be.fullFrames(), "離れた所の変化で全面を描き直した");
            assertEquals(redraws, t.be.retainer().fullRedraws, "離れた所の変化で中身の層を描き直した");
        }
    }

    // ---- 補助 ----

    /** マウスを {@code (mx, my)} に置き、乱数 {@code seed} で上下に {@code frames} 回ホイールを回した結果。 */
    // ---- ビューポート（BX-356 ④） ----

    /** 窓より長い文書（行 120 本）と、ビューポートに置いた fixed の帯（下端）。{@code extra} は style の後ろに足す要素。 */
    private static String page(String css, String extra) {
        return STYLE + "#bar{position:fixed;left:0;right:0;bottom:0;height:18px;background:#e83;z-index:5}" + css + "</style>"
                + rows(120, "") + "<div id=bar>bar</div>" + extra;
    }

    /** 文書の全体のスクロール: 中身はビューポートの中身の層（鍵は予約の負の値）で、窓をずらして入った帯だけを描く。fixed の帯は留まる。 */
    @Test
    void theViewportContentScrollsAsARetainedLayer() {
        for (float dpr : new float[]{1f, 1.5f}) {
            Result r = scroll(page("", ""), dpr, 170, 120, 11, 40, 2.0);
            r.assertSame();
            assertTrue(r.scrollLayerSeen && r.shifts > 0, "dpr " + dpr + ": ビューポートの中身の層をずらして使っていない");
            assertTrue(r.fullRedraws * 3 < r.frames, "dpr " + dpr + ": スクロールのたびに中身の全部を描き直した: " + r.fullRedraws);
        }
    }

    /** 中の補間の層があれば、ビューポートの中身は層にしない（保つ層は入れ子にしない。中の層を奪わない）。絵は一から描いたものと同じ。 */
    @Test
    void anAnimationInsideTheDocumentKeepsItsOwnLayer() {
        String spin = "<div id=spin style='position:absolute;left:250px;top:40px;width:40px;height:40px;background:#3c6;"
                + "animation:sp 2s linear infinite'></div>";
        Result r = scroll(page("@keyframes sp{to{transform:rotate(360deg)}}", spin), 1f, 120, 120, 12, 30, 2.0);
        r.assertSame();
        assertTrue(r.motionLayerSeen, "補間の層を保っていない");
        assertTrue(!r.scrollLayerSeen, "補間の層を包むビューポートの中身の層を保った");
    }

    private static Result scroll(String html, float dpr, double mx, double my, long seed, int frames, double notches) {
        try (Twin t = new Twin(html, dpr)) {
            t.v.mouseMove(mx, my);
            t.wheel(new Random(seed), frames, notches);
            return t.result();
        }
    }

    record Result(String report, String plain, int frames, long shifts, long fullRedraws, boolean scrollLayerSeen, boolean motionLayerSeen) {
        void assertSame() {
            assertEquals("", report, "層を保った絵が一から描いた絵と違う");
        }

        /** 層を保たない描画器とも ±{@link #PLAIN_TOLERANCE} で合う（整数の画素に揃った直角の切り取りだけの場合。丸い・端数の縁は層を重ねてから切る）。 */
        void assertNearPlain() {
            assertEquals("", plain, "層を保った絵が層を保たない絵と ±" + PLAIN_TOLERANCE + " を越えて違う");
        }
    }

    /**
     * 層を保たない描画器との差の上限（色の成分ごと）: 半透明の項目が重なる所は、層に溜めてから重ねると 8 ビットの丸めが 1 だけ違う。見える物の
     * 有無の違い（切り取りの落ち・古い画素）はこれを大きく越える。
     */
    static final int PLAIN_TOLERANCE = 2;

    /** 層を保つ描画器で描き、毎フレーム同じフレームを新しい描画器で一から描いた絵と比べる。 */
    private static final class Twin implements RenderBackend, AutoCloseable {
        final StandaloneHost v;
        final SoftwareRenderBackend be;
        final float dpr;
        final Clock.Manual clock = new Clock.Manual(1_000_000_000L);
        final StringBuilder report = new StringBuilder(), plain = new StringBuilder();
        long t = 1000;
        int frames;
        boolean scrollSeen, motionSeen;

        Twin(String html, float dpr) {
            this.dpr = dpr;
            this.v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
            this.be = new SoftwareRenderBackend(W, H, dpr);
            v.clock(clock);
            frame();
        }

        void wheel(Random rnd, int n, double notches) {
            for (int i = 0; i < n; i++) {
                double d = (rnd.nextInt(5) - 1) * notches * 0.5; // 下へ寄せる（窓がタイルを越える）
                v.scroll(0, -d);
                frame();
            }
        }

        void frame() {
            frame(16);
        }

        /** 時刻を {@code ms} 進めて描く。 */
        void frame(long ms) {
            clock.advanceMillis(ms);
            v.frame(t += ms, this, true);
        }

        Result result() {
            RetainedLayers r = be.retainer();
            return new Result(report.toString(), plain.toString(), frames, r.shifts, r.fullRedraws, scrollSeen, motionSeen);
        }

        @Override public PreparedFrame prepare(io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame f) { return be.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            be.render(p);
            for (int k : be.retainer().heldKeys()) {
                scrollSeen |= k < 0;
                motionSeen |= k > 0;
            }
            int[] got = be.pixmap().pixels();
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, dpr)) {
                fresh.render(fresh.prepare(p.frame()));
                int[] want = fresh.pixmap().pixels();
                if (!Arrays.equals(want, got)) {
                    int diff = 0, first = -1, pw = fresh.pixmap().width();
                    for (int i = 0; i < want.length; i++) if (want[i] != got[i] && diff++ == 0) first = i;
                    report.append("\n  frame ").append(frames).append(": ").append(diff).append(" 画素が違う（最初は ")
                            .append(first % pw).append(',').append(first / pw).append(' ').append(Integer.toHexString(got[first]))
                            .append(" / ").append(Integer.toHexString(want[first])).append('）');
                }
            }
            try (SoftwareRenderBackend flat = new SoftwareRenderBackend(W, H, dpr).retainLayers(false)) {
                flat.render(flat.prepare(p.frame()));
                int[] want = flat.pixmap().pixels();
                int worst = 0, at = -1, pw = flat.pixmap().width();
                for (int i = 0; i < want.length; i++) {
                    if (want[i] == got[i]) continue;
                    for (int sh = 0; sh < 32; sh += 8) {
                        int d = Math.abs(((want[i] >>> sh) & 0xFF) - ((got[i] >>> sh) & 0xFF));
                        if (d > worst) { worst = d; at = i; }
                    }
                }
                if (worst > PLAIN_TOLERANCE) {
                    plain.append("\n  frame ").append(frames).append(": 最大差 ").append(worst).append("（").append(at % pw).append(',').append(at / pw).append('）');
                }
            }
            frames++;
        }

        @Override public Pixmap pixmap() { return be.pixmap(); }
        @Override public float devicePixelRatio() { return dpr; }

        @Override
        public void close() {
            be.close();
            v.close();
        }
    }
}
