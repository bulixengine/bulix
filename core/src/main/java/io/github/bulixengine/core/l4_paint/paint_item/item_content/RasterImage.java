package io.github.bulixengine.core.l4_paint.paint_item.item_content;

import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageEntry;

/**
 * エンジンが描いた画像（inline の {@code svg}・SVG の {@code <img>}・SVG の背景とマスクの層）の画素と固有の大きさ（BX-323B ②）。描く項目が
 * 画素を直に持ち、描画器はホストの画像の読み手（{@code ImageProvider}）を通さずに貼る。
 *
 * <p>何が壊れていたか: 以前は項目の文字に {@code raster:<鍵>@<幅>x<高さ>} を書き、描画器と画像の読み手が描くたびに文字を区切り直して
 * プロセスに 1 つの置き場から鍵で引き直した。ホストの読み手（MOD）は {@code raster:} を見分けて既定の読み手へ回す決まりを写していた。</p>
 *
 * @param entry      描いた画素と版（同じ内容・大きさ・色・持ち主なら同じ値。項目の比較は値の等しさで照らす）
 * @param cssWidth   固有の幅（CSS px。{@code object-fit} の縦横比の基準。画素の数とは DPR の分だけ違う）
 * @param cssHeight  固有の高さ（CSS px）
 */
public record RasterImage(RasterImageEntry entry, int cssWidth, int cssHeight) implements ItemContent {
    public RasterImage {
        java.util.Objects.requireNonNull(entry, "entry");
    }
}
