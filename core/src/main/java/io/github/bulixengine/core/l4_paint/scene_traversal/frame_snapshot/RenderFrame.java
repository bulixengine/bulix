package io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot;

import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.PaintOffsets;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitTest;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;

/**
 * 描画器へ渡す 1 つのフレームの値（BX-205。計画書 §1.6 決定 V）。ホストはフレームごとにこれを 1 つ作り、描画器は
 * {@code RenderBackend#prepare}・{@code RenderBackend#render} でこれだけを読む。
 *
 * <p>描く中身はシーンと、シーンの後ろに描く重ね描きだけ（BX-209B で列だけのフレームを消した。手で組む絵は重ね描き {@link OverlayOps} で渡す）。</p>
 *
 * @param overlays シーンの外の重ね描き（キャレット・選択の一覧・インスペクタ。詰めた命令の列 {@link OverlayOps}。シーンの後ろに描く。前のフレームと
 *                 中身が違えば、前と今の範囲を描き直す）
 * @param offsets  節ごとの描画上の平行移動（利用者の移動。{@code EngineView#paintOffsets} の不変の表）
 * @param scene    シーンと動的な値（無ければ null。重ね描きだけを全面に描く）
 * @param exclude  描かない節（無ければ null。BX-224。ホストは列を絞らずにこれで省く。前のフレームと違えば全面を描く）
 * @param nowMs    描く時刻（ミリ秒。補間の時刻）
 * @param number   ビューが確定した順の番号（1 から。確定していないフレーム〔試験・ベンチが組むだけのもの・地の色だけのもの〕は 0。BX-362）
 * @param inPanel  3D の板の中の重ね描き（{@link PanelOverlays}。無ければ null。板の絵を描く入れ子の描画器が描く）
 * @param carrier  重ね描きのうち、編集の欄に付いて動く分（無ければ null。BX-371 ①）
 * @param document 組んだ文書の世代（ビューが文書を入れるたびに 1 つ進む。文書が無ければ 0。BX-362）
 */
public record RenderFrame(DrawOps overlays, PaintOffsets offsets, SceneSource scene, ExcludedNodes exclude, double nowMs, long number, long document,
                          PanelOverlays inPanel, OverlayCarrier carrier) {
    public RenderFrame {
        overlays = overlays != null ? overlays : DrawOps.EMPTY;
        offsets = offsets != null ? offsets : PaintOffsets.EMPTY;
    }

    /** 確定していないフレーム（番号 0・世代 0）。 */
    public RenderFrame(DrawOps overlays, PaintOffsets offsets, SceneSource scene, ExcludedNodes exclude, double nowMs) {
        this(overlays, offsets, scene, exclude, nowMs, 0L, 0L, null, null);
    }

    /** 3D の板（文書の節の番号 {@code number}）の中の重ね描き（座標は板の左上から）。 */
    public record PanelOverlays(int number, DrawOps ops) { }

    /** 板 {@code number} の中の重ね描き。 */
    public DrawOps panelOverlays(int number) { return inPanel != null && inPanel.number == number ? inPanel.ops : DrawOps.EMPTY; }

    /** 重ね描き {@code overlays}（3D の板の中の分と、編集の欄に付いて動く分を含む。無ければ null）のフレーム。 */
    public static RenderFrame compose(OverlayOps overlays, PaintOffsets offsets, SceneSource scene, ExcludedNodes exclude, double nowMs, long number, long document) {
        if (overlays == null) return new RenderFrame(null, offsets, scene, exclude, nowMs, number, document, null, null);
        return new RenderFrame(overlays.build(), offsets, scene, exclude, nowMs, number, document, overlays.panel(), overlays.carrier());
    }

    /** シーンも重ね描きも無い、何も描かないフレーム（全面を地の色で塗る）。 */
    public static RenderFrame empty(double nowMs) {
        return new RenderFrame(DrawOps.EMPTY, PaintOffsets.EMPTY, null, null, nowMs);
    }

    /** 重ね描きを {@code more} に替えたフレーム（ホストがシーンの外の重ね描き〔キャレット〕を足す）。 */
    public RenderFrame withOverlays(DrawOps more) {
        return new RenderFrame(more, offsets, scene, exclude, nowMs, number, document, inPanel, null);
    }

    /** 平行移動を {@code o} に替えたフレーム。 */
    public RenderFrame withOffsets(PaintOffsets o) {
        return new RenderFrame(overlays, o, scene, exclude, nowMs, number, document, inPanel, carrier);
    }

    /** 除く節を {@code e} に替えたフレーム（確定したフレームを面ごとに違う除き方で描くホスト用。BX-274B）。 */
    public RenderFrame withExclude(ExcludedNodes e) {
        return e == exclude ? this : new RenderFrame(overlays, offsets, scene, e, nowMs, number, document, inPanel, carrier);
    }

    /**
     * 根の重ねの文脈に混ぜる子孫があるか（ルートのグループを閉じた群にする: 透明の上に描き、UA の塗りの色は後から下へ敷く。合成 1 §3.1。ほかの
     * 重ねの文脈が混ぜる子孫を持つときに群になるのと同じ規則。BX-322 ②）。
     */
    public boolean isolatesRoot() {
        return scene != null && scene.scene().root.children.propagatesBlend;
    }

    /**
     * このフレームのシーンで {@code (x, y)} の下にある要素（シーンが無い・当たらなければ null）。論理のスレッドがすぐ答えられないときに、
     * ホストが描いたフレームから入力の答えを出す口（BX-274B。決定 CE ②）。動く箱は {@link #nowMs} の姿勢で当てる（BX-329 ⑥）。
     */
    public SceneHit hit(double x, double y) {
        return scene != null ? SceneHitTest.hitTest(scene.scene(), hitContext(), x, y) : null;
    }

    /** このフレームの当たり判定の文脈（描画のスレッドの答え。inert と画像の透過は論理の側でだけ見る）。シーンのあるフレームだけ。 */
    public SceneHitTest.Context hitContext() {
        return SceneHitTest.Context.of(scene.properties(), null, offsets.isEmpty(), scene.scene3d());
    }

    /**
     * 描く時刻を {@code ms} に替えたフレーム（1 回だけ組んだフレームを毎フレーム描くホスト用）。変形の木の時刻も替えるので、この値の当たり判定
     * （{@link #hit}）は描いた姿勢で答える（BX-329 ⑥。決定 DN。以前は時刻だけを替え、当たりは確定した時刻の姿勢のままだった）。減速の途中の
     * スクロールもこの時刻の量になり、編集の欄の重ね描きは欄と一緒に動く（BX-371 ①）。
     */
    public RenderFrame at(double ms) {
        if (ms == nowMs) return this;
        SceneSource s = scene != null ? scene.at(ms) : null;
        DrawOps over = overlays;
        PanelOverlays in = inPanel;
        if (carrier != null && s != null && s.properties().scroll != scene.properties().scroll) {
            if (!carrier.inPanel()) over = carrier.moved(over, scene, s);
            else if (in != null) in = new PanelOverlays(in.number, carrier.moved(in.ops, scene, s));
        }
        return new RenderFrame(over, offsets, s, exclude, ms, number, document, in, carrier);
    }

    /**
     * このフレームで描かない項目の述語（{@link #exclude} の要素が自分で塗る部品。除くものが無い・シーンが無ければ null）。フレームごとに 1 度
     * 作り、項目ごとに引く。
     */
    public java.util.function.Predicate<PaintItem> excluded() {
        return exclude == null || scene == null ? null : exclude.items();
    }

    /** このフレームの 3D の写しの組（無ければ空）。 */
    public Scene3DSnapshots scene3d() { return scene == null ? Scene3DSnapshots.EMPTY : scene.scene3d(); }

    /**
     * 読み終えるまで 3D の写しを確保する（偽なら、論理の側が先へ進んでもう読めない。このフレームは描かずに、新しいフレームを読む）。真なら、
     * 読み終えたときに {@link #release} する。3D の無いフレームはいつも読める。
     */
    public boolean retain() { return scene == null || scene.scene3d().retain(); }

    public void release() { if (scene != null) scene.scene3d().release(); }

    /** 描くものが無いか（シーンも重ね描きも無い）。 */
    public boolean isEmpty() {
        return scene == null && overlays.isEmpty();
    }
}
