package io.github.bulixengine.core.l1_base.text.font;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.TestFonts;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * BX-215: 書体のバイトを写さない。{@code @font-face} の書体は読み込んだ {@code byte[]} をそのまま読み（前は FreeType 用に
 * {@code memAlloc} の写しを作り、同じ書体を 2 つ持っていた）、ファイルの書体は {@code FileChannel.map} の写像から読む
 * （ヒープに表のバイトを持たない）。開いて測って字を塗るまでの確保が書体の大きさに比例しないことで見る。
 */
class FontMemoryTest {

    /** 試験の書体に足す使わない表の大きさ。写せばこの量を確保する。 */
    private static final int PADDING = 4 << 20;

    @AfterEach
    void cleanup() {
        LoadedFace.releaseAll();
    }

    private static byte[] font(int padding) {
        Map<String, byte[]> t = TestFonts.trueTypeTables();
        t.put("zzzz", new byte[padding]);
        return TestFonts.sfnt(0x00010000, t);
    }

    private static long allocated() {
        return ((com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean()).getCurrentThreadAllocatedBytes();
    }

    private static long openMeasureAndPaint(SystemFonts.Face record) {
        long before = allocated();
        LoadedFace face = LoadedFace.open(record);
        assertNotNull(face);
        face.advanceEm('A');
        face.rasterize('A', 16f, false, false, 0);
        face.release(); // 手放して開き直しても写さない
        face.rasterize('B', 16f, false, false, 0);
        return allocated() - before;
    }

    private static SystemFonts.Face memory(int padding, String name) {
        return new SystemFonts.Face(null, 0, Set.of(name), name, 400, false, 5, new SystemFonts.MemoryFont(font(padding)));
    }

    /** 小さい書体と大きい書体で確保の差を見る（初めて使う型の初期化・記憶の分を差し引く）。 */
    @Test
    void webFontBytesAreReadInPlace() {
        openMeasureAndPaint(memory(0, "warm"));
        long small = openMeasureAndPaint(memory(0, "small"));
        long big = openMeasureAndPaint(memory(PADDING, "big"));
        assertTrue(big - small < PADDING / 8, "@font-face の書体を写した: 差 " + ((big - small) >> 10) + " KiB");
    }

    @Test
    void fileFontIsMappedNotCopied(@TempDir Path dir) throws Exception {
        openMeasureAndPaint(memory(0, "warm"));
        Path smallFile = dir.resolve("small.ttf"), bigFile = dir.resolve("big.ttf");
        Files.write(smallFile, font(0));
        Files.write(bigFile, font(PADDING));
        SystemFonts.Face small = new SystemFonts.Face(smallFile, 0, Set.of("fs"), "fs", 400, false, 5, null);
        SystemFonts.Face big = new SystemFonts.Face(bigFile, 0, Set.of("fb"), "fb", 400, false, 5, null);
        long s = openMeasureAndPaint(small);
        long b = openMeasureAndPaint(big);
        assertTrue(b - s < PADDING / 8, "ファイルの書体をヒープへ写した: 差 " + ((b - s) >> 10) + " KiB");
        LoadedFace.forget(List.of(small, big));
    }
}
