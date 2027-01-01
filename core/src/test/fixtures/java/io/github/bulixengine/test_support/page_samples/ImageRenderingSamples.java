package io.github.bulixengine.test_support.page_samples;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.raster.image_decoding.PngEncoder;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.api.canvas.CanvasRenderingContext2D;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.canvas.HTMLCanvasElement;
import io.github.bulixengine.api.dom.Node;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * {@code image-rendering} の見本（BX-397）: Chrome で測った表（{@code chrome_comparison/activation/chrome-image-rendering.txt}。{@code scripts/chrome-recordings/image-rendering.mjs} が書く）の
 * 要素を、表と同じ並びで 1 枚の頁に置く。CPU の試験は Chrome の取った画素と、OpenGL と Vulkan の試験は CPU の絵と比べる。
 */
public final class ImageRenderingSamples {
    private ImageRenderingSamples() { }

    /** 1 組の枠の 1 辺（CSS px）と、1 行の数。 */
    public static final int CELL = 64, COLUMNS = 10;
    private static final int NW = 5, NH = 4;

    /** 1 組。{@code taken} は、左から右への画素が取った画像の列と、上から下への画素が取った行（{@code .} は絵が無い・{@code ?} は混ざった色）。 */
    public record Case(String name, String html, String taken) { }

    /** 細かさ {@code dpr} の組（表の順）。 */
    public static List<Case> cases(float dpr) {
        List<Case> out = new ArrayList<>();
        try {
            for (String line : Files.readAllLines(Path.of("core/src/test/resources/chrome_comparison/activation/chrome-image-rendering.txt"))) {
                String[] c = line.split("\t", -1);
                if (c.length == 4 && !line.startsWith("#") && !c[0].equals("value") && Float.parseFloat(c[1]) == dpr) out.add(new Case(c[0], c[2], c[3]));
            }
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        return out;
    }

    /** 同じ要素の、{@code image-rendering: auto} の組（混ぜて拡げる絵の端も、描画器の間で同じ）。 */
    public static List<Case> smooth(List<Case> cases) {
        return cases.stream().map(c -> new Case(c.name() + " (auto)", c.html().replaceAll("image-rendering:[a-z-]+", "image-rendering:auto"), "")).toList();
    }

    /** 5 × 4 の画像を幅 3,000px まで拡げた絵の、画素の境（枠の中央に来る）と右の端。混ぜる絵と混ぜない絵。 */
    public static List<Case> stretched() {
        List<Case> out = new ArrayList<>();
        for (String v : new String[] {"pixelated", "auto"}) {
            for (int w : new int[] {997, 3000}) {
                for (int k = 1; k <= NW; k++) {
                    int left = w * k / NW - CELL / 2;
                    out.add(new Case("stretched " + v + " " + w + " " + k, "<img src=\"IMG\" style=\"image-rendering:" + v + ";width:" + w
                            + "px;height:50px;margin-left:-" + left + "px\">", ""));
                }
            }
        }
        return out;
    }

    public static int height(int cases) {
        return CELL * ((cases + COLUMNS - 1) / COLUMNS);
    }

    public static String page(List<Case> cases) {
        int[] px = new int[NW * NH];
        for (int y = 0; y < NH; y++) for (int x = 0; x < NW; x++) px[y * NW + x] = 0xFF0000FF | (40 * x + 20) << 16 | (40 * y + 20) << 8;
        String url;
        try {
            url = "data:image/png;base64," + Base64.getEncoder().encodeToString(PngEncoder.encode(NW, NH, px));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        StringBuilder b = new StringBuilder("<!DOCTYPE html><style>body{margin:0;background:#000}img,canvas{display:block}.c{position:absolute;overflow:hidden;width:"
                + CELL + "px;height:" + CELL + "px}</style>");
        for (int i = 0; i < cases.size(); i++) {
            b.append("<div class=c style=\"left:").append(i % COLUMNS * CELL).append("px;top:").append(i / COLUMNS * CELL).append("px\">")
                    .append(cases.get(i).html().replace("IMG", url)).append("</div>");
        }
        return b.toString();
    }

    /** 頁の {@code canvas} に、画像と同じ絵を描く。 */
    public static void paintCanvases(Document doc) {
        for (Node e : doc.querySelectorAll("canvas")) {
            CanvasRenderingContext2D g = (CanvasRenderingContext2D) ((HTMLCanvasElement) e).getContext("2d");
            for (int y = 0; y < NH; y++) {
                for (int x = 0; x < NW; x++) {
                    g.setFillStyle("rgb(" + (40 * x + 20) + "," + (40 * y + 20) + ",255)");
                    g.fillRect(x, y, 1, 1);
                }
            }
        }
    }

    /** 見本の頁を {@code backend} で描いた絵。 */
    public static Pixmap render(List<Case> cases, RenderBackend backend) {
        try (backend; StandaloneHost v = new StandaloneHost(page(cases), CELL * COLUMNS, height(cases.size()), FontResolver.FALLBACK)) {
            paintCanvases(v.document());
            v.frame(10_000L, backend, true);
            for (int i = 0; i < 8 && v.settleImages(); i++) v.frame(10_000L, backend, true);
            return backend.pixmap().copy();
        }
    }

    /** 絵の {@code index} 番目の枠を、表と同じ書き方で読む。 */
    public static String taken(int[] argb, int width, int index, float dpr) {
        int size = Math.round(CELL * dpr), left = index % COLUMNS * size, top = index / COLUMNS * size, cx = 0, cy = 0;
        while (cx < size && !drawnInColumn(argb, width, left + cx, top, size)) cx++;
        while (cx < size && cy < size && !Character.isDigit(at(argb, width, left + cx, top + cy, 16))) cy++;
        StringBuilder across = new StringBuilder(), down = new StringBuilder();
        for (int i = 0; i < size; i++) {
            across.append(cy < size ? at(argb, width, left + i, top + cy, 16) : '.');
            down.append(cx < size ? at(argb, width, left + cx, top + i, 8) : '.');
        }
        return across.toString().replaceFirst("\\.+$", "") + " " + down.toString().replaceFirst("\\.+$", "");
    }

    private static boolean drawnInColumn(int[] argb, int width, int x, int top, int size) {
        for (int y = 0; y < size; y++) if (Character.isDigit(at(argb, width, x, top + y, 16))) return true;
        return false;
    }

    private static char at(int[] argb, int width, int x, int y, int shift) {
        int c = argb[y * width + x], r = c >> 16 & 0xFF, g = c >> 8 & 0xFF, b = c & 0xFF;
        if (b == 0) return '.';
        return b != 255 || (r - 20) % 40 != 0 || (g - 20) % 40 != 0 ? '?' : (char) ('0' + ((c >> shift & 0xFF) - 20) / 40);
    }
}
