package com.nishiyu.enderframelib.api;

import java.util.Map;
import org.jetbrains.annotations.ApiStatus;

/**
 * 画素の資源の使用量の写し（{@link ResourceBudget#usage}・{@link WebViewSurface#resourceUsage}。計画書 M9-2J）。バイトは物理寸法の RGBA8 換算。
 *
 * @param cpuBytes      今の CPU のヒープの画素のバイト
 * @param gpuBytes      今の GPU の論理容量のバイト
 * @param cpuPeak       CPU の最大（予算なら面の合計の最大）
 * @param gpuPeak       GPU の最大
 * @param allocations   作業用の層・保つ層・タイルの面を新しく確保した回数（使い回しは数えない）
 * @param reclaimedBytes 予算と低メモリの知らせで返したバイトの累計
 * @param views         数えた面の数（閉じた面は含まない）
 * @param categories    分類ごとの今のバイト（{@code cpu.screen}・{@code cpu.retained}・{@code gpu.target}・{@code gpu.work}・
 *                      {@code gpu.retained}・{@code gpu.atlas}・{@code gpu.images}・{@code gpu.overlay}）
 */
@ApiStatus.AvailableSince("2.0")
public record ResourceUsage(long cpuBytes, long gpuBytes, long cpuPeak, long gpuPeak, long allocations, long reclaimedBytes, int views,
                            Map<String, Long> categories) {
    public ResourceUsage {
        categories = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(categories)); // 分類の順を保つ
    }
}
