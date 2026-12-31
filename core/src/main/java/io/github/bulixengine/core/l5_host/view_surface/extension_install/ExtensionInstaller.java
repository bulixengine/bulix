package io.github.bulixengine.core.l5_host.view_surface.extension_install;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlMarkup;
import io.github.bulixengine.core.l2_document.dom.element_definitions.CustomElementPainter;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementDefinition;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ReplacedKind;
import io.github.bulixengine.core.l2_document.dom.element_definitions.StandardElements;
import io.github.bulixengine.core.l2_document.dom.document_object.ElementReactions;
import io.github.bulixengine.core.l2_document.dom.document_object.HostVocabulary;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.document_object.TagMacro;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.extension.AttributeBehaviors;
import io.github.bulixengine.extension.BehaviorFactory;
import io.github.bulixengine.extension.ElementBehavior;
import io.github.bulixengine.extension.ElementDefinitions;
import io.github.bulixengine.extension.ElementRenderer;
import io.github.bulixengine.extension.ElementSpec;
import io.github.bulixengine.extension.ElementTemplate;
import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.ExtensionContext;
import io.github.bulixengine.extension.ExtensionResources;
import io.github.bulixengine.extension.HostFont;
import io.github.bulixengine.extension.ExtensionServices;
import io.github.bulixengine.extension.ExtensionStyles;
import io.github.bulixengine.extension.ImageReference;
import io.github.bulixengine.extension.ImageSource;
import io.github.bulixengine.extension.IntrinsicSizer;
import io.github.bulixengine.host.ViewExtensions;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.web.Element;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * 拡張（{@link Extension}）を明示して入れる（計画書 §2.5 の BX-363A）: 拡張の {@code install} を入れる順に 1 回ずつ呼び、登録を
 * 内部の語彙（{@link HostVocabulary}: 要素の定義・展開の規則・利用者の層の CSS・要素の振る舞い）とホストの値の表へ写す。登録は全て手元に
 * 溜め、全ての拡張が終わってから 1 つの値にするので、途中で失敗すれば何も残らない。旧 {@code ElementProvider → ApiSpiBridge →
 * HostElementProvider} の {@code ServiceLoader} による自動の登録（クラスパスにあるだけで全ての面に効いた）の後継。
 *
 * <p><b>重なり</b>: タグ（他の拡張・ホストの語彙・エンジンの標準の要素）、振る舞いの属性、ホストの値の型が重なれば、両方の提供元を示す
 * {@code IllegalStateException}。</p>
 */
public final class ExtensionInstaller {
    private ExtensionInstaller() {}

    /** HTML の独自要素の名前に使えない、予約された名前（HTML §4.13.3 valid custom element name）。 */
    private static final Set<String> RESERVED = Set.of("annotation-xml", "color-profile", "font-face", "font-face-src", "font-face-uri",
            "font-face-format", "font-face-name", "missing-glyph");

    /** エンジンが自分で読むスキーム（拡張は登録できない）。 */
    private static final Set<String> STANDARD_SCHEMES = Set.of("http", "https", "data", "file", "classpath", "blob", "about",
            "javascript", "ftp", "ws", "wss", "jar");

    /**
     * 入れた結果: 利用者に渡す読み口 {@code view} と、ビューが開いている間だけ要る物（ホストの語彙に拡張の登録を重ねた語彙・スキームの画像の解決
     * 〈小文字のスキーム → 口。BX-363B〉・ホストが描く書体の口・拡張が頼んだ片付け〈{@link ExtensionContext#onClose}。頼んだ逆の順に
     * 1 度だけ。BX-374〉）。読み口からほかの物へは届かない（BX-382）。
     */
    public record Installed(Services view, HostVocabulary vocabulary, Map<String, ImageSource> images,
                     List<Function<String, ? extends HostFont>> fonts, OwnedResources cleanup) {
        public Installed {
            images = Map.copyOf(images);
            fonts = List.copyOf(fonts);
        }

        /**
         * {@code src} のスキームを拡張が登録していればその口（無ければ null）。{@code src} の先頭の {@code 英字 [英数字+-.]* :} をスキームとみる
         * （1 文字は Windows の駆動の名前とみて外す）。
         */
        public ImageSource imageFor(String src) {
            if (images.isEmpty() || src == null) return null;
            String scheme = schemeOf(src);
            return scheme == null ? null : images.get(scheme);
        }
    }

    /** 入れた拡張とホストの値の読み口。ビューを閉じると中身を手放す（読み口を持ち続けても、拡張とその値は残らない。BX-382）。 */
    public static final class Services implements ViewExtensions {
        private record Contents(List<Extension> installed, Map<Class<?>, Object> services) {
        }

        /** 閉じたビューでは null。 */
        private volatile Contents contents;

        private Services(List<Extension> installed, Map<Class<?>, Object> services) {
            this.contents = new Contents(List.copyOf(installed), Map.copyOf(services));
        }

        public void close() { contents = null; }

        @Override
        public <T> Optional<T> find(Class<T> type) {
            Objects.requireNonNull(type, "type");
            Contents c = contents;
            return c == null ? Optional.empty() : Optional.ofNullable(type.cast(c.services.get(type)));
        }

        @Override
        public <T> T require(Class<T> type) {
            if (contents == null) throw new IllegalStateException("閉じたビュー");
            return ViewExtensions.super.require(type);
        }

        @Override
        public List<Extension> installed() {
            Contents c = contents;
            return c == null ? List.of() : c.installed;
        }
    }

    /** {@code extensions} を入れる順に入れ、ホストの語彙 {@code base} に重ねる。重なりや拡張の例外ならそのまま投げる（何も残さない）。 */
    public static Installed install(List<Extension> extensions, HostVocabulary base, UserErrors errors) {
        Staging st = new Staging(Objects.requireNonNull(base, "base"), errors);
        try {
            return install(extensions, st);
        } catch (RuntimeException | Error e) {
            st.cleanup.closeAfter(e); // 先に入れた拡張の資源を残さない（BX-374）
            throw e;
        }
    }

    private static Installed install(List<Extension> extensions, Staging st) {
        for (Extension e : extensions) {
            Context ctx = new Context(st, Objects.requireNonNull(e, "extension"));
            try {
                e.install(ctx);
            } finally {
                ctx.closed = true;
            }
            for (Spec s : ctx.open) {
                if (!s.registered) throw new IllegalStateException(ctx.name + " が define(\"" + s.tag + "\") を register() していない");
            }
        }
        return new Installed(new Services(extensions, st.services), st.build(), st.images, st.fonts, st.cleanup);
    }

    /** 拡張の名前（重なりの知らせ）。 */
    private static String name(Object extension) {
        return "拡張 " + extension.getClass().getName();
    }

    /** 全ての拡張の登録を溜める（最後に 1 つの語彙にする）。 */
    private static final class Staging {
        final HostVocabulary base;
        /** タグ → 登録した提供元。 */
        final Map<String, String> tags = new LinkedHashMap<>();
        final Map<String, ElementDefinition> elements = new LinkedHashMap<>();
        final Map<String, TagMacro> macros = new LinkedHashMap<>();
        final Map<String, ElementReactions.Binding> byTag = new LinkedHashMap<>();
        final Map<String, ElementReactions.Binding> byAttribute = new LinkedHashMap<>();
        final Map<Class<?>, Object> services = new LinkedHashMap<>();
        final Map<Class<?>, String> serviceOrigins = new LinkedHashMap<>();
        final Map<String, ImageSource> images = new LinkedHashMap<>();
        final Map<String, String> imageOrigins = new LinkedHashMap<>();
        /** 字形をホストが描く書体の口（入れた順。BX-365F）。 */
        final List<Function<String, ? extends HostFont>> fonts = new ArrayList<>();
        final StringBuilder sheets = new StringBuilder();
        final OwnedResources cleanup = new OwnedResources();
        /** このビューの描き手の版（BX-363C）。 */
        final ExtensionRenderers renderers;

        Staging(HostVocabulary base, UserErrors errors) {
            this.renderers = new ExtensionRenderers(errors);
            this.base = base;
            for (String t : base.elements().keySet()) tags.put(t, "ホストの語彙");
            for (String t : base.tagMacros().keySet()) tags.put(t, "ホストの語彙");
            for (String t : base.behaviors().byTag().keySet()) tags.put(t, "ホストの語彙");
            for (var e : base.behaviors().byAttribute().entrySet()) byAttribute.put(e.getKey(), e.getValue());
            byTag.putAll(base.behaviors().byTag());
        }

        HostVocabulary build() {
            HostVocabulary v = base;
            for (var e : elements.entrySet()) v = v.withElement(e.getKey(), e.getValue());
            for (var e : macros.entrySet()) v = v.withTagMacro(e.getKey(), e.getValue());
            v = v.withUserSheet(sheets.toString());
            if (!byTag.isEmpty() || !byAttribute.isEmpty()) v = v.withBehaviors(new ElementReactions.Table(byTag, byAttribute));
            return v;
        }
    }

    /** エンジンの公式の拡張だけが使う登録の口（公開の {@code ElementSpec} で書けない役割の定義。BX-363C の {@code <viewport-3d>}）。 */
    interface BuiltIn {
        void defineBuiltIn(String tag, ElementDefinition definition);
    }

    /** 1 つの拡張の {@code install} に渡す口。 */
    private static final class Context implements ExtensionContext, ElementDefinitions, AttributeBehaviors, ExtensionStyles, ExtensionServices,
            ExtensionResources, BuiltIn {
        final Staging st;
        final String name;
        final List<Spec> open = new ArrayList<>();
        boolean closed;

        Context(Staging st, Extension extension) {
            this.st = st;
            this.name = name(extension);
        }

        private void live() {
            if (closed) throw new IllegalStateException(name + " の install が終わった後に登録の口を使った");
        }

        @Override public ElementDefinitions elements() { live(); return this; }
        @Override public AttributeBehaviors behaviors() { live(); return this; }
        @Override public ExtensionStyles styles() { live(); return this; }
        @Override public ExtensionServices services() { live(); return this; }
        @Override public ExtensionResources resources() { live(); return this; }

        @Override
        public void onClose(Runnable release) {
            live();
            st.cleanup.own(Objects.requireNonNull(release, "release")::run);
        }

        @Override
        public void register(String scheme, ImageSource source) {
            live();
            Objects.requireNonNull(source, "source");
            String s = Objects.requireNonNull(scheme, "scheme").toLowerCase(Locale.ROOT);
            if (!validScheme(s) || s.length() < 2) {
                throw new IllegalArgumentException(name + ": スキームの名前は英字で始まり英数字と + - . だけ（2 文字以上）: " + scheme);
            }
            if (STANDARD_SCHEMES.contains(s)) throw new IllegalArgumentException(name + ": エンジンが読むスキーム " + s + " は登録できない");
            String prior = st.imageOrigins.get(s);
            if (prior != null) throw conflict("スキーム " + s, prior, name);
            st.images.put(s, source);
            st.imageOrigins.put(s, name);
        }

        @Override
        public void fonts(Function<String, ? extends HostFont> byFamily) {
            live();
            st.fonts.add(Objects.requireNonNull(byFamily, "byFamily"));
        }

        @Override
        public void defineBuiltIn(String tag, ElementDefinition definition) {
            live();
            String prior = st.tags.get(tag);
            if (prior != null) throw conflict("タグ " + tag, prior, name);
            st.tags.put(tag, name);
            st.elements.put(tag, Objects.requireNonNull(definition, "definition"));
        }

        @Override
        public ElementSpec define(String tag) {
            live();
            Spec s = new Spec(this, checkTag(tag));
            open.add(s);
            return s;
        }

        @Override
        public void register(String attribute, BehaviorFactory factory) {
            live();
            Objects.requireNonNull(factory, "factory");
            String a = Objects.requireNonNull(attribute, "attribute").toLowerCase(Locale.ROOT);
            if (!a.startsWith("data-") || a.length() == 5) {
                throw new IllegalArgumentException(name + ": 振る舞いの属性は data- で始める（標準の属性の意味を変えない）: " + attribute);
            }
            ElementReactions.Binding prior = st.byAttribute.get(a);
            if (prior != null) throw conflict("属性 " + a + " の振る舞い", prior.origin(), name);
            st.byAttribute.put(a, new ElementReactions.Binding(adapt(factory), Set.of(a), name));
        }

        @Override
        public void addUserSheet(String css) {
            live();
            Objects.requireNonNull(css, "css");
            if (!css.isBlank()) st.sheets.append(css).append('\n');
        }

        @Override
        public <T> void provide(Class<T> type, T service) {
            live();
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(service, "service");
            if (!type.isInstance(service)) throw new IllegalArgumentException(name + ": " + service.getClass().getName() + " は " + type.getName() + " でない");
            String prior = st.serviceOrigins.get(type);
            if (prior != null) throw conflict("ホストの値 " + type.getName(), prior, name);
            st.services.put(type, service);
            st.serviceOrigins.put(type, name);
        }

        private String checkTag(String tag) {
            Objects.requireNonNull(tag, "tag");
            if (!validCustomElementName(tag) || RESERVED.contains(tag)) {
                throw new IllegalArgumentException(name + ": 独自要素の名前は ASCII の小文字で始まり - を含み大文字を含まない（予約された名前を除く）: " + tag);
            }
            if (StandardElements.get(tag, null) != null) throw new IllegalArgumentException(name + ": エンジンの標準の要素 " + tag + " は定義し直せない");
            return tag;
        }
    }

    /** HTML §4.13.3 の valid custom element name（PCENChar は ASCII の外を許し、ASCII では小文字・数字・{@code - . _}）。 */
    static boolean validCustomElementName(String tag) {
        if (tag.isEmpty() || tag.charAt(0) < 'a' || tag.charAt(0) > 'z' || tag.indexOf('-') < 0) return false;
        for (int i = 0; i < tag.length(); i++) {
            char c = tag.charAt(i);
            if (c >= 0x80) continue;
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_')) return false;
        }
        return true;
    }

    /** URL のスキームの形（RFC 3986 §3.1。小文字にした後）。 */
    static boolean validScheme(String s) {
        if (s.isEmpty() || s.charAt(0) < 'a' || s.charAt(0) > 'z') return false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '+' || c == '-' || c == '.')) return false;
        }
        return true;
    }

    /** {@code src} の先頭のスキーム（小文字。2 文字以上。無ければ null）。 */
    static String schemeOf(String src) {
        int colon = src.indexOf(':');
        if (colon < 2) return null;
        String s = src.substring(0, colon).toLowerCase(Locale.ROOT);
        return validScheme(s) ? s : null;
    }

    private static IllegalStateException conflict(String what, String prior, String now) {
        return new IllegalStateException(what + " は " + prior + " が登録済み（" + now + " と重なる）");
    }

    /** 独自要素 1 つの定義。 */
    private static final class Spec implements ElementSpec {
        final Context ctx;
        final String tag;
        ElementTemplate template;
        ImageReference image;
        IntrinsicSizer sizer;
        ElementRenderer renderer;
        BehaviorFactory behavior;
        Set<String> observed = Set.of();
        boolean registered;

        Spec(Context ctx, String tag) {
            this.ctx = ctx;
            this.tag = tag;
        }

        private void open() {
            ctx.live();
            if (registered) throw new IllegalStateException(ctx.name + ": " + tag + " は register() 済み");
        }

        /** 展開・画像・採寸と描画（BX-363C）のうち、{@code kind} 以外がもう選ばれていれば断る。 */
        private void only(String kind) {
            String other = template != null && !kind.equals("expand") ? "expand" : image != null && !kind.equals("image") ? "image"
                    : (sizer != null || renderer != null) && !kind.equals("scene") ? "intrinsicSize・renderer" : null;
            if (other != null) throw new IllegalStateException(ctx.name + ": " + tag + " に " + other + " と " + kind + " は同時に使えない");
        }

        @Override
        public ElementSpec expand(ElementTemplate template) {
            open();
            only("expand");
            this.template = Objects.requireNonNull(template, "template");
            return this;
        }

        @Override
        public ElementSpec image(ImageReference reference) {
            open();
            only("image");
            this.image = Objects.requireNonNull(reference, "reference");
            return this;
        }

        @Override
        public ElementSpec intrinsicSize(IntrinsicSizer sizer) {
            open();
            only("scene");
            this.sizer = Objects.requireNonNull(sizer, "sizer");
            return this;
        }

        @Override
        public ElementSpec renderer(ElementRenderer renderer) {
            open();
            only("scene");
            this.renderer = Objects.requireNonNull(renderer, "renderer");
            return this;
        }

        @Override
        public ElementSpec behavior(BehaviorFactory factory, String... observedAttributes) {
            open();
            this.behavior = Objects.requireNonNull(factory, "factory");
            Set<String> o = new java.util.LinkedHashSet<>();
            for (String a : observedAttributes) o.add(Objects.requireNonNull(a, "observedAttributes").toLowerCase(Locale.ROOT));
            this.observed = Set.copyOf(o);
            return this;
        }

        @Override
        public void register() {
            open();
            if (template != null && behavior != null) {
                throw new IllegalStateException(ctx.name + ": " + tag + " は展開する（expand）か要素を残して振る舞いを結ぶ（behavior）かのどちらか");
            }
            Staging st = ctx.st;
            String prior = st.tags.get(tag);
            if (prior != null) throw conflict("タグ " + tag, prior, ctx.name);
            st.tags.put(tag, ctx.name);
            if (image != null) st.elements.put(tag, ElementDefinition.host(tag, imagePainter(image)));
            if (sizer != null || renderer != null) st.elements.put(tag, ElementDefinition.host(tag, st.renderers.painter(tag, sizer, renderer)));
            if (template != null) st.macros.put(tag, macro(template));
            if (behavior != null) st.byTag.put(tag, new ElementReactions.Binding(adapt(behavior), observed, ctx.name));
            registered = true;
        }
    }

    /** 画像として描く置換要素の差し込み。 */
    private static CustomElementPainter imagePainter(ImageReference reference) {
        return new CustomElementPainter() {
            @Override public ReplacedKind kind() { return ReplacedKind.IMAGE_LIKE; }
            @Override public String resolveSrc(Map<String, String> attrs, String src) {
                String r = reference.resolve(java.util.Collections.unmodifiableMap(attrs), src == null ? "" : src);
                return r == null ? "" : r;
            }
        };
    }

    /** 展開の規則（文字列の断片を解析し、元の要素の場所へ差し込む節の列にする）。 */
    private static TagMacro macro(ElementTemplate t) {
        return source -> {
            String html = t.expand(java.util.Collections.unmodifiableMap(source.attributesCopy()), HtmlMarkup.getInnerHTML(source));
            if (html == null) return null;
            HtmlNode root = HtmlParser.parseFragment(html, "div");
            List<HtmlNode> out = new ArrayList<>();
            for (HtmlNode child : new ArrayList<>(root.children())) out.add(child.cloneNode(true));
            return out;
        };
    }

    /** 公開の振る舞いを内部の口へ（要素の節は公開の {@link Element}）。 */
    private static ElementReactions.Factory adapt(BehaviorFactory factory) {
        return node -> {
            ElementBehavior b = factory.create((Element) node);
            if (b == null) return null;
            return new ElementReactions.Behavior() {
                @Override public void connected() { b.connected(); }
                @Override public void attributeChanged(String name, String oldValue, String newValue) { b.attributeChanged(name, oldValue, newValue); }
                @Override public void disconnected() { b.disconnected(); }
            };
        };
    }
}
