package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.box_painting.BoxItemPainter;
import io.github.bulixengine.core.l4_paint.box_painting.OpList;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.BoxPaint;
import io.github.bulixengine.core.l4_paint.paint_item.PaintParts;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * {@code background-clip: text} の箱 1 つの、背景を切るマスクの文字（BX-323B ②）。走査が箱を組む間だけ組み立て（{@link ItemComposer#clipText}）へ
 * 渡し、組み立ては背景の項目の並びの直後に {@link #emit} で文字を差し込む。文字は箱と流れの中・浮動の子孫の文字（位置指定で流れの外へ出た子孫は
 * 含めない。CSS Backgrounds 4 §2.3 {@code text}）で、初めて要る時に 1 度だけ作る（毎回の走査で作る: 子孫の文字が変われば次の走査が拾う）。
 *
 * <p>以前は箱を重ねの文脈にして部分木全体を 1 枚の層に描き、その層を文字で切った。子孫の背景・枠と {@code z-index} の負の位置指定の子まで
 * 文字の形に切られ（{@code clip-text-out-of-flow-child}）、文字の無い断片では切るものが無いとしてマスクを外し、背景が全面に出た
 * （{@code clip-text-fragmentation}）。</p>
 */
final class ClipTextMasks implements ItemComposer.ClipTextMask {
    /** 背景の項目の組み立ての途中で文字を組むので、走査の組み立て器とは別に持つ。 */
    private final ItemComposer composer = new ItemComposer();
    private final OpList ops = new OpList();
    private final List<BoxItemPainter.MaskText> texts = new ArrayList<>();
    private final BoxItemPainter painter;
    private final AtomicInteger fragIds;
    private WalkBox box;
    private WalkBox origin;
    private SceneTraversal.Visitor out;
    private boolean built;

    ClipTextMasks(BoxItemPainter painter, AtomicInteger fragIds) {
        this.painter = painter;
        this.fragIds = fragIds;
    }

    /** 箱 {@code box}（原点の節 {@code origin}。無ければ null）を受け手 {@code v} へ組む間のマスク。 */
    ItemComposer.ClipTextMask begin(WalkBox box, WalkBox origin, SceneTraversal.Visitor v) {
        this.box = box;
        this.origin = origin;
        this.out = v;
        this.built = false;
        return this;
    }

    void end() {
        box = null;
        origin = null;
        out = null;
        texts.clear();
        ops.clear();
    }

    @Override
    public boolean isEmpty() {
        build();
        return ops.isEmpty();
    }

    @Override
    public void emit(WalkAnchor parent) {
        build();
        composer.composeMask(ops, origin, box, parent, out);
    }

    private void build() {
        if (built) return;
        built = true;
        texts.clear();
        collect(box, texts);
        ops.beginLocal(box.x(), box.y());
        int saved = fragIds.get();
        fragIds.set(PaintParts.MASK_TEXT_BASE);
        try {
            painter.drawClipTextMask(ops, BoxPaint.of(box.layer), WalkSupport.boxHasOwnNode(box), origin != null, texts);
        } finally {
            fragIds.set(saved);
        }
    }

    /** マスクの文字にする子孫の文字の層（描く順。表示しない子と、位置指定で流れの外へ出た子の部分木は飛ばす）と、その原点の節の左上。 */
    static void collect(WalkBox box, List<BoxItemPainter.MaskText> out) {
        for (WalkBox child : box.paintChildren()) {
            if (child.displayNone() || child.layer.isAbsolute() || child.layer.isFixed()) continue;
            if (child.def.role() == io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.TEXT) {
                boolean self = child.layer.runsFromSelf(); // 断片の座標の基準（BX-173B）
                out.add(new BoxItemPainter.MaskText(BoxPaint.of(child.layer), self ? child.x() : child.originX(), self ? child.y() : child.originY()));
            } else {
                collect(child, out);
            }
        }
    }
}
