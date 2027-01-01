package io.github.bulixengine.api.frame;

import org.jetbrains.annotations.ApiStatus;

/**
 * GPU で描いた結果をコピーなしでホストへ渡すハンドル。ネイティブハンドルの寿命は面（{@code View}）と同じで、
 * 面を閉じる・大きさを変える・見えない面が描画先を返す（{@link io.github.bulixengine.api.View#setVisible View#setVisible}）と無効になる。所有権は面にあるので、ホストは破棄しない。行はどの API でも上から並ぶ（v = 0 が面の上の辺。
 * OpenGL のテクスチャも同じ向きで、GL の既定の描画先〈下から上〉へ貼るホストは v を返す）。
 *
 * <p><b>縮めて貼る</b>（BX-397）: テクスチャは 1 段（ミップマップは無い）で、中身の書き手はエンジンだけ。遠くの看板のように縮めて貼るホストは、
 * API ごとに次のようにする。</p>
 * <ul>
 * <li>OpenGL: {@code glGenerateMipmap} でミップマップを作り、読み方（{@code GL_TEXTURE_MIN_FILTER}・{@code GL_TEXTURE_MAG_FILTER}・
 *     {@code GL_TEXTURE_WRAP_S/T}・異方性）を変えてよい。元へ戻さなくても、エンジンの続く描画は変わらない。ミップマップは写しで、面を描き直しても
 *     追いつかないので、描き直すたび（{@link io.github.bulixengine.api.View#render(FrameSnapshot, double) View#render(FrameSnapshot, double)}・{@link io.github.bulixengine.api.View#frame View#frame} が true を返すたび）に作り直す。1 段目（level 0）の中身と、
 *     {@code GL_TEXTURE_BASE_LEVEL} は変えない。</li>
 * <li>Vulkan: 画像は 1 段で作ってあり、段を足せない。ミップマップを持つホストの画像の 1 段目へ写し、残りの段をそこで作る。</li>
 * </ul>
 *
 * @param kind   {@code handle} の意味
 * @param handle ネイティブハンドル
 * @param width  画素の幅（CSS px × devicePixelRatio）
 * @param height 画素の高さ
 */
@ApiStatus.AvailableSince("2.0")
public record TextureHandle(TextureKind kind, long handle, int width, int height) {
    public TextureHandle {
        java.util.Objects.requireNonNull(kind, "kind");
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("size must be positive");
    }
}
