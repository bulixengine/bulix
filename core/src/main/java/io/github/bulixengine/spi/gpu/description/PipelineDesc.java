package io.github.bulixengine.spi.gpu.description;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 描く口の記述。{@code shader} は頂点・フラグメントの対で、装置は名前で一覧を引かず渡されたプログラムをそのまま組む（BX-365A）。
 *
 * @param blend        色の合わせ方
 * @param depthCompare 奥行きの比べ方（{@code null} なら奥行きを読まず、書きもしない）
 * @param depthWrite   描いた画素の奥行きを書くか
 * @param colorWrite   色を書くか（偽なら奥行きだけ）
 */
@ApiStatus.AvailableSince("2.0")
public record PipelineDesc(ShaderProgram shader, BlendOp blend, @Nullable CompareOp depthCompare, boolean depthWrite, boolean colorWrite,
                           CullMode cullMode, VertexLayout vertexLayout) {
    public PipelineDesc {
        if (shader == null) throw new IllegalArgumentException("shader が無い");
        if (depthWrite && depthCompare == null) throw new IllegalArgumentException("奥行きを比べずに書くことはできない（ALWAYS を使う）");
        if (blend == null) blend = BlendOp.NONE;
        if (cullMode == null) cullMode = CullMode.NONE;
        if (vertexLayout == null) vertexLayout = VertexLayout.NONE;
    }

    /** 奥行きを使わない、全面や図形の描画。 */
    public PipelineDesc(ShaderProgram shader, BlendOp blend) {
        this(shader, blend, null, false, true, CullMode.NONE, VertexLayout.NONE);
    }
}
