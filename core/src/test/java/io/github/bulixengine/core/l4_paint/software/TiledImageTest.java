package io.github.bulixengine.core.l4_paint.software;
import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view.SoftwareRendering;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.model.Tiling;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.PngEncoder;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.util.Base64;

/**
 * 背景・マスクの画像の層と枠画像の区画の敷き詰め（BX-323B ②。{@link Tiling}）: 層を 1 項目にし、描画器が画素の位置を最初のタイルへ畳む
 * （グラデーションと同じ格子）。以前は隙間なく並ぶ軸を {@code 512 × 512} 画素までの塊にまとめ、隙間を挟む {@code space} は 1 枚ずつの項目に
 * して、1 層 400 項目で打ち切った（小さな画像を {@code space}・{@code round} で大きな箱に敷くと、下の行が抜けた）。
 * 画像は左半分が赤・右半分が青の 10×10（{@code round} の試験は 100×100）。
 */
class TiledImageTest {
    private static final int W = 400, H = 400;
    private static final int RED = 0xFFFF0000, BLUE = 0xFF0000FF, WHITE = 0xFFFFFFFF;

    private static String png(int size) {
        int[] argb = new int[size * size];
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) argb[y * size + x] = x < size / 2 ? RED : BLUE;
        return dataUrl(size, size, argb);
    }

    private static String dataUrl(int w, int h, int[] argb) {
        try {
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(PngEncoder.encode(w, h, argb));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static final String SMALL = png(10), LARGE = png(100);

    private static String html(String image, String background) {
        return "<html><body style='margin:0;background:#fff'><div style='width:400px;height:400px;background-image:url(" + image + ");"
                + background + "'></div></body></html>";
    }

    private static Pixmap cpu(String image, String background) {
        return SoftwareRendering.renderHtml(html(image, background), W, H, 1f, 10_000L).pixmap();
    }

    /**
     * {@code space} の 6px のタイル 66 × 66 枚（4,356 枚）: 最後の行と列まで描き、タイルの間の隙間は塗らない。以前は 1 枚ずつの項目で 400 枚目
     * （7 行目）で止まり、下が白かった。隙間は {@code (400 − 396) / 65} で、k 枚目は {@code k × (6 + 4/65)} から。
     */
    @Test
    void spacedSmallTilesReachTheLastRow() {
        Pixmap p = cpu(SMALL, "background-size:12px 12px;background-repeat:space");
        // 33 枚（396px）を 400px に並べる: 隙間 4/32 = 0.125px、k 枚目は x = 12.125k から
        float step = 12f + 4f / 32f;
        int last = (int) (32 * step);
        for (int y : new int[]{2, 200, 397}) {
            int row = (int) (Math.floor(y / step) * step) + 2; // その行のタイルの中
            assertEquals(RED, p.get(last + 2, row), "(" + (last + 2) + ", " + row + ") は最後の列のタイルの左半分");
            assertEquals(BLUE, p.get(last + 9, row), "(" + (last + 9) + ", " + row + ") は最後の列のタイルの右半分");
        }
        Pixmap gaps = cpu(SMALL, "background-size:6px 6px;background-repeat:space");
        float g = 6f + 4f / 65f;
        int lastRow = (int) Math.ceil(65 * g);
        assertEquals(RED, gaps.get(1, lastRow + 1), "最後の行（66 行目）の左半分");
        assertEquals(BLUE, gaps.get(4, lastRow + 1), "最後の行の右半分");
        assertEquals(RED, gaps.get((int) Math.ceil(65 * g) + 1, lastRow + 1), "最後の行の最後の列");
        Pixmap exact = cpu(SMALL, "background-size:20px 20px;background-repeat:space");
        assertEquals(RED, exact.get(380, 395), "20 枚ちょうど（隙間 0）の右下のタイルの左半分");
    }

    /** {@code space} の隙間（タイルが箱に 1 枚と余りで収まる）: 隙間は塗らない。 */
    @Test
    void spaceGapsStayUnpainted() {
        Pixmap p = cpu(SMALL, "background-size:60px 60px;background-repeat:space");
        // 6 枚（360px）を 400px に並べる: 隙間は 40/5 = 8px で、k 枚目は x = 68k から
        assertEquals(RED, p.get(5, 5));
        assertEquals(WHITE, p.get(64, 5), "1 枚目と 2 枚目の間");
        assertEquals(WHITE, p.get(5, 64), "1 行目と 2 行目の間");
        assertEquals(RED, p.get(70, 70), "2 枚目の左半分");
        assertEquals(BLUE, p.get(395, 395), "最後のタイルは右下の端に揃う");
    }

    /**
     * 100×100 の画像を 3px に縮めた {@code round}（133 × 133 枚の格子）: 最後のタイルまで描く。以前は画像の画素の大きさで塊（5 × 5 枚）を作り、
     * 塊の数（27 × 27）が 400 を超えて下が白かった。
     */
    @Test
    void roundTilesOfALargeImageShrunkSmallReachTheEnd() {
        Pixmap p = cpu(LARGE, "background-size:3px 3px;background-repeat:round");
        // round: 400 / 3 = 133.3 → 133 枚、タイルは 400/133 ≈ 3.0075px。最後のタイルは 396.99〜400
        assertTrue(isRedOrBlueMix(p.get(397, 398)), "右下のタイル: " + Integer.toHexString(p.get(397, 398)));
        assertTrue(isRedOrBlueMix(p.get(1, 398)), "左下のタイル: " + Integer.toHexString(p.get(1, 398)));
        assertEquals(0, countWhite(p), "白い画素は無い");
    }

    /** {@code background-position} のずれは最初のタイルの位置（箱の外から始まる）で畳む。並べない軸は 1 枚だけ。 */
    @Test
    void theGridFollowsThePositionAndNoRepeat() {
        Pixmap p = cpu(SMALL, "background-size:10px 10px;background-position:5px 0");
        assertEquals(BLUE, p.get(2, 50), "x=2 は x=-5 から始まるタイルの右半分");
        assertEquals(RED, p.get(7, 50), "x=7 は x=5 から始まるタイルの左半分");
        assertEquals(BLUE, p.get(393, 397), "右下: x=393 は x=385 から始まるタイルの右半分");
        Pixmap once = cpu(SMALL, "background-size:20px 20px;background-repeat:repeat-x");
        assertEquals(RED, once.get(385, 5));
        assertEquals(WHITE, once.get(5, 25), "縦に並べない");
    }

    /**
     * 継ぎ目にかかる画素は両側のタイルの色を被覆率で混ぜる（グラデーションと同じ。以前の 1 枚ずつ貼ったタイルの縁と同じ値）。継ぎ目が画素の中心を
     * 通れば半々。
     */
    @Test
    void seamPixelsBlendBothTiles() {
        Pixmap p = cpu(SMALL, "background-size:10px 10px;background-position:0.5px 0");
        int c = p.get(10, 50); // 中心 10.5 が継ぎ目: 左のタイルの終わり（青）と右のタイルの始まり（赤）が半々
        assertEquals(0x80, (c >>> 16) & 0xFF, 2, "赤の半分: " + Integer.toHexString(c));
        assertEquals(0x80, c & 0xFF, 2, "青の半分: " + Integer.toHexString(c));
        assertEquals(RED, p.get(11, 50));
        assertEquals(BLUE, p.get(9, 50));
    }

    /**
     * 箱が画素の途中に置かれても（命令の基準と項目の原点の整数がずれる。{@code PaintItem#shapeShiftX}）、格子は箱に付いて動く: {@code left:0.5px}
     * の箱の継ぎ目は {@code background-position:0.5px} の継ぎ目と同じ画素で混ざる。
     */
    @Test
    void theGridMovesWithABoxAtAFractionalPosition() {
        Pixmap moved = SoftwareRendering.renderHtml("<html><body style='margin:0;background:#fff'><div style='position:relative;left:0.5px;"
                + "width:400px;height:400px;background-image:url(" + SMALL + ");background-size:10px 10px'></div></body></html>", W, H, 1f, 10_000L).pixmap();
        Pixmap shifted = cpu(SMALL, "background-size:10px 10px;background-position:0.5px 0");
        for (int x = 2; x < 398; x++) {
            assertEquals(shifted.get(x, 50), moved.get(x, 50), "x=" + x);
        }
    }

    /**
     * 枠画像の辺の {@code space}（隙間を挟む）も 1 項目の格子で、区画の外は描かない: 81×81 の画像を切り出し 27・枠 9px で、上の辺（内側 380px）に
     * 9px のタイルを 42 枚。以前は 1 枚ずつの項目だった。
     */
    @Test
    void borderImageSpaceIsOneTiledItem() {
        int[] argb = new int[81 * 81];
        for (int y = 0; y < 81; y++) for (int x = 0; x < 81; x++) argb[y * 81 + x] = x % 27 < 14 ? RED : BLUE;
        String img = dataUrl(81, 81, argb);
        Pixmap p = SoftwareRendering.renderHtml("<html><body style='margin:0;background:#fff'><div style='width:362px;height:362px;"
                + "border:9px solid;border-image:url(" + img + ") 27 / 9px space'></div></body></html>", W, H, 1f, 10_000L).pixmap();
        // 内側 362px に 9px を 40 枚（360px）、隙間 2/41
        float gap = 2f / 41f, step = 9f + gap;
        float lastX = 9 + gap + 39 * step;
        assertEquals(RED, p.get((int) lastX + 1, 4), "上の辺の最後のタイルの左側");
        assertEquals(BLUE, p.get((int) lastX + 7, 4), "上の辺の最後のタイルの右側");
        assertEquals(RED, p.get(2, (int) (9 + gap + 39 * step) + 4), "左の辺の最後のタイル（切り出しの左の 14 画素が赤）");
    }

    /**
     * GPU の描画器もシェーダーで同じ畳み方と継ぎ目の混ぜ方をし、CPU の描画器と同じ画素になる（継ぎ目の画素は混ぜた色の丸めの差で各色 2 まで）。
     */
    @Test
    void theGpuRendererFoldsTheSameWay() {
        GpuRenderBackend gl;
        try {
            gl = io.github.bulixengine.core.l4_paint.gpu.GpuBackends.gl(W, H, 1f);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
            return;
        }
        try {
            String[][] cases = {{SMALL, "background-size:10px 10px"}, {SMALL, "background-size:12px 12px;background-repeat:space"},
                    {SMALL, "background-size:60px 60px;background-repeat:space"}, {SMALL, "background-size:10px 10px;background-position:3px 7px"},
                    {LARGE, "background-size:3px 3px;background-repeat:round"}, {SMALL, "background-size:33.3px 26.7px;background-position:1.7px 2.15px"},
                    {SMALL, "background-size:10px 10px;background-position:0.5px 0"}};
            for (String[] c : cases) {
                SoftwareRendering.renderHtml(html(c[0], c[1]), W, H, 10_000L, gl);
                Pixmap ref = cpu(c[0], c[1]);
                int tol = c[0] == LARGE ? 24 : 2; // 縮めた画像の多点標本は CPU が 8 ビットの重み、GPU が浮動小数
                for (int y = 1; y < H; y += 37) {
                    for (int x = 1; x < W; x += 3) {
                        int a = ref.get(x, y), b = gl.pixmap().get(x, y), d = 0;
                        for (int sh = 0; sh < 24; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
                        assertTrue(d <= tol, c[1] + " (" + x + ", " + y + "): " + Integer.toHexString(a) + " と " + Integer.toHexString(b));
                    }
                }
            }
        } finally {
            gl.close();
        }
    }

    private static boolean isRedOrBlueMix(int c) {
        return (c >>> 24) == 0xFF && ((c >> 8) & 0xFF) == 0 && ((c >> 16) & 0xFF) + (c & 0xFF) >= 0xF0;
    }

    private static int countWhite(Pixmap p) {
        int n = 0;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) if (p.get(x, y) == WHITE) n++;
        return n;
    }
}
