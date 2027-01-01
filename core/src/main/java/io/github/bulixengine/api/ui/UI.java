package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.DOMTokenList;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.event.EventListener;
import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.Signals;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Java で画面を組む関数（計画書 §2.5 の BX-364A）。{@code import static io.github.bulixengine.api.ui.UI.*} と
 * {@code import static io.github.bulixengine.api.signal.Signals.*} で使う。
 *
 * <pre>{@code
 * var count = signal(0);
 * var doubled = computed(count, n -> n * 2);
 * Mount mount = render(
 *     div(className("counter"),
 *         button(onClick(e -> count.update(n -> n + 1)), "加算"),
 *         span(text(doubled, Object::toString))),
 *     window.getDocument().getBody());
 * }</pre>
 *
 * <p>要素の関数は部品を順に受ける: {@link Prop}（{@link #id}・{@link #className}・{@link #attr}・{@link #style}・{@code on*}・{@link #key}・
 * {@link #ref}・{@link #bind}）、子（{@link VNode}・文字・{@link Signal}〈値に結んだ文字〉・DOM の {@link Node}・それらの {@link Iterable}・配列・
 * {@code Stream}）、何も置かない {@code null} と {@code Boolean}。文字にするのは {@link CharSequence}・{@link Number}・{@link Character} だけで、
 * ほかの値（CSS の宣言、{@code toString()} を忘れた自分の型など）は {@link IllegalArgumentException} にする。条件と繰り返しは {@link #dynamic}（値から子を作る関数と {@link #key}）で書く。
 * イベントのリスナーは DOM の {@code Event} を受ける。要素を探すのは DOM（{@code querySelector}・{@code getElementById}）。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class UI {

    private UI() {}

    static final Pattern WHITESPACE = Pattern.compile("\\s+");

    // ---- 描く

    /**
     * {@code container} の子を {@code vnode} を描いたものに入れ替え、購読の持ち主 {@link Mount} を返す。同じ入れ物へ描き直すときは
     * {@link Mount#render}（前の購読はその場で外れる）。
     */
    public static Mount render(VNode vnode, Node container) {
        return new Mount(vnode, container);
    }

    // ---- 部分木

    /** {@code tag} の要素。 */
    public static VNode element(String tag, Object... items) {
        Objects.requireNonNull(tag, "tag");
        Children.Parts p = Children.element(items);
        return new ElementNode(tag, List.copyOf(p.props), List.copyOf(p.children), List.copyOf(p.refs), p.key);
    }

    /** 要素を挟まない子の並び。 */
    public static VNode fragment(Object... children) {
        return new FragmentNode(List.copyOf(Children.nodes(children)));
    }

    /** 値に結んだ文字（1 つの Text の中身だけが替わる）。{@code null} の値・結果は空の文字。 */
    public static <T> VNode text(Signal<T> source, Function<? super T, ?> format) {
        return new SignalText<>(Objects.requireNonNull(source, "source"), Objects.requireNonNull(format, "format"));
    }

    /**
     * 値から子を作る場所（条件と繰り返し）。値が変わるたびに {@code render} を呼び、返した子（{@link VNode}・文字・それらの並び・{@code null}）を
     * 並べ直す。前と同じ {@link #key} の要素は節と購読を使い回し、ほかの子はその場で購読を外して作り直す。包む要素は足さない。
     *
     * <pre>{@code
     * dynamic(tab, t -> t.equals("home") ? home() : settings())
     * ul(dynamic(tasks, list -> list.stream().map(t -> li(key(t), t.title())).toList()))
     * }</pre>
     *
     * <p><b>同じ key の子は中身も使い回す</b>: 前と同じ key なら、{@code render} が返した新しい文字・属性・リスナーは使わず、前に描いた節を
     * そのまま残す。上の例は key が値そのもの（{@code t}）なので、値が変われば別の子として作り直す。{@code id} を key にして節（フォーカス・
     * 入力中の文字・補間）を保ちたいときは、変わる所を値に結ぶ:</p>
     *
     * <pre>{@code
     * li(key(t.id()), text(tasks, list -> titleOf(list, t.id())))
     * }</pre>
     *
     * <p>key が重なる・{@code render} や子の指定が投げるなど、次の子を作れなければ何も変えずに投げる。</p>
     */
    public static <T> VNode dynamic(Signal<T> source, Function<? super T, ?> render) {
        return new DynamicNode<>(Objects.requireNonNull(source, "source"), Objects.requireNonNull(render, "render"));
    }

    public static VNode div(Object... items) { return element("div", items); }
    public static VNode span(Object... items) { return element("span", items); }
    public static VNode p(Object... items) { return element("p", items); }
    public static VNode a(Object... items) { return element("a", items); }
    public static VNode b(Object... items) { return element("b", items); }
    public static VNode strong(Object... items) { return element("strong", items); }
    public static VNode i(Object... items) { return element("i", items); }
    public static VNode em(Object... items) { return element("em", items); }
    public static VNode small(Object... items) { return element("small", items); }
    public static VNode code(Object... items) { return element("code", items); }
    public static VNode pre(Object... items) { return element("pre", items); }
    public static VNode hr(Object... items) { return element("hr", items); }
    public static VNode br(Object... items) { return element("br", items); }
    public static VNode h1(Object... items) { return element("h1", items); }
    public static VNode h2(Object... items) { return element("h2", items); }
    public static VNode h3(Object... items) { return element("h3", items); }
    public static VNode h4(Object... items) { return element("h4", items); }
    public static VNode h5(Object... items) { return element("h5", items); }
    public static VNode h6(Object... items) { return element("h6", items); }
    public static VNode header(Object... items) { return element("header", items); }
    public static VNode footer(Object... items) { return element("footer", items); }
    public static VNode aside(Object... items) { return element("aside", items); }
    public static VNode section(Object... items) { return element("section", items); }
    public static VNode article(Object... items) { return element("article", items); }
    public static VNode nav(Object... items) { return element("nav", items); }
    public static VNode ul(Object... items) { return element("ul", items); }
    public static VNode ol(Object... items) { return element("ol", items); }
    public static VNode li(Object... items) { return element("li", items); }
    public static VNode button(Object... items) { return element("button", items); }
    public static VNode input(Object... items) { return element("input", items); }
    public static VNode textarea(Object... items) { return element("textarea", items); }
    public static VNode label(Object... items) { return element("label", items); }
    public static VNode select(Object... items) { return element("select", items); }
    public static VNode option(Object... items) { return element("option", items); }
    public static VNode form(Object... items) { return element("form", items); }
    public static VNode img(Object... items) { return element("img", items); }
    public static VNode table(Object... items) { return element("table", items); }
    public static VNode thead(Object... items) { return element("thead", items); }
    public static VNode tbody(Object... items) { return element("tbody", items); }
    public static VNode tr(Object... items) { return element("tr", items); }
    public static VNode th(Object... items) { return element("th", items); }
    public static VNode td(Object... items) { return element("td", items); }

    // ---- 指定

    public static Prop id(String id) {
        Objects.requireNonNull(id, "id");
        return el -> el.setId(id);
    }

    /** クラスを足す（空白で区切った複数の名前でもよい。幾つ掛けても足し合わせる）。 */
    public static Prop className(String names) {
        Objects.requireNonNull(names, "names");
        return el -> addTokens(el.getClassList(), names);
    }

    /** 値に結んだクラス（値が変わると、前の値の名前のうち、ほかの {@code className} が挙げていないものだけを外す）。 */
    public static Prop className(Signal<String> names) {
        Objects.requireNonNull(names, "names");
        return new BoundClasses.ClassProp(names);
    }

    /** {@code force} が true の間だけクラス {@code token} を付ける（{@code classList.toggle(token, force)}。状態のクラスに使う）。 */
    public static Prop toggleClass(String token, Signal<Boolean> force) {
        Objects.requireNonNull(token, "token");
        return bind(force, (el, on) -> el.getClassList().toggle(token, Boolean.TRUE.equals(on)));
    }

    /** {@code label} の {@code for}（DOM の {@code htmlFor}）。 */
    public static Prop htmlFor(String id) {
        return attr("for", id);
    }

    /** 属性。{@code null} と {@code false} は付けず、{@code true} は値の無い属性。 */
    public static Prop attr(String name, @Nullable Object value) {
        Objects.requireNonNull(name, "name");
        return el -> setAttr(el, name, value);
    }

    /** 値に結んだ属性（{@code null}・{@code false} で外し、{@code true} で値の無い属性）。 */
    public static Prop attr(String name, Signal<?> value) {
        Objects.requireNonNull(name, "name");
        return bind(value, (el, v) -> setAttr(el, name, v));
    }

    /** インラインスタイルの全体（{@code style} 属性。作者の CSS と同じパーサーを通る）。 */
    public static Prop style(String cssText) {
        Objects.requireNonNull(cssText, "cssText");
        return el -> el.setAttribute("style", cssText);
    }

    /** インラインスタイルの 1 つのプロパティ（CSS の名前。{@code --name} も）。 */
    public static Prop style(String property, String value) {
        Objects.requireNonNull(property, "property");
        Objects.requireNonNull(value, "value");
        return el -> el.getStyle().setProperty(property, value);
    }

    /** 値に結んだインラインスタイルの 1 つのプロパティ（{@code null}・空で外す）。 */
    public static Prop style(String property, Signal<?> value) {
        Objects.requireNonNull(property, "property");
        return bind(value, (el, v) -> {
            String s = v == null ? "" : v.toString();
            if (s.isBlank()) el.getStyle().removeProperty(property);
            else el.getStyle().setProperty(property, s);
        });
    }

    /**
     * 値を要素へ写す指定（描くとすぐ 1 回、値が変わるたびに 1 回 {@code apply} を呼ぶ）。購読は描いた {@link Mount} が持つ。
     * {@code apply} は同じ指定を掛けた全ての要素で共有するので、要素ごとの覚えを持たない。
     */
    public static <T> Prop bind(Signal<T> source, BiConsumer<? super Element, ? super T> apply) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(apply, "apply");
        return new BoundProp() {
            @Override
            void apply(Element el, Scope scope) {
                scope.own(Signals.effect(source, v -> apply.accept(el, v)));
            }
        };
    }

    /** {@link #dynamic} の子の同一性（{@code equals} で比べる。同じ key の要素は節と購読を中身ごと使い回す。{@link #dynamic} の注意を参照）。 */
    public static Prop key(Object key) {
        return new KeyProp(Objects.requireNonNull(key, "key"));
    }

    /** 描いた要素を受け取る（子を作った後に 1 回。{@link Ref} をそのまま渡せる）。 */
    public static Prop ref(Consumer<? super Element> callback) {
        return new RefProp(Objects.requireNonNull(callback, "callback"));
    }

    public static Prop on(String type, EventListener listener) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(listener, "listener");
        return el -> el.addEventListener(type, listener);
    }

    public static Prop onClick(EventListener listener) { return on("click", listener); }
    public static Prop onInput(EventListener listener) { return on("input", listener); }
    public static Prop onChange(EventListener listener) { return on("change", listener); }
    public static Prop onKeyDown(EventListener listener) { return on("keydown", listener); }
    public static Prop onKeyUp(EventListener listener) { return on("keyup", listener); }
    public static Prop onMouseEnter(EventListener listener) { return on("mouseenter", listener); }
    public static Prop onMouseLeave(EventListener listener) { return on("mouseleave", listener); }

    /** key の印（要素の部品の仕分けが拾う）。 */
    record KeyProp(Object key) implements Prop {
        @Override
        public void apply(Element element) {}
    }

    /** ref の印（子を作った後に呼ぶ）。 */
    record RefProp(Consumer<? super Element> callback) implements Prop {
        @Override
        public void apply(Element element) {
            callback.accept(element);
        }
    }

    private static void setAttr(Element el, String name, @Nullable Object value) {
        if (value == null || Boolean.FALSE.equals(value)) el.removeAttribute(name);
        else if (Boolean.TRUE.equals(value)) el.setAttribute(name, "");
        else el.setAttribute(name, value.toString());
    }

    private static void addTokens(DOMTokenList list, String raw) {
        if (raw.isBlank()) return;
        for (String t : WHITESPACE.split(raw.trim())) list.add(t);
    }
}
