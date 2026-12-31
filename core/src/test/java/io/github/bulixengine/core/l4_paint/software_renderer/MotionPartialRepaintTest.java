package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-275（計画書 §1.14 決定 BQ）: 変形・不透明度・色の補間が動くページを、全面ではなく動く項目の前後の範囲だけで描き直す（以前は変形・不透明度の
 * 補間が 1 つでもあると毎フレーム全面だった）。毎フレーム、範囲で描いた画素を、同じ時刻に新しい描画器で全面に描いた画素と全画素で比べ、
 * 範囲で描いたフレームが実際に面の一部だけを描いたことも確かめる。補間の始まり・終わり（終わった後の位置）・祖先の錨の補間で動く子孫・
 * 動く項目を含むフィルターの層（ぼかしの届く幅だけ広げる。BX-303）も同じ比較で見る。
 */
public class MotionPartialRepaintTest {
    private static final int W = 400, H = 300;

    /** 動く部品が小さく、止まった中身が大きいページ（ゲーム内の板の {@code animation_test.html} と同じ形）。 */
    static final String MOVING_PARTS = "<style>body{margin:0;background:#f4f4f8;font:14px sans-serif}"
            + "@keyframes spin{from{transform:rotate(0deg)}to{transform:rotate(360deg)}}"
            + "@keyframes bob{0%,100%{transform:translateY(0)}50%{transform:translateY(-12px)}}"
            + "@keyframes pulse{0%,100%{opacity:1}50%{opacity:.3}}"
            + "@keyframes tint{from{background-color:#c33}to{background-color:#33c}}"
            + "@keyframes slide{from{transform:translateX(0)}to{transform:translateX(90px)}}"
            + "#spin{position:absolute;left:30px;top:30px;width:40px;height:40px;background:#36c;border-radius:6px;animation:spin 1.2s linear infinite}"
            + "#bob{position:absolute;left:120px;top:40px;width:50px;height:30px;background:#c63;box-shadow:0 2px 6px rgba(0,0,0,.4);"
            + "animation:bob 1s ease-in-out infinite}"
            + "#pulse{position:absolute;left:220px;top:30px;width:60px;height:40px;background:#393;animation:pulse .8s infinite}"
            + "#tint{position:absolute;left:320px;top:30px;width:40px;height:40px;animation:tint 1s infinite alternate}"
            + "#group{position:absolute;left:30px;top:100px;width:120px;height:44px;border:1px solid #888;animation:slide 1.4s infinite alternate}"
            + "#group i{display:block;width:30px;height:8px;margin:4px;background:#222}"
            + ".card{position:absolute;width:170px;height:70px;background:#fff;border:1px solid #ccd;border-radius:8px;padding:6px}</style>"
            + "<div id=spin></div><div id=bob></div><div id=pulse></div><div id=tint></div>"
            + "<div id=group>moving text<i></i></div>"
            + "<div class=card style='left:20px;top:200px'>static card one with some words</div>"
            + "<div class=card style='left:210px;top:200px'>static card two with more words</div>";

    @Test
    void movingPartsRepaintOnlyTheirOldAndNewPlaces() {
        Twin twin = run(MOVING_PARTS, 1000, 16, 40);
        check(twin, 40);
        assertTrue(twin.partial.partialFrames() >= 36, "変形・不透明度の補間が全面で描かれている: 範囲で描いたフレーム " + twin.partial.partialFrames());
        // CPU の描画器は範囲の外接矩形を 64 px のタイルへ広げて描き直す。動く部品は上の帯（y < 192）に並ぶので、下の 3 分の 1 は残る
        long area = (long) W * H;
        double kept = twin.partial.untouchedPixels() / (double) (twin.partial.partialFrames() * area);
        assertTrue(kept > 0.3, "範囲で描いたフレームが面の大半を描き直している（残した画素の割合 " + kept + "）");
    }

    /** トランジションの始まり（目標の変化）・途中・終わった後の位置（終わったフレームは全面に戻す）。 */
    @Test
    void transitionStartMiddleAndEndRepaintBothPlaces() {
        String html = "<style>body{margin:0;background:#fff}#m{position:absolute;left:20px;top:20px;width:60px;height:40px;background:#c33;"
                + "transition:transform 200ms linear,opacity 200ms linear}#m.go{transform:translate(150px,60px) rotate(20deg);opacity:.5}"
                + "#o{position:absolute;left:250px;top:200px;width:80px;height:40px;background:#36c}</style><div id=m></div><div id=o></div>";
        try (Twin twin = new Twin(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            v.frame(t, twin, true);
            v.frame(t += 16, twin, true);
            v.root().getNodeById("m").setAttribute("class", "go");
            for (int i = 0; i < 20; i++) v.frame(t += 16, twin, true); // 200ms を越えて止まるまで
            v.root().getNodeById("m").setAttribute("class", "");
            for (int i = 0; i < 20; i++) v.frame(t += 16, twin, true);
            check(twin, 40);
            assertTrue(twin.partial.partialFrames() >= 30, "トランジションが全面で描かれている: " + twin.partial.partialFrames());
        }
    }

    /**
     * 補間が終わったフレームも全面にしない（BX-313K。以前は動かした補間が前のフレームの後に終わると、終わった後の位置を求めずに全面にした）:
     * 描く前の走査が、前に描いたフレームの時刻に動いていた曲線の節もたどり、終わった後の姿勢の範囲を足す。論理の側が終わった曲線を捨てた後の
     * フレーム（曲線が property tree に無い）・祖先の錨の補間で動いた子孫・1 回だけのキーフレーム・フレームの間隔が補間より長い場合を含む。
     * 層は保たない（補間の間だけ保つ層が 0 から入る・0 へ抜けるフレームは {@link #layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea}、
     * 保つ層の中で終わる補間は {@code ScrollLayerParityTest#hoverTransitionsEndingInsideTheLayerRedrawOnlyTheirArea}）。
     */
    @Test
    void framesAfterAnAnimationEndsStayPartial() {
        String html = "<style>body{margin:0;background:#fff;font:13px sans-serif}#m{position:absolute;left:20px;top:20px;width:60px;height:40px;"
                + "background:#c33;transition:transform 120ms linear,opacity 120ms linear}#m.go{transform:translate(150px,60px) rotate(20deg);opacity:.5}"
                + "@keyframes hop{from{transform:translateX(0)}to{transform:translateX(160px)}}"
                + "#p{position:absolute;left:10px;top:150px;width:120px;height:50px;background:#ddf;animation:hop 90ms linear 2}"
                + "#p i{display:block;margin:8px;width:30px;height:20px;background:#393}"
                + "#q{position:absolute;left:200px;top:140px;width:100px;height:60px;background:#fdd;transition:transform 120ms linear}"
                + "#q.go{transform:translate(-120px,40px)}#q b{display:block;margin:10px;width:40px;height:20px;background:#c3c}"
                + "#o{position:absolute;left:250px;top:240px;width:80px;height:40px;background:#36c}</style>"
                + "<div id=m></div><div id=p>kid<i></i></div><div id=q><b></b></div><div id=o></div>";
        try (Twin twin = Twin.flat(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 14; i++) v.frame(t += 16, twin, true); // キーフレームが 2 回走って終わる
            v.root().getNodeById("m").setAttribute("class", "go");
            for (int i = 0; i < 10; i++) v.frame(t += 16, twin, true);
            v.root().getNodeById("m").setAttribute("class", "");
            v.frame(t += 16, twin, true);
            v.frame(t += 300, twin, true); // 補間より長い間隔の後のフレーム
            for (int i = 0; i < 4; i++) v.frame(t += 16, twin, true);
            // 変形を持ったまま止まる補間（重ねの文脈は変わらず、シーンの違いは止まった後の位置を出さない）を、補間より長い間隔の後のフレームで
            // 終える: 前に描いた位置から遠い止まった後の位置（#q は子孫ごと）を描き直す。範囲を足さないとタイルに収まらず古い画素が残る
            v.root().getNodeById("q").setAttribute("class", "go");
            v.frame(t += 16, twin, true);
            v.frame(t += 300, twin, true);
            for (int i = 0; i < 2; i++) v.frame(t += 16, twin, true);
            check(twin, 34);
            assertEquals(1, twin.partial.fullFrames(), "補間の終わったフレームを全面で描いた（最初のフレームだけが全面のはず）");
        }
    }

    /**
     * {@code will-change} で保つ層の中の子の補間が終わるフレーム（根の段の範囲は無く、層の中だけが変わる）: 走査が層の錨へ届き、止まった後の位置を
     * 層に描く（BX-313K。以前は論理の側が曲線を捨てた後のフレームで層の錨を飛ばし、並びが変わった扱いの描き直しが層の中身を描かずに重ねた）。
     */
    @Test
    void anAnimationEndingInsideAHintedLayerRedrawsItsRestingPlace() {
        String html = "<style>body{margin:0;background:#fff}#l{position:absolute;left:20px;top:20px;width:300px;height:220px;background:#eef;"
                + "will-change:transform}#k{margin:10px;width:60px;height:40px;background:#c33;transition:transform 100ms linear}"
                + "#k.go{transform:translate(150px,120px)}</style><div id=l><div id=k></div></div>";
        try (Twin twin = Twin.everyLayer(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 3; i++) v.frame(t += 16, twin, true);
            for (String cls : new String[]{"go", "", "go"}) {
                v.root().getNodeById("k").setAttribute("class", cls);
                v.frame(t += 16, twin, true);
                v.frame(t += 250, twin, true); // 補間より長い間隔: 止まった後の位置は前に描いた位置から遠い
                v.frame(t += 16, twin, true);
            }
            check(twin, 12);
        }
    }

    /**
     * 補間の間だけ保つ層ができる頁（BX-313K）: 保つ層が 0 から入るフレームと 0 へ抜けるフレームも全面にしない（以前は入るフレームが根の段を
     * 全部〈{@code fresh}〉、抜けるフレームが根を全面〈{@code layers-left}〉で描き直した）。入るフレームは層の動く範囲だけを、抜けるフレームは前の
     * 動く範囲と層の範囲だけを描き直す。範囲の外の画面の絵は、段に分けずに描いた絵と画素まで同じ。グループの効果の内側の層（段を区切らない）と、
     * 補間の途中で層が出入りを繰り返す場合も見る。
     */
    @Test
    void layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea() {
        String html = "<style>body{margin:0;background:#fff;font:13px sans-serif}#m{position:absolute;left:20px;top:20px;width:80px;height:50px;"
                + "background:#c33;color:#fff;transition:transform 100ms linear}#m.go{transform:translate(140px,50px) rotate(15deg)}"
                + "#g{position:absolute;left:20px;top:150px;width:250px;height:90px;opacity:.7;background:#ddf}"
                + "#k{margin:8px;width:60px;height:40px;background:#393;transition:transform 100ms linear}#k.go{transform:translateX(120px)}"
                + "#o{position:absolute;left:300px;top:250px;width:80px;height:40px;background:#36c}</style>"
                + "<div id=m>move</div><div id=g>group<div id=k></div></div><div id=o>still</div>";
        try (Twin twin = Twin.everyLayer(); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 3; i++) v.frame(t += 16, twin, true);
            assertEquals(0, twin.partial.retainer().heldKeys().length, "補間の前に保つ層がある");
            int entered = 0;
            for (String[] step : new String[][]{{"m", "go"}, {"k", "go"}, {"m", ""}, {"k", ""}}) {
                v.root().getNodeById(step[0]).setAttribute("class", step[1]);
                for (int i = 0; i < 10; i++) {
                    v.frame(t += 16, twin, true);
                    if (twin.partial.retainer().heldKeys().length > 0) entered++;
                }
                v.frame(t += 200, twin, true); // 補間より長い間隔の後: 層が抜ける
                assertEquals(0, twin.partial.retainer().heldKeys().length, "補間の後に保つ層が残った");
            }
            v.root().getNodeById("m").setAttribute("class", "go"); // 層が入ったすぐ後に抜ける
            v.frame(t += 16, twin, true);
            v.frame(t += 200, twin, true);
            check(twin, 49);
            assertTrue(entered >= 20, "補間の間に層を保っていない: " + entered);
            assertEquals(1, twin.partial.fullFrames(), "保つ層の出入りのフレームを全面で描いた（最初のフレームだけが全面のはず）");
        }
    }

    /** 1 回だけのキーフレーム（終わると元の位置へ戻る）: 終わった後の位置を描き直す。 */
    @Test
    void finiteAnimationRepaintsTheRestingPlaceAfterItEnds() {
        String html = "<style>body{margin:0;background:#eef}@keyframes hop{from{transform:translateX(0)}to{transform:translateX(160px)}}"
                + "#h{position:absolute;left:10px;top:60px;width:50px;height:50px;background:#393;animation:hop 250ms linear 1}"
                + "#o{position:absolute;left:250px;top:200px;width:80px;height:40px;background:#36c}</style><div id=h></div><div id=o></div>";
        Twin twin = run(html, 1000, 16, 30);
        check(twin, 30);
    }

    /** 錨が動くと子孫も動く。親と子が別々の補間で動く入れ子。 */
    @Test
    void nestedAnimationsMoveDescendantsWithTheirAncestors() {
        String html = "<style>body{margin:0;background:#fff;font:13px sans-serif}"
                + "@keyframes a{from{transform:translateX(0)}to{transform:translateX(80px)}}"
                + "@keyframes b{from{transform:rotate(0deg) scale(1)}to{transform:rotate(90deg) scale(.6)}}"
                + "#outer{position:absolute;left:20px;top:40px;width:200px;height:120px;background:#ddf;animation:a 600ms infinite alternate}"
                + "#inner{margin:20px;width:80px;height:50px;background:#c33;color:#fff;animation:b 450ms infinite alternate}"
                + "#o{position:absolute;left:280px;top:220px;width:80px;height:40px;background:#36c}</style>"
                + "<div id=outer>outer text<div id=inner>inner</div></div><div id=o></div>";
        Twin twin = run(html, 1000, 16, 30);
        check(twin, 30);
        assertTrue(twin.partial.partialFrames() >= 26, "入れ子の補間が全面で描かれている: " + twin.partial.partialFrames());
    }

    /** フィルター（ぼかし）の層の中で動く項目: 項目の範囲をぼかしの届く幅だけ広げて描き直し、全面に戻さない（BX-303。画素は同じ）。 */
    @Test
    void movingInsideABlurredLayerStaysCorrect() {
        String html = "<style>body{margin:0;background:#fff}@keyframes a{from{transform:translateX(0)}to{transform:translateX(60px)}}"
                + "#f{position:absolute;left:20px;top:20px;width:220px;height:120px;filter:blur(3px)}"
                + "#m{width:50px;height:50px;background:#c33;animation:a 500ms infinite alternate}"
                + "#o{position:absolute;left:280px;top:220px;width:80px;height:40px;background:#36c}</style>"
                + "<div id=f><div id=m></div></div><div id=o></div>";
        Twin twin = run(html, 1000, 16, 20);
        check(twin, 20);
        assertTrue(twin.partial.partialFrames() >= 18, "ぼかしの層の中の補間が全面で描かれている: " + twin.partial.partialFrames());
    }

    /**
     * 背景をキャンバスに譲った body の高さが 0（中身が絶対配置だけ）で、動く部品がページの上端から離れている: 描く範囲に絞った走査が body の
     * チャンクを飛ばしても、キャンバスの背景色を描く（以前は走査が飛ばした子の箱から背景を譲る要素を探し、透明で塗り直した）。
     */
    @Test
    void canvasBackgroundOfAZeroHeightBodySurvivesTheRangeCull() {
        String html = "<style>body{margin:0;background:#123}@keyframes a{from{transform:translateX(0)}to{transform:translateX(70px)}}"
                + "#m{position:absolute;left:60px;top:180px;width:50px;height:40px;background:#c33;animation:a 400ms infinite alternate}</style>"
                + "<div id=m></div>";
        Twin twin = run(html, 1000, 16, 12);
        check(twin, 12);
        assertTrue(twin.partial.partialFrames() >= 10, "範囲で描いていない: " + twin.partial.partialFrames());
    }

    /**
     * 外の事情で描く項目（ホストが画素を渡すキャンバス）は、描き直す範囲が離れた所の変化だけのフレームでも、前の走査の記録から範囲に入り、走査で
     * 飛ばされずに記録され続ける（記録が飛ばした項目を忘れると、次の画素の変化を描かない）。
     */
    @Test
    void externallyDrivenCanvasKeepsRepaintingWhileOtherChangesAreElsewhere() {
        String html = "<style>body{margin:0;background:#fff;font:13px sans-serif}"
                + "canvas{position:absolute;left:20px;top:20px;width:60px;height:40px}"
                + "#t{position:absolute;left:220px;top:240px;width:150px;height:20px}</style>"
                + "<canvas width='4' height='4'></canvas><div id=t>text 0</div>";
        int[] color = {0xFF336699};
        ImageProvider host = new ImageProvider() {
            @Override public Image load(String src, int w, int h) { return null; }
            @Override public Image load(PaintItem it, int w, int h) {
                if (it.type() != ElementType.CANVAS) return null;
                Pixmap pm = new Pixmap(4, 4);
                for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) pm.setStraight(x, y, color[0]);
                return new Image(pm, 4, 4);
            }
        };
        try (Twin twin = new Twin(host); StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            v.frame(t, twin, true);
            for (int i = 1; i <= 8; i++) {
                color[0] = 0xFF000000 | (i * 0x1F3A57 & 0xFFFFFF);
                v.root().getNodeById("t").updateTextContent("text " + i);
                v.frame(t += 16, twin, true);
            }
            check(twin, 9);
            assertTrue(twin.partial.partialFrames() >= 7, "範囲で描いていない: " + twin.partial.partialFrames());
        }
    }

    /** 動く部品と、その間に何も変わらない描画（同じ時刻の続き）が混ざっても範囲が抜けない。 */
    @Test
    void repeatedFramesAtTheSameTimeKeepThePixels() {
        try (Twin twin = new Twin(); StandaloneHost v = new StandaloneHost(MOVING_PARTS, W, H, FontResolver.FALLBACK)) {
            long t = 1000;
            for (int i = 0; i < 12; i++) {
                v.frame(t += (i % 3 == 0 ? 0 : 23), twin, true);
            }
            check(twin, 12);
        }
    }

    private static Twin run(String html, long t0, long step, int frames) {
        Twin twin = new Twin();
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            long t = t0;
            for (int i = 0; i < frames; i++) v.frame(t += step, twin, true);
        }
        return twin;
    }

    private static void check(Twin twin, int minFrames) {
        if (!twin.report.isEmpty()) fail(twin.report.toString());
        assertTrue(twin.frames >= minFrames, "比べたフレームが少ない: " + twin.frames);
    }

    /**
     * 範囲で描く描画器と、同じフレームを新しい描画器で全面に描いた画素を比べる受け手。{@link #everyLayer} は費用に依らず層割りの全ての層を保つ
     * （保つ層の仕組みを安価な小さな箱で確かめる試験。{@code SoftwareRenderBackend#promoteByCost}）。
     */
    public static final class Twin implements RenderBackend {
        public final SoftwareRenderBackend partial = new SoftwareRenderBackend(W, H, 1f);
        final ImageProvider images;
        final boolean everyLayer;
        /** 層を保たない（根の段だけで描く。描き直す範囲の取りこぼしを、層の出入りの全面に紛れさせずに数える）。 */
        boolean flat;
        public final StringBuilder report = new StringBuilder();
        int frames;

        public Twin() { this(null, false); }

        Twin(ImageProvider images) { this(images, false); }

        /** 費用に依らず全ての層を保つ受け手（{@code everyLayer}）。 */
        public static Twin everyLayer() { return new Twin(null, true); }

        /** 層を保たない受け手（{@link #flat}）。 */
        static Twin flat() {
            Twin t = new Twin(null, false);
            t.flat = true;
            t.partial.retainLayers(false);
            return t;
        }

        private Twin(ImageProvider images, boolean everyLayer) {
            this.images = images;
            this.everyLayer = everyLayer;
            if (images != null) partial.images(images);
            if (everyLayer) partial.promoteByCost(false);
        }

        @Override
        public PreparedFrame prepare(RenderFrame f) { return partial.prepare(f); }

        @Override
        public void render(PreparedFrame p) {
            RenderFrame f = p.frame();
            partial.render(p);
            int[] got = partial.pixmap().pixels();
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f).promoteByCost(!everyLayer).retainLayers(!flat)) {
                if (images != null) fresh.images(images);
                fresh.render(fresh.prepare(f)); // 新しい描画器の最初のフレームは全面（同じ時刻なので補間の状態は進まない）
                int[] want = fresh.pixmap().pixels();
                int diff = 0, first = -1;
                for (int i = 0; i < want.length; i++) {
                    if (want[i] != got[i] && diff++ == 0) first = i;
                }
                if (diff > 0) {
                    report.append("\n  frame ").append(frames).append(" t=").append(f.nowMs()).append(": ").append(diff)
                            .append(" 画素が全面描画と違う（最初は ").append(first % W).append(',').append(first / W).append('）');
                }
            }
            frames++;
        }

        @Override public Pixmap pixmap() { return partial.pixmap(); }
        @Override public float devicePixelRatio() { return 1f; }
        @Override public void close() { partial.close(); }
    }
}
