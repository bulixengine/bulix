package io.github.bulixengine.core.l4_paint.paint_item.layer_effect;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * フィルターの段の分け方は {@link FilterStage#of} の 1 か所（BX-357 B4。以前は CPU の {@code LayerFx} と GPU の {@code GpuEffects} が同じ
 * 分け方を 1 つずつ持っていた）。色の行列と不透明度の連続は 1 段に畳み（行列は先に書いたものから掛ける）、ぼかしと影はそれぞれ 1 段で、
 * 影を挟んだ色は影の前後の 2 段に分かれる。CPU・GL・Vulkan の画素は {@code FilterAndBlendTest}・{@code ColorFilterPixelTest}・
 * {@code GpuBaselineTest} が見る。
 */
class FilterStageTest {

    private static final float[] SEPIA = {0.393f, 0.769f, 0.189f, 0, 0.349f, 0.686f, 0.168f, 0, 0.272f, 0.534f, 0.131f, 0};
    private static final float[] HALF = {0.5f, 0, 0, 0.1f, 0, 0.5f, 0, 0.2f, 0, 0, 0.5f, 0.3f};

    private static String kinds(List<FilterStage> stages) {
        List<String> out = new ArrayList<>();
        for (FilterStage s : stages) out.add(switch (s.kind()) {
            case FilterStage.COLOR -> "C";
            case FilterStage.BLUR -> "B";
            default -> "D";
        });
        return String.join("", out);
    }

    @Test
    void colorMatricesAndOpacitiesFoldIntoOneStage() {
        List<FilterStage> s = FilterStage.of(List.of(FilterOp.color(SEPIA), new FilterOp(FilterOp.Kind.OPACITY, null, 0.5f, 0, 0, 0),
                FilterOp.color(HALF), new FilterOp(FilterOp.Kind.OPACITY, null, 0.4f, 0, 0, 0)));
        assertEquals("C", kinds(s));
        assertEquals(0.2f, s.getFirst().opacity(), 1e-6f, "不透明度は積");
        assertArrayEquals(FilterOp.optimize(List.of(FilterOp.color(SEPIA), FilterOp.color(HALF))).getFirst().matrix(), s.getFirst().matrix(), 1e-6f,
                "行列は先に書いた sepia から掛ける（optimize と同じ順）");
        List<FilterStage> only = FilterStage.of(List.of(FilterOp.color(SEPIA)));
        assertSame(SEPIA, only.getFirst().matrix(), "1 つだけの行列は写さない");
        assertNull(FilterStage.of(List.of(new FilterOp(FilterOp.Kind.OPACITY, null, 0.5f, 0, 0, 0))).getFirst().matrix(), "不透明度だけなら行列は無い");
    }

    @Test
    void blurAndShadowSplitTheColorStages() {
        List<FilterStage> s = FilterStage.of(List.of(FilterOp.color(SEPIA), new FilterOp(FilterOp.Kind.BLUR, null, 3f, 0, 0, 0),
                new FilterOp(FilterOp.Kind.OPACITY, null, 0.5f, 0, 0, 0), new FilterOp(FilterOp.Kind.DROP_SHADOW, null, 2f, 4f, -5f, 0x80ff0000),
                FilterOp.color(HALF)));
        assertEquals("CBCDC", kinds(s), "ぼかし・影の前後の色は別の段");
        assertEquals(3f, s.get(1).sigma());
        FilterStage drop = s.get(3);
        assertEquals(2f, drop.sigma());
        assertEquals(4f, drop.dx());
        assertEquals(-5f, drop.dy());
        assertEquals(0x80ff0000, drop.color());
        assertSame(HALF, s.get(4).matrix());
        assertEquals(1f, s.get(4).opacity());
        assertEquals("", kinds(FilterStage.of(List.of())));
    }

    @Test
    void theListIsNewAndMayBeTrimmedByTheCaller() {
        List<FilterOp> ops = List.of(new FilterOp(FilterOp.Kind.BLUR, null, 1f, 0, 0, 0), FilterOp.color(SEPIA));
        List<FilterStage> s = FilterStage.of(ops);
        s.removeLast(); // GPU は最後の色の段を合成の最終色へ回す
        assertEquals("B", kinds(s));
        assertEquals("BC", kinds(FilterStage.of(ops)), "前の結果を変えても次の列は変わらない");
    }
}
