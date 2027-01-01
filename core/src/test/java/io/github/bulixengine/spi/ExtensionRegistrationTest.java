package io.github.bulixengine.spi;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.spi.element.ElementBehavior;
import io.github.bulixengine.spi.element.ElementTemplate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 拡張の明示の登録（計画書 §2.5 の BX-363A）を公開 API だけで確かめる: 拡張なしの標準の動作、同じエンジンの 2 つのビューの
 * 分離（要素・スタイル・ホストの値）、エンジンの既定とビューでの無効化・追加、重なりの失敗と半端な登録を残さないこと、登録の口の条件。
 * 要素の振る舞いの寿命は {@link io.github.bulixengine.spi.element.ElementBehaviorLifecycleTest ElementBehaviorLifecycleTest}。
 */
class ExtensionRegistrationTest {

    private static final int WHITE = 0xFFFFFFFF;
    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;

    /** 色の属性つきの箱へ展開する {@code tag} と、利用者の層の CSS と、ホストの値を入れる拡張。 */
    private record BoxExtension(String tag, String fallbackColor, String userCss, Object service) implements Extension {
        @Override
        public void install(ExtensionContext ctx) {
            ctx.elements().define(tag).expand((attrs, inner) -> "<div class='box' style='width:30px;height:20px;background:"
                    + ElementTemplate.escape(attrs.getOrDefault("color", fallbackColor)) + "'>" + inner + "</div>").register();
            ctx.styles().addUserSheet(userCss);
            ctx.services().provide(String.class, (String) service);
        }
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    @Test
    void withoutExtensionsCustomTagsAttributesAndDeclarationsKeepTheStandardBehaviour() {
        String html = "<html><head><style>x-badge { foo-bar: 1; width: 30px; height: 20px; display: block; background: #0000ff }</style></head>"
                + "<body style='margin:0'><x-badge color='#ff0000' data-sample-count='1'><i>in</i></x-badge><x-avatar user='bob'></x-avatar>"
                + "<p id='p'><x-badge id='s'/>after</p></body></html>";
        try (View v = BulixEngine.html(html).size(60, 60).clearColor(WHITE).build()) {
            v.frame(0, true);
            assertEquals(BLUE, pixel(v, 27, 17), "登録の無い独自タグは要素のまま（展開しない）、未知の宣言は捨てて残りを当てる");
            Document doc = v.window().getDocument();
            Element badge = doc.querySelector("x-badge");
            assertNotNull(badge, "展開されない");
            assertEquals("<i>in</i>", badge.getInnerHTML(), "子は子のまま");
            assertEquals("1", badge.getAttribute("data-sample-count"), "未登録の属性は値のまま");
            Element s = doc.getElementById("s");
            assertEquals("after", s.getTextContent(), "自己終了の印は空要素にしない（後ろの文字は子になる。HTML の標準の解析）");
            assertTrue(v.extensions().installed().isEmpty());
            assertEquals(Optional.empty(), v.extensions().find(String.class));
            assertThrows(java.util.NoSuchElementException.class, () -> v.extensions().require(String.class));
        }
    }

    @Test
    void registeredTagParsesLikeAnyUnknownElement() {
        Extension live = ctx -> ctx.elements().define("x-badge").behavior(e -> new ElementBehavior() {}).register();
        String html = "<p id='p'><x-badge id='s'/>after</p>";
        try (View v = BulixEngine.html(html).size(40, 40).extension(live).build()) {
            v.frame(0, true);
            assertEquals("after", v.window().getDocument().getElementById("s").getTextContent(),
                    "独自タグを登録しても解析の規則（終了の規則）は変わらない");
        }
    }

    @Test
    void twoViewsOfOneEngineSeeOnlyTheirOwnExtensions() {
        String html = "<html><body style='margin:0'><x-box><span class='u'></span></x-box><x-box color='#0000ff'></x-box>"
                + "<div class='mark' style='width:10px;height:10px'></div></body></html>";
        try (BulixEngine engine = BulixEngine.builder().build();
             View a = engine.createView().size(60, 80).clearColor(WHITE).html(html)
                     .extension(new BoxExtension("x-box", "#ff0000", ".mark { background: #ff0000 }", "A")).build();
             View b = engine.createView().size(60, 80).clearColor(WHITE).html(html)
                     .extension(new BoxExtension("x-other", "#00ff00", "", "B")).build();
             View none = engine.createView().size(60, 80).clearColor(WHITE).html(html).build()) {
            for (int t = 0; t < 2; t++) { // 交互に描いても混ざらない
                a.frame(t, true);
                b.frame(t, true);
                none.frame(t, true);
            }
            assertEquals(RED, pixel(a, 10, 10), "A は自分の展開で描く");
            assertEquals(BLUE, pixel(a, 10, 30), "属性の値が展開へ入る");
            assertEquals(RED, pixel(a, 5, 45), "A の利用者の層の CSS が効く");
            assertNotNull(a.window().getDocument().querySelector("div.box > span.u"), "中身は展開した箱の子");
            for (View other : List.of(b, none)) {
                assertNotNull(other.window().getDocument().querySelector("x-box"), "他のビューの登録は見えない（要素のまま）");
                assertEquals(WHITE, pixel(other, 5, 45), "他のビューの利用者の層の CSS は効かない");
            }
            assertEquals("A", a.extensions().require(String.class));
            assertEquals("B", b.extensions().require(String.class));
            assertEquals(Optional.empty(), none.extensions().find(String.class));
            a.load(html); // 読み込み直しても登録は残る
            a.frame(5, true);
            assertEquals(RED, pixel(a, 10, 10));
        }
    }

    /** 入れた順を記録する拡張。 */
    private static final class Recording implements Extension {
        final List<String> log;
        final String name;

        Recording(List<String> log, String name) {
            this.log = log;
            this.name = name;
        }

        @Override
        public void install(ExtensionContext ctx) {
            log.add(name);
        }
    }

    private static final class Other extends Object implements Extension {
        final List<String> log;

        Other(List<String> log) {
            this.log = log;
        }

        @Override
        public void install(ExtensionContext ctx) {
            log.add("other");
        }
    }

    @Test
    void engineDefaultsAreFactoriesInstalledOncePerViewBeforeViewExtensions() {
        List<String> log = new ArrayList<>();
        AtomicInteger made = new AtomicInteger();
        try (BulixEngine engine = BulixEngine.builder()
                .extension(() -> {
                    made.incrementAndGet();
                    return new Recording(log, "default");
                })
                .extension(() -> new Other(log))
                .build()) {
            try (View v1 = engine.createView().size(20, 20).extension(new Recording(log, "view")).build();
                 View v2 = engine.createView().size(20, 20).build()) {
                assertEquals(List.of("default", "other", "view", "default", "other"), log, "既定 → ビューの順に、ビューごとに 1 回");
                assertEquals(2, made.get(), "既定はビューごとにファクトリで作る");
                assertNotSame(v1.extensions().installed().get(0), v2.extensions().installed().get(0));
                assertEquals(3, v1.extensions().installed().size());
            }
            log.clear();
            try (View v = engine.createView().size(20, 20).withoutDefaultExtension(Other.class).build()) {
                assertEquals(List.of("default"), log, "既定の一部をビューで外す");
                assertEquals(1, v.extensions().installed().size());
            }
            log.clear();
            try (View v = engine.createView().size(20, 20).withoutDefaultExtensions().extension(new Recording(log, "only")).build()) {
                assertEquals(List.of("only"), log, "既定を全て外してビューの拡張だけ");
            }
        }
    }

    @Test
    void conflictsFailTheBuildNamingBothProvidersAndLeaveNothingBehind() {
        Extension first = ctx -> {
            ctx.elements().define("x-dup").register();
            ctx.behaviors().register("data-dup", e -> new ElementBehavior() {});
            ctx.services().provide(Runnable.class, () -> {});
        };
        Extension tag = ctx -> ctx.elements().define("x-dup").image((a, s) -> s).register();
        Extension attr = ctx -> ctx.behaviors().register("DATA-DUP", e -> new ElementBehavior() {});
        Extension service = ctx -> ctx.services().provide(Runnable.class, () -> {});
        try (BulixEngine engine = BulixEngine.builder().build()) {
            for (Extension second : List.of(tag, attr, service)) {
                IllegalStateException e = assertThrows(IllegalStateException.class,
                        () -> engine.createView().size(20, 20).extension(first).extension(second).build());
                assertTrue(e.getMessage().contains(first.getClass().getName()) && e.getMessage().contains(second.getClass().getName()),
                        "両方の提供元を示す: " + e.getMessage());
                assertEquals(List.of(), engine.views(), "ビューを作らない（半端な登録を残さない）");
            }
            // 公式の 3D 拡張の <viewport-3d> も同じ規則で重なる（BX-363C。標準の要素でなくなったので、拡張なしのビューでは定義できる）
            Extension scene = ctx -> ctx.elements().define("viewport-3d").register();
            IllegalStateException clash = assertThrows(IllegalStateException.class,
                    () -> engine.createView().size(20, 20).extension(io.github.bulixengine.api.OfficialExtensions.scene3d()).extension(scene).build());
            assertTrue(clash.getMessage().contains("Scene3DExtension") && clash.getMessage().contains(scene.getClass().getName()), clash.getMessage());
            try (View own = engine.createView().size(20, 20).extension(scene).build()) {
                assertEquals(1, own.extensions().installed().size());
            }
            RuntimeException boom = new RuntimeException("boom");
            Extension failing = ctx -> {
                ctx.elements().define("x-half").register();
                throw boom;
            };
            assertSame(boom, assertThrows(RuntimeException.class, () -> engine.createView().size(20, 20).extension(failing).build()));
            assertEquals(List.of(), engine.views());
            try (View ok = engine.createView().size(20, 20).extension(ctx -> ctx.elements().define("x-half").register()).build()) {
                assertEquals(1, ok.extensions().installed().size(), "失敗した組み立ての登録は残っていない");
            }
            Extension sameTwice = ctx -> {
                ctx.elements().define("x-twice").register();
                ctx.elements().define("x-twice").register();
            };
            assertThrows(IllegalStateException.class, () -> engine.createView().size(20, 20).extension(sameTwice).build());
        }
    }

    @Test
    void namesAndCombinationsAreChecked() {
        List<Extension> invalid = List.of(
                ctx -> ctx.elements().define("div"),                     // - を含まない（標準の名前）
                ctx -> ctx.elements().define("X-Up"),                    // 大文字
                ctx -> ctx.elements().define("1-x"),                     // 小文字で始まらない
                ctx -> ctx.elements().define("font-face"),               // 予約された名前
                ctx -> ctx.behaviors().register("title", e -> new ElementBehavior() {}), // data- でない（標準の属性の意味を変えない）
                ctx -> ctx.behaviors().register("data-", e -> new ElementBehavior() {}),
                ctx -> ctx.services().provide((Class) Integer.class, "not an integer"));
        try (BulixEngine engine = BulixEngine.builder().build()) {
            for (Extension e : invalid) {
                assertThrows(IllegalArgumentException.class, () -> engine.createView().size(20, 20).extension(e).build());
            }
            List<Extension> state = List.of(
                    ctx -> ctx.elements().define("x-a").expand((a, i) -> "").image((a, s) -> s).register(),
                    ctx -> ctx.elements().define("x-a").expand((a, i) -> "").behavior(e -> new ElementBehavior() {}).register(),
                    ctx -> ctx.elements().define("x-a"),                 // register() し忘れ
                    ctx -> {
                        var spec = ctx.elements().define("x-a");
                        spec.register();
                        spec.image((a, s) -> s);                         // 確定した後で変える
                    });
            for (Extension e : state) {
                assertThrows(IllegalStateException.class, () -> engine.createView().size(20, 20).extension(e).build());
            }
            ExtensionContext[] kept = new ExtensionContext[1];
            try (View v = engine.createView().size(20, 20).extension(ctx -> kept[0] = ctx).build()) {
                assertThrows(IllegalStateException.class, () -> kept[0].elements(), "install の後に登録の口を使わない");
                assertThrows(IllegalStateException.class, () -> kept[0].services());
            }
            assertEquals(List.of(), engine.views());
        }
    }

    @Test
    void imageElementsResolveThroughTheViewImages() {
        Extension avatars = ctx -> ctx.elements().define("x-avatar")
                .image((attrs, src) -> "avatar:" + attrs.getOrDefault("user", "anonymous")).register();
        List<String> asked = new ArrayList<>();
        int[] red = new int[16 * 16];
        java.util.Arrays.fill(red, RED);
        String html = "<html><body style='margin:0'><x-avatar user='bob' style='display:block'></x-avatar></body></html>";
        try (View v = BulixEngine.html(html).size(40, 40).clearColor(WHITE).extension(avatars)
                .images(src -> {
                    asked.add(src);
                    return src.equals("avatar:bob") ? io.github.bulixengine.spi.image.SurfaceImage.of(16, 16, red) : null;
                })
                .build()) {
            v.frame(0, true);
            assertTrue(asked.contains("avatar:bob"), "参照先をビューの画像の解決へ渡す: " + asked);
            assertEquals(RED, pixel(v, 8, 8), "固有の大きさは画像の大きさ");
            assertEquals(WHITE, pixel(v, 30, 30));
        }
    }

    @Test
    void templateValuesAreEscaped() {
        Extension ext = ctx -> ctx.elements().define("x-label")
                .expand((attrs, inner) -> "<span title=\"" + ElementTemplate.escape(attrs.get("text")) + "\">"
                        + ElementTemplate.escape(attrs.get("text")) + "</span>").register();
        String html = "<x-label text='a\"&lt;b&gt;&#39;'></x-label>";
        try (View v = BulixEngine.html(html).size(40, 40).extension(ext).build()) {
            v.frame(0, true);
            Element span = v.window().getDocument().querySelector("span");
            assertEquals("a\"<b>'", span.getAttribute("title"), "属性の文脈で値がそのまま戻る");
            assertEquals("a\"<b>'", span.getTextContent(), "文字の文脈でも要素を作らない");
            assertEquals(0, span.getElementsByTagName("b").getLength());
        }
        assertEquals("", ElementTemplate.escape(null));
    }
}
