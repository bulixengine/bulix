package io.github.bulixengine.chrome_comparison.layout_and_text;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Assumptions;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * テスト用の HTML を Chrome（Windows）で表示したときの要素の矩形と、エンジンのレイアウトを id ごとに比べる。
 * Chrome の値は {@code id|x|y|w|h} の行（{@code #} で始まる行は注釈）。システムの書体で組むので Windows でだけ走る。
 */
public final class ChromeRects {

    public record Rect(float x, float y, float w, float h) {}

    private ChromeRects() {}

    /** システムの書体（{@code family} を含む）が無ければテストを飛ばし、あればそれを返す。 */
    public static SystemFonts requireFonts(String family) {
        Assumptions.assumeTrue(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"));
        SystemFonts system = SystemFonts.system();
        Assumptions.assumeTrue(system.hasFamily(family), family + " が無い環境");
        return system.withLocale(Locale.JAPANESE);
    }

    public static Map<String, Rect> chrome(String resource) throws Exception {
        Map<String, Rect> out = new LinkedHashMap<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(Objects.requireNonNull(
                ChromeRects.class.getResourceAsStream(resource), resource), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\\|");
                if (line.startsWith("#") || p.length < 5) continue;
                out.put(p[0], new Rect(Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4])));
            }
        }
        return out;
    }

    public static Map<String, Rect> engine(String htmlPath, int w, int h, SystemFonts fonts) throws Exception {
        String html = Files.readString(Path.of(htmlPath), StandardCharsets.UTF_8);
        Document doc = DocumentLoader.parseDocument(html, "", w, h);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, w, h, Map.of(), new ScrollState(), fonts, new InteractionState()).scene());
        Map<String, Rect> out = new LinkedHashMap<>();
        collect(root, out);
        return out;
    }

    private static void collect(TestBoxes.Box b, Map<String, Rect> out) {
        if (b.node != null && !b.isAnonymous && b.node.hasAttribute("id")) {
            out.putIfAbsent(b.node.getAttribute("id"), new Rect(b.x(), b.y(), b.w(), b.h()));
        }
        for (TestBoxes.Box c : b.paintChildren()) collect(c, out);
    }

    /** 位置・大きさの差が {@code tolerance} を超える要素（と、エンジンに無い要素）の説明。 */
    public static List<String> differences(Map<String, Rect> expected, Map<String, Rect> actual, float tolerance) {
        List<String> failures = new ArrayList<>();
        for (var e : expected.entrySet()) {
            Rect c = e.getValue(), a = actual.get(e.getKey());
            if (a == null) {
                failures.add(e.getKey() + ": エンジンに無い");
                continue;
            }
            float d = Math.max(Math.max(Math.abs(a.x - c.x()), Math.abs(a.y - c.y())), Math.max(Math.abs(a.w - c.w()), Math.abs(a.h - c.h())));
            if (d > tolerance) {
                failures.add(String.format("%s: ours [%.2f %.2f %.2fx%.2f] chrome [%.2f %.2f %.2fx%.2f]",
                        e.getKey(), a.x, a.y, a.w, a.h, c.x(), c.y(), c.w(), c.h()));
            }
        }
        return failures;
    }
}
