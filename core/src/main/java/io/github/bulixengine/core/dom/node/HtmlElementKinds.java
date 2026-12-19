package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.HTMLAudioElement;
import io.github.bulixengine.web.HTMLButtonElement;
import io.github.bulixengine.web.HTMLFieldSetElement;
import io.github.bulixengine.web.HTMLFormElement;
import io.github.bulixengine.web.HTMLInputElement;
import io.github.bulixengine.web.HTMLObjectElement;
import io.github.bulixengine.web.HTMLOutputElement;
import io.github.bulixengine.web.HTMLSelectElement;
import io.github.bulixengine.web.HTMLTextAreaElement;
import io.github.bulixengine.web.HTMLVideoElement;
import io.github.bulixengine.core.dom.element.ElementRole;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/**
 * 種類ごとの要素の型（M6f-3A）。名前から型を選ぶのは {@link #create} の 1 か所で、解析・{@code createElement}・複製の全てがここを通る
 * （同じ種類の要素は、どこから得ても同じ公開の型を実装する）。検証・送信・再生の中身は {@link HtmlElement} の内部の口
 * （{@link ConstraintValidator}・{@link FormController}・{@link MediaElementOps}）にあり、ここの型は公開のインターフェースを足すだけ。
 * 値・種類・名前・無効はそれぞれの属性を映す（このエンジンは編集した値を {@code value} 属性に書く）。
 */
final class HtmlElementKinds {
    private HtmlElementKinds() {}

    static HtmlElement create(String tag) {
        String name = tag == null ? "" : tag;
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "input" -> new Input(name);
            case "button" -> new Button(name);
            case "select" -> new Select(name);
            case "textarea" -> new TextArea(name);
            case "output" -> new Output(name);
            case "fieldset" -> new FieldSet(name);
            case "object" -> new ObjectElement(name);
            case "form" -> new Form(name);
            case "video" -> new Video(name);
            case "audio" -> new Audio(name);
            default -> new HtmlElement(name);
        };
    }

    /** 属性を映す文字の値（無ければ空）。 */
    static String reflect(HtmlElement el, String attribute) {
        String v = el.getAttribute(attribute);
        return v != null ? v : "";
    }

    static void reflectBoolean(HtmlElement el, String attribute, boolean on) {
        if (on) el.setAttribute(attribute, "");
        else el.removeAttribute(attribute);
    }

    /** 部品の属する form（{@code form} 属性の id、無ければ祖先の form。HTML §4.10.17.3）。 */
    @Nullable
    static HTMLFormElement formOf(HtmlElement el) {
        String id = el.getAttribute("form");
        if (id != null) {
            return el.getOwnerDocument() instanceof HtmlDocument doc && doc.getElementById(id) instanceof HTMLFormElement f ? f : null;
        }
        for (HtmlNode a = el.parent(); a != null; a = a.parent()) {
            if (a instanceof HTMLFormElement f) return f;
        }
        return null;
    }

    /** 制約の検証の口（§4.10.20.3）を持つ部品。中身は {@link HtmlElement} の内部の口。 */
    abstract static class Listed extends HtmlElement {
        Listed(String tag) { super(tag); }

        @Nullable public HTMLFormElement getForm() { return formOf(this); }

        public String getName() { return reflect(this, "name"); }

        public void setName(String name) { setAttribute("name", name == null ? "" : name); }
    }

    /** 名前・無効の属性を持つ部品。 */
    abstract static class Control extends Listed {
        Control(String tag) { super(tag); }

        public boolean isDisabled() { return hasAttribute("disabled"); }

        public void setDisabled(boolean disabled) { reflectBoolean(this, "disabled", disabled); }
    }

    /** 値を持つ部品（{@code value} 属性を映す）。 */
    abstract static class Valued extends Control {
        Valued(String tag) { super(tag); }

        public String getValue() { return reflect(this, "value"); }

        public void setValue(String value) {
            captureFormDefaults();
            setAttribute("value", value == null ? "" : value);
        }
    }

    /** HTML §4.10.5.1 の {@code type} の値（無い・知らない値は {@code text}）。 */
    private static final Set<String> INPUT_TYPES = Set.of("hidden", "text", "search", "tel", "url", "email", "password", "date",
            "month", "week", "time", "datetime-local", "number", "range", "color", "checkbox", "radio", "file", "submit", "image",
            "reset", "button");

    static final class Input extends Valued implements HTMLInputElement {
        Input(String tag) { super(tag); }

        @Override
        public String getType() {
            String t = reflect(this, "type").toLowerCase(Locale.ROOT);
            return INPUT_TYPES.contains(t) ? t : "text";
        }

        @Override public void setType(String type) { setAttribute("type", type == null ? "" : type); }

        @Override public boolean isChecked() { return hasAttribute("checked"); }

        @Override
        public void setChecked(boolean checked) {
            captureFormDefaults();
            reflectBoolean(this, "checked", checked);
        }
    }

    static final class Button extends Control implements HTMLButtonElement {
        Button(String tag) { super(tag); }

        @Override
        public String getType() {
            String t = reflect(this, "type").toLowerCase(Locale.ROOT);
            return t.equals("reset") || t.equals("button") ? t : "submit";
        }
    }

    static final class Select extends Valued implements HTMLSelectElement {
        Select(String tag) { super(tag); }

        /**
         * HTML §4.10.7 の {@code value}: 選ばれた選択肢の値。この版は選んだ値を {@code value} 属性に持ち、無ければ {@code selected} の付いた
         * 最初の選択肢、それも無ければ無効でない最初の選択肢（単一選択の選択の設定の手順）。選択肢の値は {@code value} 属性、無ければ文字。
         */
        @Override
        public String getValue() {
            String chosen = getAttribute("value");
            if (chosen != null) return chosen;
            HtmlNode firstEnabled = null;
            for (HtmlNode o : options()) {
                if (o.hasAttribute("selected")) return optionValue(o);
                if (firstEnabled == null && !o.hasAttribute("disabled")) firstEnabled = o;
            }
            return firstEnabled != null ? optionValue(firstEnabled) : "";
        }

        private java.util.List<HtmlNode> options() {
            java.util.List<HtmlNode> out = new java.util.ArrayList<>();
            for (HtmlNode c : children()) {
                if (c.is(ElementRole.OPTION)) out.add(c);
                else if (c instanceof HtmlElement g && "optgroup".equals(g.getLocalName())) {
                    for (HtmlNode o : g.children()) if (o.is(ElementRole.OPTION)) out.add(o);
                }
            }
            return out;
        }

        private static String optionValue(HtmlNode option) {
            String v = option.getAttribute("value");
            if (v != null) return v;
            String text = option.getTextContent();
            return text == null ? "" : AsciiWhitespace.stripAndCollapse(text);
        }
    }

    static final class TextArea extends Valued implements HTMLTextAreaElement {
        TextArea(String tag) { super(tag); }
    }

    static final class Output extends Listed implements HTMLOutputElement {
        Output(String tag) { super(tag); }
    }

    static final class FieldSet extends Control implements HTMLFieldSetElement {
        FieldSet(String tag) { super(tag); }
    }

    static final class ObjectElement extends Listed implements HTMLObjectElement {
        ObjectElement(String tag) { super(tag); }
    }

    static final class Form extends HtmlElement implements HTMLFormElement {
        Form(String tag) { super(tag); }
    }

    static final class Video extends HtmlElement implements HTMLVideoElement {
        Video(String tag) { super(tag); }
    }

    static final class Audio extends HtmlElement implements HTMLAudioElement {
        Audio(String tag) { super(tag); }
    }
}
