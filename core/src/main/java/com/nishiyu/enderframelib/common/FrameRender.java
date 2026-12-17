package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.css.MotionTable;
import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.paint.scene.DisplayScene;
import com.nishiyu.enderframelib.core.paint.scene.MotionFrame;
import com.nishiyu.enderframelib.core.paint.scene.PropertyTrees;
import com.nishiyu.enderframelib.core.paint.scene.TransformTree;
import com.nishiyu.enderframelib.core.text.model.FontResolver;

import java.util.List;
import java.util.Map;

/**
 * 記憶を持ち越さない 1 回だけのフレーム（M3b-2）。文書（または要素の部分木）から、箱の木 → 断片木 → {@code DisplayScene} → 表示リストを 1 度だけ作る。
 * 状態は呼び出しの中に閉じ、前回の木も記憶も持たない（対話のある画面は {@link EngineView} / {@link StandaloneHost} を使う）。
 */
public final class FrameRender {
    private FrameRender() { }

    /**
     * 1 回のフレームの結果: 不変の描画シーン・動的状態（スクロール等）と、描画器へ渡すシーンの添え物（表示項目の列は持たない。M3b-4c-2b-3b-2b-3）。
     * {@code motion} はこのフレームの組み立てが始めた補間の表（M9-4 ⑦。時刻 {@code motionOrigin} に始めた。無ければ null）。
     */
    public record Frame(DisplayScene scene, PropertyTrees properties, com.nishiyu.enderframelib.core.paint.SceneSource source, MotionTable motion,
                        long motionOrigin) {
        public Frame(DisplayScene scene, PropertyTrees properties, com.nishiyu.enderframelib.core.paint.SceneSource source) {
            this(scene, properties, source, null, 0L);
        }

        /** {@link #renderFrameAt} の時刻 0 の形。 */
        public com.nishiyu.enderframelib.core.paint.RenderFrame renderFrame() {
            return renderFrameAt(0L);
        }

        /**
         * 描画器へ渡す時刻 {@code nowMs} のフレームの値（シーンつき。列は描画器が組む）。シーンが無ければ何も描かないフレーム。この 1 回の
         * フレームの組み立てが始めた補間（描画の側のチャネルの曲線）は時刻 {@code nowMs} に始めたものにずらす（M3d-6・M9-4 ⑦）。同じ値を後の
         * 時刻で描くホストは {@link com.nishiyu.enderframelib.core.paint.RenderFrame#at} で時刻を進める。
         */
        public com.nishiyu.enderframelib.core.paint.RenderFrame renderFrameAt(long nowMs) {
            if (source == null) return new com.nishiyu.enderframelib.core.paint.RenderFrame(null, null, null, null, nowMs);
            MotionFrame moving = motion != null ? ViewMotion.frameAt(motion, motionOrigin).rebased(motionOrigin, nowMs) : MotionFrame.NONE;
            com.nishiyu.enderframelib.core.paint.SceneSource s = source;
            if (!moving.isEmpty()) {
                s = new com.nishiyu.enderframelib.core.paint.SceneSource(scene, properties.withTransform(TransformTree.of(scene, moving, null, nowMs)),
                        source.keyframes(), source.devicePixelRatio());
            }
            return new com.nishiyu.enderframelib.core.paint.RenderFrame(null, null, s, null, nowMs);
        }
    }

    /** {@code frame} の結果（1 回だけの描画とテストの道具）。 */
    private static Frame result(V3Frame frame, ScrollState scroll, MotionTable motion, long motionOrigin) {
        DisplayScene scene = frame.scene();
        if (scene == null) return new Frame(null, null, null);
        PropertyTrees dyn = frame.propertyTrees(scroll);
        return new Frame(scene, dyn, new com.nishiyu.enderframelib.core.paint.SceneSource(scene, dyn, frame.keyframes(),
                frame.devicePixelRatio()), motion, motionOrigin);
    }

    /**
     * 文書 {@code doc} を大きさ {@code w}×{@code h} で組んで描く。{@code state} は対話の状態（:hover など。無ければ新しい空の状態）で、
     * 算出スタイルの読み口（{@link InteractionState#computedStyleOf}）をこのフレームの箱の木に結ぶ（ビューの状態は渡さない）。
     */
    public static Frame document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts,
                                 InteractionState state) {
        return document(doc, w, h, env, scroll, fonts, state, null);
    }

    /**
     * {@link #document} の、画像の固有の画素数と SVG の文書を答える口 {@code images}（{@code <img>} と背景・マスクの層。ビューの画像の
     * 読み方と同じもの。null なら引かない）を渡す形（M9-3B。WPT の木の画像を読む）。
     */
    public static Frame document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts,
                                 InteractionState state, com.nishiyu.enderframelib.core.box.ViewImages images) {
        return document(doc, w, h, env, scroll, fonts, state, images, true);
    }

    /**
     * {@link #document} の、ビューポートのスクロールバーを描くか {@code viewportScrollbars} を渡す形（M8-23。WPT の参照の比べ合いはブラウザの
     * 撮り方と同じくビューポートのスクロールバーを描かない）。
     */
    public static Frame document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts,
                                 InteractionState state, com.nishiyu.enderframelib.core.box.ViewImages images, boolean viewportScrollbars) {
        V3Frame frame = new V3Frame();
        frame.viewportScrollbars(viewportScrollbars);
        frame.images(images);
        InteractionState st = state != null ? state : new InteractionState();
        st.bindStyleLookup(frame::styleOf); // 算出スタイル（CSSOM の getComputedStyle と同じ口）はこのフレームの箱の木から読む
        float dpr = doc.sheet != null ? doc.sheet.mediaEnvironment().resolution() : 1f;
        ScrollState effectiveScroll = scroll != null ? scroll : new ScrollState();
        // この 1 回の補間は、状態が決めた時刻（決めていなければ 0。実時計を読まない）に始め、描く時刻へずらす（renderFrameAt）。走っている補間の
        // 重ねの文脈は始めた時刻で答える（M3g-7。始まった時刻の集合なので、どの時刻で描いても同じ集合）
        long set = st.animationTimeSetting();
        long origin = set != Long.MIN_VALUE ? set : 0L;
        st.setAnimationTime(origin);
        try {
            frame.frame(doc, null, w, h, dpr, env, st, effectiveScroll, fonts, () -> ViewMotion.stackingAt(st.animator().table(), origin));
        } finally {
            st.setAnimationTime(set);
        }
        st.publishMotion();
        return result(frame, effectiveScroll, st.motionTable(), origin);
    }

    /** {@link #document} の、空の対話の状態・空のスクロールの状態の形。 */
    public static Frame document(Document doc, int w, int h, FontResolver fonts) {
        return document(doc, w, h, Map.of(), new ScrollState(), fonts, new InteractionState());
    }

    /**
     * 要素 {@code root} の部分木だけを、ビューポート {@code w}×{@code h} の根として組んで描く（HUD の追跡表示など、文書の一部を
     * 別の面に描く用）。根の継承は初期値から始まる。
     */
    public static Frame subtree(HtmlNode root, StyleSheet sheet, int w, int h, ScrollState scroll, FontResolver fonts) {
        V3Frame frame = new V3Frame();
        ScrollState effectiveScroll = scroll != null ? scroll : new ScrollState();
        frame.subtree(root, sheet, w, h, effectiveScroll, fonts);
        return result(frame, effectiveScroll, null, 0L);
    }
}
