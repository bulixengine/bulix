package io.github.bulixengine.spi;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.spi.element.HostDrawSlot;
import io.github.bulixengine.spi.font.HostTextRun;
import io.github.bulixengine.spi.gpu.description.VertexAttr;
import io.github.bulixengine.spi.gpu.description.VertexLayout;
import io.github.bulixengine.spi.image.SurfaceImage;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 拡張とホストが受け渡す値の制約（計画書 §2.5 の BX-367C ③）。画素の数を {@code long} で照合すること、描く枠と文字の片が
 * 正の画素の寸法・非 null の名前・変えられない属性の写しを保証すること、配列を持つ値の写しと比べ方を、公開の型だけで確かめる。
 */
class ExtensionValuesTest {

    // ---- SurfaceImage: 画素の数は long で照合する ----

    @Test
    void aPixelCountThatOverflowsAnIntIsRejected() {
        // 65536 × 65537 は int で 65536 に戻る。以前の照合（int の積）はこの配列を通していた
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> new SurfaceImage(65536, 65537, new int[65536], 1f, 1f));
        assertTrue(e.getMessage().contains("65536x65537"), e.getMessage());
        // 65536 × 65536 は int で 0 になり、空の配列が通っていた
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(65536, 65536, new int[0]));
    }

    @Test
    void emptyOrMissingPixelsAndNonPositiveSizesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(1, 1, new int[0]));
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(1, 1, null));
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(0, 0, new int[0]));
        assertThrows(IllegalArgumentException.class, () -> SurfaceImage.of(-1, -1, new int[1]));
        assertThrows(IllegalArgumentException.class, () -> new SurfaceImage(1, 1, new int[1], Float.NaN, 1f));
        assertEquals(6, SurfaceImage.of(3, 2, new int[6]).argb().length);
    }

    @Test
    void surfaceImagesCompareTheirPixelsByIdentity() {
        int[] px = {1, 2};
        assertEquals(SurfaceImage.of(2, 1, px), SurfaceImage.of(2, 1, px), "同じ配列なら同じ画像（エンジンは同じ配列を 1 度だけ写す）");
        assertNotEquals(SurfaceImage.of(2, 1, px), SurfaceImage.of(2, 1, px.clone()), "中身が同じでも別の配列は別の画像");
    }

    // ---- HostDrawSlot: 正の画素の寸法・非 null の id・変えられない属性の写し ----

    @Test
    void aDrawSlotNeedsPositivePixelsAndAnId() {
        assertThrows(IllegalArgumentException.class, () -> HostDrawSlot.builder(1).pixelSize(0, 4).build());
        assertThrows(IllegalArgumentException.class, () -> HostDrawSlot.builder(1).pixelSize(4, -1).build());
        assertThrows(IllegalArgumentException.class, () -> HostDrawSlot.builder(1).build(), "画素の寸法は必ず決める");
        assertThrows(NullPointerException.class, () -> HostDrawSlot.builder(1).id(null));
        assertThrows(IllegalArgumentException.class, () -> HostDrawSlot.builder(1).pixelSize(1, 1).contentSize(Float.NaN, 1f).build());
        assertThrows(IllegalArgumentException.class, () -> HostDrawSlot.builder(1).pixelSize(1, 1).contentSize(-1f, 1f).build());
        HostDrawSlot slot = HostDrawSlot.builder(7).pixelSize(3, 2).build();
        assertEquals("", slot.id(), "id が無ければ空");
        assertEquals(Map.of(), slot.attributes());
    }

    @Test
    void aDrawSlotKeepsAnUnmodifiableCopyOfTheAttributes() {
        Map<String, String> source = new LinkedHashMap<>();
        source.put("kind", "chest");
        HostDrawSlot slot = HostDrawSlot.builder(7).id("a").contentSize(10f, 5f).pixelSize(20, 10).version(3).attributes(source).build();
        source.put("kind", "barrel");
        source.put("extra", "x");
        assertEquals(Map.of("kind", "chest"), slot.attributes(), "渡した表を後で変えても枠の属性は変わらない");
        assertThrows(UnsupportedOperationException.class, () -> slot.attributes().put("kind", "x"));
        assertEquals(7, slot.element());
        assertEquals(3, slot.version());
        assertEquals(20, slot.pixelWidth());
        assertEquals(10f, slot.contentWidth());
    }

    @Test
    void drawSlotsAreValuesAndCanBeCopiedWithChanges() {
        HostDrawSlot a = HostDrawSlot.builder(1).id("x").contentSize(4f, 4f).pixelSize(8, 8).version(2).attributes(Map.of("k", "v")).build();
        HostDrawSlot b = HostDrawSlot.builder(1).id("x").contentSize(4f, 4f).pixelSize(8, 8).version(2).attributes(Map.of("k", "v")).build();
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, a.toBuilder().version(3).build());
        assertEquals(a, a.toBuilder().build());
        assertTrue(a.toString().contains("version=2"), a.toString());
    }

    // ---- HostTextRun: 名前は非 null、画素の寸法は負でない、同じ型の要素を名前で渡す ----

    @Test
    void aTextRunIsBuiltByNameSoSameTypedFlagsCannotBeSwapped() {
        HostTextRun run = HostTextRun.builder("Hi", "minecraft").fontSize(9f).baseline(7f).color(0xFFFF0000).bold(true)
                .underline(true).size(12f, 9f).pixelSize(24, 18).build();
        assertTrue(run.bold());
        assertTrue(!run.italic() && !run.shadow() && !run.lineThrough());
        assertTrue(run.underline());
        assertEquals(9f, run.fontSize());
        assertEquals(7f, run.baseline());
        assertEquals(0xFFFF0000, run.color());
        assertEquals(12f, run.width());
        assertEquals(18, run.pixelHeight());
        assertEquals(run, run.toBuilder().build());
        assertNotEquals(run, run.toBuilder().italic(true).build());
        assertEquals(run.hashCode(), run.toBuilder().build().hashCode());
    }

    @Test
    void aTextRunRejectsMissingNamesAndNegativeSizes() {
        assertThrows(NullPointerException.class, () -> HostTextRun.builder(null, "f"));
        assertThrows(NullPointerException.class, () -> HostTextRun.builder("t", null));
        assertThrows(IllegalArgumentException.class, () -> HostTextRun.builder("t", "f").pixelSize(-1, 1).build());
        assertThrows(IllegalArgumentException.class, () -> HostTextRun.builder("t", "f").fontSize(Float.NaN).build());
        assertThrows(IllegalArgumentException.class, () -> HostTextRun.builder("t", "f").size(-1f, 1f).build());
    }

    // ---- 配列を持つ値の写しと比べ方 ----

    @Test
    void aVertexLayoutCopiesItsAttributesAndComparesThemByContent() {
        VertexAttr[] attrs = {new VertexAttr(0, "aPos", 3, 0)};
        VertexLayout layout = new VertexLayout(12, attrs);
        attrs[0] = new VertexAttr(0, "changed", 3, 0);
        assertEquals("aPos", layout.attrs()[0].name(), "作った後に元の配列を変えても並びは変わらない");
        layout.attrs()[0] = null;
        assertEquals("aPos", layout.attrs()[0].name(), "返した配列を変えても並びは変わらない");
        assertNotSame(layout.attrs(), layout.attrs());
        assertEquals(new VertexLayout(12, new VertexAttr(0, "aPos", 3, 0)), layout, "中身で比べる");
        assertEquals(new VertexLayout(12, new VertexAttr(0, "aPos", 3, 0)).hashCode(), layout.hashCode());
        VertexAttr[] shared = VertexLayout.SCENE3D.attrs();
        shared[0] = null;
        assertArrayEquals(new String[] {"aPos", "aNorm", "aUv", "aColor", "aLight"},
                java.util.Arrays.stream(VertexLayout.SCENE3D.attrs()).map(VertexAttr::name).toArray(String[]::new), "公開の定数は書き換えられない");
    }
}
