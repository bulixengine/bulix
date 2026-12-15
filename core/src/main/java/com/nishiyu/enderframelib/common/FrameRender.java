package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.css.StyleSheet;
import com.nishiyu.enderframelib.core.dom.InteractionState;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.layout.model.ScrollState;
import com.nishiyu.enderframelib.core.paint.StyleMotion;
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

    /** 1 回のフレームの結果: 不変の描画シーン・動的状態（スクロール等）と、描画器へ渡すシーンの添え物（表示項目の列は持たない。M3b-4c-2b-3b-2b-3）。 */
    public record Frame(DisplayScene scene, PropertyTrees properties, com.nishiyu.enderframelib.core.paint.SceneSource source,
                        com.nishiyu.enderframelib.core.css.StyleMotionLog starts) {
        public Frame(DisplayScene scene, PropertyTrees properties, com.nishiyu.enderframelib.core.paint.SceneSource source) {
            this(scene, properties, source, null);
        }

        /** {@link #renderFrameAt} の時刻 0 の形。 */
        public com.nishiyu.enderframelib.core.paint.RenderFrame renderFrame() {
            return renderFrameAt(0L);
        }

        /**
         * 描画器へ渡す時刻 {@code nowMs} のフレームの値（シーンつき。列は描画器が組む）。シーンが無ければ何も描かないフレーム。この 1 回の
         * フレームのスタイルの解決が見つけた補間（キーフレーム）は時刻 {@code nowMs} に始める（論理の側の {@link StyleMotion}。M3d-6）。同じ値を後の時刻で
         * 描くホストは {@link com.nishiyu.enderframelib.core.paint.RenderFrame#at} で時刻を進める。
         */
        public com.nishiyu.enderframelib.core.paint.RenderFrame renderFrameAt(long nowMs) {
            if (source == null) return new com.nishiyu.enderframelib.core.paint.RenderFrame(null, null, null, null, nowMs);
            MotionFrame motion = MotionFrame.NONE;
            if (starts != null && starts.size() > 0) { // このフレームのスタイルの解決が見つけた補間を、描く時刻に始める
                StyleMotion m = new StyleMotion();
                m.read(starts, source.keyframes(), Math.round(properties.viewportW()), Math.round(properties.viewportH()), nowMs);
                motion = m.advance(scene.root, nowMs);
            }
            com.nishiyu.enderframelib.core.paint.SceneSource s = source;
            if (!motion.isEmpty()) {
                s = new com.nishiyu.enderframelib.core.paint.SceneSource(scene, properties.withTransform(TransformTree.of(scene, motion, null, nowMs)),
                        source.keyframes(), source.devicePixelRatio());
            }
            return new com.nishiyu.enderframelib.core.paint.RenderFrame(null, null, s, null, nowMs);
        }
    }

    /** {@code frame} の結果（1 回だけの描画とテストの道具）。 */
    private static Frame result(V3Frame frame, ScrollState scroll, com.nishiyu.enderframelib.core.css.StyleMotionLog starts) {
        DisplayScene scene = frame.scene();
        if (scene == null) return new Frame(null, null, null);
        PropertyTrees dyn = frame.propertyTrees(scroll);
        return new Frame(scene, dyn, new com.nishiyu.enderframelib.core.paint.SceneSource(scene, dyn, frame.keyframes(),
                frame.devicePixelRatio()), starts); // 補間の始まりもこの 1 回に閉じる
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
     * {@link #document} の、画像の固有の画素数を答える口 {@code imageSizes}（{@code <img>} と背景・マスクの層の大きさ。ビューの画像の読み方と
     * 同じもの。null なら引かない）を渡す形（M9-3B。WPT の木の画像を読む）。
     */
    public static Frame document(Document doc, int w, int h, Map<String, String> env, ScrollState scroll, FontResolver fonts,
                                 InteractionState state, java.util.function.Function<String, int[]> imageSizes) {
        V3Frame frame = new V3Frame();
        frame.imageSizes(imageSizes);
        InteractionState st = state != null ? state : new InteractionState();
        st.bindStyleLookup(frame::styleOf); // 算出スタイル（CSSOM の getComputedStyle と同じ口）はこのフレームの箱の木から読む
        float dpr = doc.sheet != null ? doc.sheet.mediaEnvironment().resolution() : 1f;
        ScrollState effectiveScroll = scroll != null ? scroll : new ScrollState();
        int mark = st.motionLog().size();
        // この 1 回の補間は描く時刻に始まり、その時刻に走っている（M3g-7。始まった時刻で答えるので、どの時刻で描いても同じ集合）
        frame.frame(doc, null, w, h, dpr, env, st, effectiveScroll, fonts, () -> {
            StyleMotion m = new StyleMotion();
            m.read(st.motionLog(), mark, frame.keyframes(), w, h, 0L);
            return m.stackingAt(0L);
        });
        return result(frame, effectiveScroll, st.motionLog().cutFrom(mark)); // 借りた対話の状態の記録に、この 1 回の分を残さない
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
        return result(frame, effectiveScroll, null);
    }
}
