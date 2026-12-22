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
            case "canvas" -> new CanvasElement(name);
            case "audio" -> new Audio(name);
            case "style" -> new Style(name);
            case "link" -> new Link(name);
            case "dialog" -> new Dialog(name);
            case "template" -> new Template(name);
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
            String next = value == null ? "" : value;
            boolean replaced = !next.equals(getValue());
            setAttribute("value", next);
            if (replaced) TextControls.valueReplaced(this);
        }
    }

    /** 文字の欄の選択の口（HTML §4.10.20）。中身は {@link TextControls}。 */
    abstract static class TextValued extends Valued {
        TextValued(String tag) { super(tag); }

        public void setSelectionStart(int start) { TextControls.setStart(this, start); }

        public void setSelectionEnd(int end) { TextControls.setEnd(this, end); }

        public void setSelectionDirection(String direction) { TextControls.setDirection(this, direction); }

        public void setSelectionRange(int start, int end) { TextControls.setRange(this, start, end, "none"); }

        public void setSelectionRange(int start, int end, String direction) { TextControls.setRange(this, start, end, direction); }

        public void setRangeText(String replacement) { TextControls.replaceSelection(this, replacement); }

        public void setRangeText(String replacement, int start, int end) { TextControls.replaceRange(this, replacement, start, end, "preserve"); }

        public void setRangeText(String replacement, int start, int end, String selectionMode) {
            TextControls.replaceRange(this, replacement, start, end, selectionMode);
        }

        public void select() { TextControls.selectAll(this); }
    }

    /** HTML §4.10.5.1 の {@code type} の値（無い・知らない値は {@code text}）。 */
    private static final Set<String> INPUT_TYPES = Set.of("hidden", "text", "search", "tel", "url", "email", "password", "date",
            "month", "week", "time", "datetime-local", "number", "range", "color", "checkbox", "radio", "file", "submit", "image",
            "reset", "button");

    static final class Input extends TextValued implements HTMLInputElement {
        Input(String tag) { super(tag); }

        @Nullable @Override public Integer getSelectionStart() { return TextControls.applies(this) ? TextControls.selection(this).start() : null; }

        @Nullable @Override public Integer getSelectionEnd() { return TextControls.applies(this) ? TextControls.selection(this).end() : null; }

        @Nullable @Override public String getSelectionDirection() { return TextControls.applies(this) ? TextControls.selection(this).direction() : null; }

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

    static final class TextArea extends TextValued implements HTMLTextAreaElement {
        TextArea(String tag) { super(tag); }

        @Override public int getSelectionStart() { return TextControls.selection(this).start(); }

        @Override public int getSelectionEnd() { return TextControls.selection(this).end(); }

        @Override public String getSelectionDirection() { return TextControls.selection(this).direction(); }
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

    /** {@code <style>}（M6f-3D）。シートは文書のシートの源（{@link DocumentSheets}）が持つ。 */
    static final class Style extends HtmlElement implements io.github.bulixengine.web.HTMLStyleElement {
        Style(String tag) { super(tag); }

        @Override public String getMedia() { return reflect(this, "media"); }

        @Override public void setMedia(String media) { setAttribute("media", media == null ? "" : media); }

        @Override public boolean isDisabled() { return getSheet() != null && getSheet().isDisabled(); }

        @Override public void setDisabled(boolean disabled) { if (getSheet() != null) getSheet().setDisabled(disabled); }

        @Nullable @Override public io.github.bulixengine.web.CSSStyleSheet getSheet() { return sheetOf(this); }
    }

    /** {@code <link>}（M6f-3D）。 */
    static final class Link extends HtmlElement implements io.github.bulixengine.web.HTMLLinkElement {
        Link(String tag) { super(tag); }

        @Override public String getHref() { return reflect(this, "href"); }

        @Override public void setHref(String href) { setAttribute("href", href == null ? "" : href); }

        @Override public String getRel() { return reflect(this, "rel"); }

        @Override public void setRel(String rel) { setAttribute("rel", rel == null ? "" : rel); }

        @Override public String getMedia() { return reflect(this, "media"); }

        @Override public void setMedia(String media) { setAttribute("media", media == null ? "" : media); }

        @Override public boolean isDisabled() { return hasAttribute("disabled"); }

        @Override public void setDisabled(boolean disabled) { reflectBoolean(this, "disabled", disabled); }

        @Nullable @Override public io.github.bulixengine.web.CSSStyleSheet getSheet() { return hasAttribute("disabled") ? null : sheetOf(this); }
    }

    @Nullable
    private static io.github.bulixengine.web.CSSStyleSheet sheetOf(HtmlElement el) {
        return el.getOwnerDocument() instanceof HtmlDocument doc ? doc.sheets().sheetOf(el) : null;
    }

    /** {@code <dialog>}（M6f-3D。開閉と Top Layer は {@link TopLayerOps}）。 */
    /** {@code <template>}（中身の置き場は {@link HtmlElement#getContent}）。 */
    static final class Template extends HtmlElement implements io.github.bulixengine.web.HTMLTemplateElement {
        Template(String tag) { super(tag); }

        @Override public HtmlDocument.HtmlDocumentFragment getContent() { return super.getContent(); }
    }

    static final class Dialog extends HtmlElement implements io.github.bulixengine.web.HTMLDialogElement {
        private String returnValue = "";

        Dialog(String tag) { super(tag); }

        @Override public boolean isOpen() { return hasAttribute("open"); }

        @Override public void setOpen(boolean open) { reflectBoolean(this, "open", open); }

        @Override public String getReturnValue() { return returnValue; }

        @Override public void setReturnValue(String value) { returnValue = value == null ? "" : value; }

        @Override
        public void close(String value) {
            if (!hasAttribute("open")) return;
            setReturnValue(value);
            close();
        }
    }
}
