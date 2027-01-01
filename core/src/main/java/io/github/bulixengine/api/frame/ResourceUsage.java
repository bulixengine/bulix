package io.github.bulixengine.api.frame;

import java.util.Map;
import org.jetbrains.annotations.ApiStatus;

/**
 * 画素の資源の使用量の写し（{@link ResourceBudget#usage}・{@link io.github.bulixengine.api.View#resourceUsage View#resourceUsage}。計画書 BX-313J）。バイトは物理寸法の RGBA8 換算。
 * 復号した画像の画素（{@code cpu.images}）とそのテクスチャ（{@code gpu.images}）は、ビューの間で分け合うので、エンジンの合計だけが 1 度ずつ数える
 * （ビューの分には、動画・拡張が描く面・3D の画像のような、そのビューだけの物が入る）。ホストの場所で描くビュー（{@link io.github.bulixengine.api.View.Builder#hostDevice View.Builder#hostDevice}）の作業用の層
 * （{@code gpu.work}）も分け合うので、同じ。
 *
 * @param cpuBytes      今の CPU のヒープの画素のバイト
 * @param gpuBytes      今の GPU の論理容量のバイト
 * @param cpuPeak       CPU の最大（予算ならビューの合計の最大）
 * @param gpuPeak       GPU の最大
 * @param allocations   作業用の層・保つ層・タイルの面を新しく確保した回数（使い回しは数えない）
 * @param reclaimedBytes 予算と低メモリの知らせで返したバイトの累計
 * @param views         数えたビューの数（閉じたビューは含まない）
 * @param categories    分類ごとの今のバイト（{@code cpu.screen}・{@code cpu.retained}・{@code cpu.images}・{@code gpu.target}・{@code gpu.work}・
 *                      {@code gpu.retained}・{@code gpu.atlas}・{@code gpu.images}・{@code gpu.overlay}）
 */
@ApiStatus.AvailableSince("2.0")
public record ResourceUsage(long cpuBytes, long gpuBytes, long cpuPeak, long gpuPeak, long allocations, long reclaimedBytes, int views,
                            Map<String, Long> categories) {
    public ResourceUsage {
        categories = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(categories)); // 分類の順を保つ
    }
}
