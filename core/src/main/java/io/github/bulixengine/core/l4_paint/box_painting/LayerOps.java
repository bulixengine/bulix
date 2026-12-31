package io.github.bulixengine.core.l4_paint.box_painting;

import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.Transform2D;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l4_paint.scene_building.draw_ops.DrawOps;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 層 1 つの描画命令を作る（BX-190。{@link SceneEmitter} が層を新しく作ったときだけ呼ぶ）。
 *
 * <p>層を位置 0（原点の節も 0）に置いて項目の生成器を走らせ、祖先（原点の節・親の錨・祖先の文字色のアニメーション・箱のクリップ）は
 * 組み立て（{@code ItemComposer#composeLayer}）まで残す。命令の座標は層自身か原点の節からの float で、層の位置に依らない。
 * 読むのは箱の入力 {@link BoxPaint} だけ（BX-399C。以前は作りかけの層を読んだ）。</p>
 */
public final class LayerOps implements SceneEmitter.OpsSource {
    private final AtomicInteger fragIds = new AtomicInteger();
    private final BoxItemPainter painter;
    private final OpList ops = new OpList();
    private int viewportW, viewportH;

    public LayerOps(int viewportW, int viewportH, Map<String, Keyframes> keyframes) {
        this.viewportW = viewportW;
        this.viewportH = viewportH;
        this.painter = new BoxItemPainter(viewportW, viewportH, keyframes != null ? keyframes : Map.of(), fragIds);
    }

    /** 1 CSS px が何画素か（画像の解像度の選び方に効く）。変えたらシーンを作り直す。 */
    public void setDevicePixelRatio(float dpr) {
        painter.decor.setDevicePixelRatio(dpr);
    }

    @Override
    public DrawOps ops(BoxPaint box, int vw, int vh) {
        if (vw != viewportW || vh != viewportH) {
            viewportW = vw;
            viewportH = vh;
            painter.setViewport(vw, vh);
        }
        ops.beginDeferred(box.runs);
        fragIds.set(0);
        painter.drawBox(ops, box, 0f, 0f, 0f, 0f, null, null, false, PaintSupport.hasOwnNode(box), false);
        DrawOps out = ops.freeze();
        ops.clear();
        return out;
    }

    /** マスクも箱と同じく位置 0 で作る（読むのは箱の値と画像だけ）。走査は箱の錨の子として、箱の今の位置に置く。 */
    @Override
    public DrawOps mask(BoxPaint box) {
        ops.beginDeferred(DrawOps.EMPTY);
        fragIds.set(0);
        painter.drawMask(ops, box, 0f, 0f, PaintSupport.hasOwnNode(box));
        DrawOps out = ops.freeze();
        ops.clear();
        return out;
    }

    @Override
    public AnimationSpec textColorAnimation(BoxPaint box) {
        // 箱の命令を作るとき（BoxItemPainter#drawPlacedBox）と同じ値で引き、読んだ結果を使う（読むのは文字色だけなので、大きさと背景色は効かない）
        return painter.anim.parseAnimationDef(box.style, Transform2D.refW(box), Transform2D.refH(box),
                box.style.typed().backgroundColor()).withChannels(AnimationSpec.CH_COLOR);
    }
}
