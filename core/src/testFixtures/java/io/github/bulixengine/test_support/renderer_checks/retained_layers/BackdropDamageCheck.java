package io.github.bulixengine.test_support.renderer_checks.retained_layers;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.GpuUnderTest;
import org.junit.jupiter.api.DynamicTest;

import java.util.List;
import java.util.stream.Stream;

/**
 * BX-313I: 背景を読む効果のあるシーンを変える手順（{@link BackdropDamageScenes}）で、範囲の鋏で描いた画素（前のフレームの画素を残す）が毎フレーム
 * 全面で描いた画素と一致し、温まった後に全面にしない。GPU の鋏はタイルへ広げないので、読む範囲の計算を最も厳しく見る。CPU は {@code BackdropDamageTest}。
 */
public final class BackdropDamageCheck {
    private BackdropDamageCheck() { }

    /** シーンと画素比ごとに 1 件。 */
    public static Stream<DynamicTest> everyScene(GpuUnderTest gpu) {
        gpu.require();
        return BackdropDamageScenes.all().stream().flatMap(s -> Stream.of(1f, 1.5f).map(dpr -> DynamicTest.dynamicTest(s.name() + " dpr " + dpr, () -> {
            List<String> full = PartialRepaintCheck.script(s.html(), BackdropDamageScenes.W, BackdropDamageScenes.H, dpr, s.steps(), gpu::open);
            assertEquals(List.of(), full, s.name() + ": 温まった後に全面で描いた");
        })));
    }
}
