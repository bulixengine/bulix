package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.SceneSource;
import com.nishiyu.enderframelib.core.paint.SceneTraversal;
import com.nishiyu.enderframelib.core.paint.WalkAnchor;
import com.nishiyu.enderframelib.core.css.model.Keyframes;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.scene.OpItem;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.PaintOffsets;
import com.nishiyu.enderframelib.core.paint.model.ScrollContentInfo;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.DrawOps;
import com.nishiyu.enderframelib.core.paint.scene.DynamicSceneState;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * テスト・ベンチの道具（M3b-4.22）: ビュー・1 回だけのフレームのシーンから、表示項目の列（親相対。中身を 1 つの節にまとめるスクロール
 * コンテナはスクロール 0 で組む。カリングしない）をその場で組む。本体はこの列を持たず読まない（走査器は描くときにシーンをたどり、ホストはシーンの
 * 問い合わせと準備の値を読む）。列は走査（{@link SceneTraversal}）が描く順に渡す節の錨と項目を並べたもの（M3b-4.24b。以前は一時アダプタが組んだ）。
 * 以前の {@code UiView#relativeElements}・{@code FrameRender.Frame#items}・{@code SoftwareRendering.displayList}・
 * {@code UiDocumentCompiler#renderDocument} を置き換えた。{@code DisplayItem} とともに M3b-4.30 で消す。
 */
public final class TestItems {
    private TestItems() { }

    /** ビュー {@code ui} の直近のシーンの列（シーンが無ければ空。必要なら先に環境変数と描画キューを更新する）。 */
    public static List<DisplayItem> of(UiView ui) {
        RenderFrame f = ui.renderFrame(null, null, 0L);
        return f.scene() != null ? of(f.scene()) : List.of();
    }

    /** スタンドアロンのビュー {@code v} の直近のシーンの列。 */
    public static List<DisplayItem> of(StandaloneView v) {
        return of(v.ui());
    }

    /** 1 回だけ組んだフレーム {@code f} の列（シーンが無ければ空）。 */
    public static List<DisplayItem> of(FrameRender.Frame f) {
        return f.source() != null ? of(f.source()) : List.of();
    }

    /** シーン {@code s}（動的な値・キーフレーム・装置の画素比）から組んだ列。 */
    public static List<DisplayItem> of(SceneSource s) {
        return walk(s, null).items();
    }

    /** シーン {@code scene} を動的な値 {@code dyn}・キーフレーム {@code keyframes}（画素比 1）でたどった列。 */
    public static List<DisplayItem> of(DisplayScene scene, DynamicSceneState dyn, Map<String, Keyframes> keyframes) {
        return of(source(scene, dyn, keyframes));
    }

    /** シーン {@code scene} でまとめたスクロールコンテナの中身（{@link #of(DisplayScene, DynamicSceneState, Map)} と同じたどり）。 */
    public static List<ScrollContentInfo> contents(DisplayScene scene, DynamicSceneState dyn, Map<String, Keyframes> keyframes) {
        return walk(source(scene, dyn, keyframes), null).contents();
    }

    /**
     * シーン {@code scene} を描くフレーム（列だけのフレームと違い、描画器がシーンをたどるので、まとめたスクロールコンテナの中身を今のスクロール量で描く）。
     */
    public static RenderFrame frame(DisplayScene scene, DynamicSceneState dyn, Map<String, Keyframes> keyframes, long nowMs) {
        return new RenderFrame(null, PaintOffsets.EMPTY, source(scene, dyn, keyframes), null, nowMs);
    }

    private static SceneSource source(DisplayScene scene, DynamicSceneState dyn, Map<String, Keyframes> keyframes) {
        return new SceneSource(scene, dyn, 0, keyframes, 1f);
    }

    /**
     * 1 回のたどりの結果: 描く順の項目と節の錨の値（{@link #items}）・それぞれの親の錨の値（{@link #parents}。無ければ null）・マスク画像の項目か
     * （{@link #masks}）・まとめたスクロールコンテナの中身（{@link #contents}）。
     */
    public record Walked(List<DisplayItem> items, List<DisplayItem> parents, List<Boolean> masks, List<ScrollContentInfo> contents) {
        /** 位置 {@code i} の親の錨の位置（無ければ -1。錨の値の同一性で引く）。 */
        public int parent(int i) {
            DisplayItem p = parents.get(i);
            if (p == null) return -1;
            for (int k = 0; k < items.size(); k++) if (items.get(k) == p) return k;
            return -1;
        }

        /** 位置 {@code i} がマスク画像の項目か。 */
        public boolean isMask(int i) { return masks.get(i); }
    }

    /**
     * フレーム {@code f} で走査器が描く項目（節の錨を含み、重ね描きを後ろに足す）: シーンは走査器と同じ範囲（利用者の平行移動が無ければビューポートに
     * かかるチャンクだけ）でたどる。シーンが無ければ列。
     */
    public static List<DisplayItem> drawn(RenderFrame f) {
        List<DisplayItem> out = new ArrayList<>();
        if (f.scene() != null) {
            DynamicSceneState d = f.scene().dynamic();
            float[] cull = f.offsets().isEmpty() ? new float[]{0f, 0f, Math.round(d.viewportW), Math.round(d.viewportH)} : null;
            out.addAll(walk(f.scene(), cull).items());
        }
        out.addAll(of(f.overlays()));
        return out;
    }

    /**
     * 重ね描きの詰めた命令 {@code overlays}（{@code OverlayOps}）を、走査器が描くときと同じ丸めで値の項目にしたもの（M3b-4.30b。重ね描きは原点からの
     * 座標で、親もクリップの積み直しも無い）。
     */
    public static List<DisplayItem> of(DrawOps overlays) {
        List<DisplayItem> out = new ArrayList<>();
        OpItem o = new OpItem(false);
        for (DrawOps.Cursor c = new DrawOps.Cursor().reset(overlays); c.next(); ) {
            c.load(o);
            int left = Math.round(c.x()), top = Math.round(c.y());
            o.place(left, top, Math.round(c.x() + c.w()) - left, Math.round(c.y() + c.h()) - top, o.metaClip(), 0f, 0f, null);
            out.add(o.toDisplayItem());
        }
        return out;
    }

    /** HTML を 1 度だけ組んだシーンのフレーム（システムの書体。時刻は {@link RenderFrame#at} で決める。M3b-4.30b で列だけのフレームの代わり）。 */
    public static RenderFrame sceneFrame(String html, int width, int height) {
        return sceneFrame(html, width, height, SystemFonts.system());
    }

    /** 書体 {@code fonts} で {@link #sceneFrame(String, int, int)}。 */
    public static RenderFrame sceneFrame(String html, int width, int height, FontResolver fonts) {
        return SoftwareRendering.frame(html, width, height, fonts).renderFrame();
    }

    /** シーン {@code s} を描く範囲 {@code cull}（ビューポートの座標の minX・minY・maxX・maxY。null なら全部）でたどる。 */
    public static Walked walk(SceneSource s, float[] cull) {
        List<DisplayItem> items = new ArrayList<>(), parents = new ArrayList<>();
        List<Boolean> masks = new ArrayList<>();
        SceneTraversal t = traversal(s);
        // 走査が渡す項目は語から読む読み口（M3b-4.29）なので、値の項目にして並べる。錨は 1 度だけ値にして、子の親の照合に同じ実体を使う
        java.util.Map<WalkAnchor, DisplayItem> anchors = new java.util.IdentityHashMap<>();
        t.walk(s.scene(), s.dynamic(), cull, new SceneTraversal.Visitor() {
            @Override
            public void anchor(WalkAnchor a) {
                items.add(valueOf(a));
                parents.add(a.parent() != null ? valueOf(a.parent()) : null);
                masks.add(false);
            }

            @Override
            public void item(PaintItem item, WalkAnchor parent, boolean mask) {
                items.add(value(item));
                parents.add(parent != null ? valueOf(parent) : null);
                masks.add(mask);
            }

            private DisplayItem valueOf(WalkAnchor a) {
                return anchors.computeIfAbsent(a, k -> value(k.item()));
            }
        });
        return new Walked(items, parents, masks, t.contents());
    }

    /**
     * ビュー {@code ui} の列（{@link #of(UiView)}）から画面の上の位置を読むときに足す描画上の平行移動: 利用者の分に、列で中身を 1 つの節にまとめた
     * スクロールコンテナの中身の今のスクロール量での移動を足す（走査がまとめた中身の節・つまみ・中の sticky の錨に渡す移動と同じ。
     * {@code DisplayItem#resolveAbsolute}。M3b-4.24b で本体の {@code ScrollTranslation} からここへ移した）。
     */
    public static PaintOffsets offsets(UiView ui) {
        PaintOffsets base = ui.paintOffsets();
        List<ScrollContentInfo> contents = contents(ui);
        ScrollState scroll = ui.scrollState();
        if (contents.isEmpty() || scroll == null) return base;
        PaintOffsets out = new PaintOffsets();
        for (int i = 0, n = base.size(); i < n; i++) out.set(base.idAt(i), base.dxAt(i), base.dyAt(i));
        for (ScrollContentInfo info : contents) {
            float dx = scroll.getScrollX(info.node()) - info.sx0();
            float dy = scroll.getScrollY(info.node()) - info.sy0();
            out.setIfActive(info.contentId(), -dx, -dy);
            // つまみは組んだときと同じ整数の位置へ（小数のまま動かすと角の縁の画素が組み直しと違う）
            if (info.thumbVId() != null) out.setIfActive(info.thumbVId(), 0f, Math.round(info.fy0() + info.ky() * dy));
            if (info.thumbHId() != null) out.setIfActive(info.thumbHId(), Math.round(info.fx0() + info.kx() * dx), 0f);
            // 中身の中の sticky の箱: 中身と一緒に動いた分に、貼り付きのずれの増減を足す
            for (var st : info.stickies()) out.setIfActive(st.nodeId(), 0f, st.extraAt(dy));
        }
        return out.snapshot();
    }

    /** 描く項目の値（走査が渡す語の読み口は値の項目にする。列の項目はそのまま）。 */
    public static DisplayItem value(PaintItem p) {
        return p instanceof DisplayItem d ? d : ((OpItem) p).toDisplayItem();
    }

    /** ビュー {@code ui} の列で中身を 1 つの節にまとめたスクロールコンテナ（シーンが無ければ空）。 */
    public static List<ScrollContentInfo> contents(UiView ui) {
        RenderFrame f = ui.renderFrame(null, null, 0L);
        return f.scene() != null ? walk(f.scene(), null).contents() : List.of();
    }

    private static SceneTraversal traversal(SceneSource s) {
        DynamicSceneState dyn = s.dynamic();
        SceneTraversal t = new SceneTraversal(Math.round(dyn.viewportW), Math.round(dyn.viewportH), s.keyframes());
        t.setDevicePixelRatio(s.devicePixelRatio());
        return t;
    }

    /** HTML をレイアウトして組んだ列（アニメーションの補間前。{@link SoftwareRendering#frame}）。 */
    public static List<DisplayItem> displayList(String html, int width, int height, FontResolver fonts) {
        return of(SoftwareRendering.frame(html, width, height, fonts));
    }

    /** システムフォントで {@link #displayList(String, int, int, FontResolver)}。 */
    public static List<DisplayItem> displayList(String html, int width, int height) {
        return displayList(html, width, height, SystemFonts.system());
    }

    /** 文書を 1 度だけ組んだ列（{@link FrameRender#document}）。 */
    public static List<DisplayItem> document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts) {
        return document(doc, w, h, env, scroll, fonts, new InteractionState());
    }

    public static List<DisplayItem> document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts,
                                             InteractionState state) {
        return of(FrameRender.document(doc, w, h, env, scroll, fonts, state));
    }
}
