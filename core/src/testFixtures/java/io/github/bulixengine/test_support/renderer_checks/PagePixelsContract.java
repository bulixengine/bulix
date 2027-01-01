package io.github.bulixengine.test_support.renderer_checks;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.page_pixels.BlurredShadowCheck;
import io.github.bulixengine.test_support.renderer_checks.page_pixels.ImageCoverCheck;
import io.github.bulixengine.test_support.renderer_checks.page_pixels.ImageRenderingCheck;
import io.github.bulixengine.test_support.renderer_checks.page_pixels.PasswordFieldCheck;
import io.github.bulixengine.test_support.renderer_checks.page_pixels.RootGroupCanvasCheck;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * GPU の描画器が描いた頁の画素の検証の一覧。OpenGL（{@code GlPagePixelsTest}）と Vulkan（{@code VkPagePixelsTest}）が同じ一覧を通る。
 * ここには呼び出しだけを並べ、場面と期待する値は呼び先の型に置く。
 */
public abstract class PagePixelsContract {
    /** 検証する描画器。 */
    protected abstract GpuUnderTest gpu();

    // ---- 影

    @Test
    void sharpShadowCornersMatchTheGaussian() { BlurredShadowCheck.aSharpCornerIsAQuarter(gpu()); }

    @Test
    void roundedShadowsMatchTheCpu() { BlurredShadowCheck.roundedAndEllipticalCorners(gpu()); }

    @Test
    void insetShadowsMatchTheCpu() { BlurredShadowCheck.insetShadows(gpu()); }

    // ---- 頁の地の色と、根の効果

    @Test
    void blendModesDoNotMixWithTheCanvasColor() { RootGroupCanvasCheck.blendModes(gpu()); }

    @Test
    void backdropFiltersReadTheCanvasColor() { RootGroupCanvasCheck.backdropFilter(gpu()); }

    @Test
    void partialRepaintsKeepTheCanvasColor() { RootGroupCanvasCheck.partialRepaint(gpu()); }

    // ---- 画像

    @Test
    void imageRenderingTakesTheSamePixelsAsTheCpu() { ImageRenderingCheck.everyValue(gpu()); }

    @Test
    void smoothImagesEndWhereTheCpuEndsThem() { ImageRenderingCheck.smoothImagesAtTheirEdges(gpu()); }

    @Test
    void stretchedImagesKeepTheirBorders() { ImageRenderingCheck.stretchedImages(gpu()); }

    @Test
    void imagesThatCoverThePageDrawTheSamePixels() { ImageCoverCheck.everyPageLooksTheSame(gpu()); }

    @Test
    void imagesThatEndInsideAPixelAreLeftAlone() { ImageCoverCheck.aPageThatEndsInsideAPixelIsLeftAlone(gpu()); }

    @Test
    void coveringImagesStayRightOnEveryFrame() { ImageCoverCheck.everyFrameLooksTheSame(gpu()); }

    // ---- パスワード

    @Test
    void passwordsOfTheSameLengthHaveTheSamePixels() { assertEquals(List.of(), PasswordFieldCheck.run(gpu()::open)); }
}
