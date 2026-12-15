package com.nishiyu.enderframelib.core.paint.emit;

import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Group;
import com.nishiyu.enderframelib.core.paint.port.GpuSink;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;

import java.util.List;

/**
 * 層（グループ・マスク・スクロール保持層）の「GPU に持たせられるか」の問い合わせ窓口。図形の試行を集めた
 * {@link GpuAttempt} の層版で、{@link SoftwareRenderBackend} は {@link GpuSink} を直接呼ばず、ここを通す。
 * 受け取られた（true）なら層の画素は GPU が持ち、CPU は層を確保しない。{@code sink} が null なら常に false。
 */
public final class GpuLayerAttempt {
    private GpuLayerAttempt() {}

    /** マスクの層を GPU で開けるか。 */
    public static boolean beginMask(GpuSink sink) {
        return sink != null && sink.beginMask();
    }

    /** グループの層を GPU で開けるか（フィルター・クリップ・backdrop・混合モード・マスク有無を伝える）。 */
    public static boolean beginGroup(GpuSink sink, Group g, Clip ancestors) {
        if (sink == null) return false;
        LayerSpec spec = g.spec();
        // mask-composite は層ごとに重ねる演算を CPU だけが持つ（中身・マスク・マスクの層を CPU の層で描く。M9-3B ②）
        if (spec != null && (!spec.maskComposites().isEmpty() || spec.composite() != null)) return false;
        // 祖先の切り抜き（M9-1 ①）: GPU へ渡せない部品の数なら CPU が層を持つ。混合の層も GPU で切ってから混ぜる（M9-2G。以前は CPU が層を
        // 持ったが、CPU の画素には GPU が描いた下の絵が無く、透明と混ぜて黒い枠になった）
        com.nishiyu.enderframelib.core.paint.port.GpuClip[] anc = ancestors == null ? null : ancestors.gpuClips();
        if (ancestors != null && anc == null) return false;
        GpuSink.GroupExtras extras = spec != null && (spec.clip() != null || spec.hasBackdrop() || anc != null)
                ? new GpuSink.GroupExtras(g.pose(), spec.clip(), spec.hasBackdrop() ? spec.backdrop() : List.of(),
                spec.hasBackdrop() ? spec.backdropShape() : null, anc) : null;
        return sink.beginGroup(g.opacity(), spec != null ? spec.filters() : List.of(), g.map(),
                spec != null && spec.masked(), spec != null && spec.maskLuminance(),
                spec != null ? spec.blend() : BlendMode.NORMAL, extras);
    }

    /** GPU が持つ層（マスクならマスク）を閉じる。 */
    public static void end(GpuSink sink, boolean mask) {
        if (mask) sink.endMask();
        else sink.endGroup();
    }

}
