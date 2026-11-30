package com.nishiyu.enderframelib.core;

import com.nishiyu.enderframelib.core.layout.LayoutTaskPool;

/**
 * 計測の入口（ゲート・ベンチ・診断の {@code main}）が、起動引数の設定をエンジンへ渡す口（M3b-4.31）。
 *
 * <p>エンジンの本体はシステムプロパティを読まない（{@code SystemPropertyRatchetTest}）。ワーカー数の {@code -Denderframe.threads=N}
 * （ゲートの子 JVM・{@code scripts/ab-gate.ps1}・{@code -Pthreads}）を読むのはホスト（MOD）と、この口を呼ぶ計測の入口だけ。</p>
 */
public final class MeasureEntry {
    private MeasureEntry() {}

    /** 起動引数 {@code -Denderframe.threads=N} があれば、エンジンのワーカー数をその値にする（1 なら直列）。 */
    public static void applyWorkerThreads() {
        Integer threads = Integer.getInteger("enderframe.threads");
        if (threads != null) LayoutTaskPool.setWorkerThreads(threads);
    }
}
