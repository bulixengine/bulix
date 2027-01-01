package io.github.bulixengine.test_support.renderer_checks;

import io.github.bulixengine.core.l4_paint.gpu_renderer.RetainRefusalCheck;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.WorkLayerExtentCheck;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.retained_layers.BackdropDamageCheck;
import io.github.bulixengine.test_support.renderer_checks.retained_layers.RepaintedPagesCheck;
import io.github.bulixengine.test_support.renderer_checks.retained_layers.RetainedLayersCheck;
import io.github.bulixengine.test_support.renderer_checks.retained_layers.ViewportScrollCheck;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * GPU の描画器が、前のフレームの画素と層を使い回して描いた絵の検証の一覧。どれも、新しい描画器で全面に描いた画素か、CPU の描画器の画素と比べる。
 * OpenGL（{@code GlRetainedLayersTest}）と Vulkan（{@code VkRetainedLayersTest}）が同じ一覧を通る。ここには呼び出しだけを並べ、場面と期待する値は
 * 呼び先の型に置く。
 */
public abstract class RetainedLayersContract {
    /** 検証する描画器。 */
    protected abstract GpuUnderTest gpu();

    // ---- 変わった範囲だけを描き直す

    @Test
    void animationLabMatchesAFullRepaintEveryFrame() throws Exception { RepaintedPagesCheck.animationLab(gpu()); }

    @Test
    void nestedMotionInsideLayersMatchesAFullRepaint() { RepaintedPagesCheck.nestedMotionInsideLayers(gpu()); }

    @Test
    void scatteredMotionAcrossScissorRectsMatchesAFullRepaint() { RepaintedPagesCheck.scatteredMotion(gpu()); }

    @Test
    void groupWithItemsOutsideTheRepaintMatchesAFullRepaint() { RepaintedPagesCheck.groupWithItemsOutsideTheRepaint(gpu()); }

    @Test
    void routedAbsoluteBoxOutsideTheStackingContextMatchesAFullRepaint() { RepaintedPagesCheck.absoluteBoxOutsideTheStackingContext(gpu()); }

    @TestFactory
    Stream<DynamicTest> everyBackdropSceneMatchesAFullRepaintWithoutRepaintingEverything() { return BackdropDamageCheck.everyScene(gpu()); }

    // ---- 層を保つ

    @Test
    void transformOpacityFilterAndBlendLayersMatchAFullRepaint() { RetainedLayersCheck.effectsOnTheLayer(gpu()); }

    @Test
    void layersInsideGroupEffectsMatchAFullRepaint() { RetainedLayersCheck.insideGroupEffects(gpu()); }

    @Test
    void anUnacceptableLayerFallsBackWithTheSamePixels() { RetainedLayersCheck.aShapeThatCannotBeRetained(gpu()); }

    @Test
    void retainedLayersMatchTheCpuRetainedLayers() { RetainedLayersCheck.sameAsTheCpu(gpu()); }

    @Test
    void layersEnteringAndLeavingWithAnAnimationRepaintOnlyTheirArea() { RetainedLayersCheck.enteringAndLeavingWithAnAnimation(gpu()); }

    // ---- 断った層を試し直す

    @Test
    void aFadeToZeroKeepsRetaining() { RetainRefusalCheck.aFadeToZeroKeepsRetaining(gpu()); }

    @Test
    void anotherAncestorTransformIsTriedAgain() { RetainRefusalCheck.anotherAncestorTransformIsTriedAgain(gpu()); }

    @Test
    void anotherScaleIsTriedOnce() { RetainRefusalCheck.anotherScaleIsTriedOnce(gpu()); }

    @Test
    void anotherDocumentIsTriedAgain() { RetainRefusalCheck.anotherDocumentIsTriedAgain(gpu()); }

    // ---- 文書の全体をスクロールする

    @Test
    void partialRepaintMatchesAFullRepaintWhileTheViewportScrolls() { ViewportScrollCheck.partialRepaint(gpu()); }

    @Test
    void scrolledFramesAgreeWithTheCpu() { ViewportScrollCheck.sameAsTheCpu(gpu()); }

    // ---- 効果の作業用の層

    @Test
    void roundedUpLayersMatchExactLayersForEveryEffect() { WorkLayerExtentCheck.roundedUpLayersMatchExactLayers(gpu()); }

    @Test
    void aWidthSweepMatchesExactLayersEveryFrame() { WorkLayerExtentCheck.aWidthSweepMatchesExactLayers(gpu()); }

    @Test
    void aBlurNearTheScreenEdgesFollowsTheGaussian() { WorkLayerExtentCheck.aBlurNearTheScreenEdgesFollowsTheGaussian(gpu()); }

    @Test
    void aRefusedGroupFallsBackToTheCpuWithTheSamePicture() { WorkLayerExtentCheck.aRefusedGroupFallsBackToTheCpu(gpu()); }

    @Test
    void theBudgetNeverChangesThePicture() { WorkLayerExtentCheck.theBudgetNeverChangesThePicture(gpu()); }
}
