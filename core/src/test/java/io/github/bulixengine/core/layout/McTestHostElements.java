package io.github.bulixengine.core.layout;

import io.github.bulixengine.core.EngineContext;
import io.github.bulixengine.core.HostServices;
import io.github.bulixengine.core.dom.element.CustomElementPainter;
import io.github.bulixengine.core.dom.element.ReplacedKind;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * テスト用に Minecraft ホスト（MOD の {@code McHostElements}）と同じ語彙を再現する。core 単体のテストが {@code mc-*} を使うときに、
 * 文脈へ明示して入れる（M6f-5A。以前は test の ServiceLoader の登録で全てのテストの global に効いていた）。global は書き換えない。
 */
public final class McTestHostElements {
    private McTestHostElements() {}

    /** {@code <mc-fluid fluid="...">} → {@code fluid:...} のように参照先へ接頭辞を付ける画像系の置換要素。 */
    private static CustomElementPainter prefixed(String prefix, String attr, String emptyDefault) {
        return new CustomElementPainter() {
            @Override public ReplacedKind kind() { return ReplacedKind.IMAGE_LIKE; }
            @Override public String resolveSrc(Map<String, String> attrs, String src) {
                if (src.startsWith(prefix)) return src;
                return prefix + attrs.getOrDefault(attr, src.isEmpty() ? emptyDefault : src);
            }
        };
    }

    /** 文脈の値 {@code h} に MOD と同じ語彙を足す。 */
    public static HostServices install(HostServices h) {
        HostServices next = h.withReplacedElement("mc-fluid", prefixed("fluid:", "fluid", ""))
                .withReplacedElement("mc-entity", prefixed("entity:", "entity", "@self"))
                .withReplacedElement("mc-scene", () -> ReplacedKind.SCENE)
                .withAttributeAlias("mc-if", "data-if")
                .withAttributeAlias("mc-for", "data-for")
                .withMarkdownTag("mc-markdown");
        for (String t : List.of("mc-fluid", "mc-entity", "mc-scene", "mc-slot", "mc-slot-grid", "mc-inventory", "mc-bar")) {
            next = next.withVoidElement(t);
        }
        return next.withVocabulary(next.vocabulary().withUserSheet(styleSheet()));
    }

    /** MOD と同じ語彙を持つ新しい文脈（global から独立）。 */
    public static EngineContext context() {
        EngineContext ctx = new EngineContext();
        ctx.updateHost(McTestHostElements::install);
        return ctx;
    }

    /** {@code body} を MOD と同じ語彙を持つ文脈で動かす。 */
    public static void run(Runnable body) {
        EngineContext.runWith(context(), body);
    }

    public static <T> T call(Supplier<T> body) {
        Object[] out = new Object[1];
        run(() -> out[0] = body.get());
        @SuppressWarnings("unchecked") T t = (T) out[0];
        return t;
    }

    /** MOD の minecraft.css の写し（{@code core/src/test/resources/host/mc-test-host.css}。利用者の層）。 */
    public static String styleSheet() {
        try (java.io.InputStream is = McTestHostElements.class.getResourceAsStream("/host/mc-test-host.css")) {
            if (is == null) throw new IllegalStateException("/host/mc-test-host.css が無い");
            return new String(is.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
