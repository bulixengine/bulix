package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.form.FormData;
import io.github.bulixengine.api.form.HTMLButtonElement;
import io.github.bulixengine.api.form.HTMLFieldSetElement;
import io.github.bulixengine.api.form.HTMLFormElement;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLObjectElement;
import io.github.bulixengine.api.form.HTMLOutputElement;
import io.github.bulixengine.api.form.HTMLSelectElement;
import io.github.bulixengine.api.form.HTMLTextAreaElement;
import io.github.bulixengine.api.html.HTMLAudioElement;
import io.github.bulixengine.api.html.HTMLVideoElement;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.focus_and_activation.TopLayerOps;
import io.github.bulixengine.core.l2_document.dom.form_controls.ConstraintValidator;
import io.github.bulixengine.core.l2_document.dom.form_controls.ControlState;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormControl;
import io.github.bulixengine.core.l2_document.dom.form_controls.FormRules;
import io.github.bulixengine.core.l2_document.dom.form_controls.NumberRange;
import io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions;
import io.github.bulixengine.core.l2_document.dom.form_controls.TextControls;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Set;

/**
 * 種類ごとの要素の型（BX-361A）。名前から型を選ぶのは {@link #create} の 1 か所で、解析・{@code createElement}・複製の全てがここを通る
 * （同じ種類の要素は、どこから得ても同じ公開の型を実装する）。検証・送信・再生の中身は {@link HtmlElement} の内部の口
 * （{@link ConstraintValidator}・{@code FormController}・{@code MediaElementOps}）にあり、ここの型は公開のインターフェースを足すだけ。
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
            case "label" -> new Label(name);
            case "video" -> new Video(name);
            case "img" -> new ImageElement(name);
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

    /** 制約の検証の口（§4.10.20.3）を持つ部品。中身は {@link HtmlElement} の内部の口。 */
    abstract static class Listed extends HtmlElement {
        Listed(String tag) { super(tag); }

        @Nullable public HTMLFormElement getForm() { return (HTMLFormElement) FormRules.formOf(this); }

        public String getName() { return reflect(this, "name"); }

        public void setName(String name) { setAttribute("name", name == null ? "" : name); }
    }

    /** 名前・無効の属性を持つ部品。form の送信とリセットは、種類ごとの {@link #appendEntries} と {@link #resetState} を使う（BX-388）。 */
    abstract static class Control extends Listed implements FormControl {
        Control(String tag) { super(tag); }

        public boolean isDisabled() { return hasAttribute("disabled"); }

        public void setDisabled(boolean disabled) { reflectBoolean(this, "disabled", disabled); }

        @Override public void appendEntries(FormData data, boolean submitter) {}

        @Override public void resetState() {}

        /** 名前があれば、その名前で {@code value} を足す。 */
        final void append(FormData data, String value) {
            if (!getName().isEmpty()) data.append(getName(), value);
        }
    }

    /** 値を持つ部品（{@code value} 属性を映す）。 */
    abstract static class Valued extends Control {
        Valued(String tag) { super(tag); }

        public String getValue() { return reflect(this, "value"); }

        public void setValue(String value) {
            ControlState.capture(this);
            String next = value == null ? "" : value;
            boolean replaced = !next.equals(getValue());
            setAttribute("value", next);
            if (replaced) TextControls.valueReplaced(this);
        }

        @Override public void appendEntries(FormData data, boolean submitter) { append(data, ConstraintValidator.getControlValue(this)); }

        @Override public void resetState() { restore("value", ControlState.initialValue(this)); }

        final void restore(String attribute, @Nullable String initial) {
            if (initial != null) setAttribute(attribute, initial);
            else removeAttribute(attribute);
        }
    }

    /** 文字の欄の選択の口（HTML §4.10.20）。中身は {@link TextControls}。 */
    abstract static class TextValued extends Valued {
        TextValued(String tag) { super(tag); }

        public void setSelectionStart(int start) { TextControls.moveStart(this, start); }

        public void setSelectionEnd(int end) { TextControls.moveEnd(this, end); }

        public void setSelectionDirection(String direction) { TextControls.turn(this, direction); }

        public void setSelectionRange(int start, int end) { TextControls.select(this, start, end, "none"); }

        public void setSelectionRange(int start, int end, String direction) { TextControls.select(this, start, end, direction); }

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

        /** つまみは、いつも範囲の中の刻みの値を答える（HTML の value sanitization algorithm。{@link NumberRange}）。 */
        @Override public String getValue() { return definition().control() == ControlKind.RANGE ? NumberRange.of(this).text() : super.getValue(); }

        @Override public boolean isChecked() { return hasAttribute("checked"); }

        @Override
        public void setChecked(boolean checked) {
            ControlState.capture(this);
            if (checked && getType().equals("radio")) FormRules.uncheckOthers(this);
            reflectBoolean(this, "checked", checked);
        }

        @Override
        public void appendEntries(FormData data, boolean submitter) {
            switch (getType()) {
                case "checkbox", "radio" -> {
                    if (isChecked()) append(data, getAttributeOr("value", "on"));
                }
                case "submit", "reset", "button" -> {
                    if (submitter) super.appendEntries(data, true);
                }
                case "image" -> { // 押した点（このエンジンのクリックは画像の中の点を持たないので 0）
                    String prefix = getName().isEmpty() ? "" : getName() + ".";
                    if (submitter) data.append(prefix + "x", "0");
                    if (submitter) data.append(prefix + "y", "0");
                }
                default -> super.appendEntries(data, submitter);
            }
        }

        @Override
        public void resetState() {
            switch (getType()) {
                case "checkbox", "radio" -> restore("checked", ControlState.initiallyChecked(this) ? "" : null);
                default -> super.resetState();
            }
        }
    }

    static final class Button extends Control implements HTMLButtonElement {
        Button(String tag) { super(tag); }

        @Override
        public String getType() {
            String t = reflect(this, "type").toLowerCase(Locale.ROOT);
            return t.equals("reset") || t.equals("button") ? t : "submit";
        }

        @Override
        public void appendEntries(FormData data, boolean submitter) {
            if (submitter) append(data, reflect(this, "value"));
        }
    }

    static final class Select extends Valued implements HTMLSelectElement {
        Select(String tag) { super(tag); }

        /** 選ばれている最初の選択肢の値（無ければ空。HTML §4.10.7。{@link SelectOptions}）。 */
        @Override public String getValue() { return SelectOptions.valueOf(this); }

        @Override
        public void appendEntries(FormData data, boolean submitter) {
            for (HtmlNode o : SelectOptions.selected(this)) if (!SelectOptions.isDisabled(o)) append(data, SelectOptions.value(o));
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

    static final class Label extends HtmlElement {
        Label(String tag) { super(tag); }
    }

    static final class Video extends HtmlElement implements HTMLVideoElement {
        Video(String tag) { super(tag); }
    }

    static final class Audio extends HtmlElement implements HTMLAudioElement {
        Audio(String tag) { super(tag); }
    }

    /** {@code <style>}（BX-361D）。シートは文書のシートの源が持つ。 */
    static final class Style extends HtmlElement implements io.github.bulixengine.api.html.HTMLStyleElement {
        Style(String tag) { super(tag); }

        @Override public String getMedia() { return reflect(this, "media"); }

        @Override public void setMedia(String media) { setAttribute("media", media == null ? "" : media); }

        @Override public boolean isDisabled() { return getSheet() != null && getSheet().isDisabled(); }

        @Override public void setDisabled(boolean disabled) { if (getSheet() != null) getSheet().setDisabled(disabled); }

        @Nullable @Override public io.github.bulixengine.api.cssom.CSSStyleSheet getSheet() { return sheetOf(this); }
    }

    /** {@code <link>}（BX-361D）。 */
    static final class Link extends HtmlElement implements io.github.bulixengine.api.html.HTMLLinkElement {
        Link(String tag) { super(tag); }

        @Override public String getHref() { return reflect(this, "href"); }

        @Override public void setHref(String href) { setAttribute("href", href == null ? "" : href); }

        @Override public String getRel() { return reflect(this, "rel"); }

        @Override public void setRel(String rel) { setAttribute("rel", rel == null ? "" : rel); }

        @Override public String getMedia() { return reflect(this, "media"); }

        @Override public void setMedia(String media) { setAttribute("media", media == null ? "" : media); }

        @Override public boolean isDisabled() { return hasAttribute("disabled"); }

        @Override public void setDisabled(boolean disabled) { reflectBoolean(this, "disabled", disabled); }

        @Nullable @Override public io.github.bulixengine.api.cssom.CSSStyleSheet getSheet() { return hasAttribute("disabled") ? null : sheetOf(this); }
    }

    @Nullable
    private static io.github.bulixengine.api.cssom.CSSStyleSheet sheetOf(HtmlElement el) {
        return el.getOwnerDocument() instanceof DocumentContext doc ? doc.sheetOf(el) : null;
    }

    /** {@code <dialog>}（BX-361D。開閉と Top Layer は {@link TopLayerOps}）。 */
    /** {@code <template>}（HTML §4.12.3）。中身は子でなく、断片に置く。 */
    static final class Template extends HtmlElement implements io.github.bulixengine.api.html.HTMLTemplateElement {
        /** 中身（読むか書くまで作らない）。 */
        @Nullable private HtmlDocumentFragment content;

        Template(String tag) { super(tag); }

        @Override public boolean isTemplateElement() { return true; }

        @Nullable @Override protected HtmlNode templateContent() { return content; }

        @Override public HtmlNode contentContainer() { return getContent(); }

        @Override
        public HtmlDocumentFragment getContent() {
            if (content == null) {
                content = new HtmlDocumentFragment();
                NodeBuild.markTemplate(content, nodeDocument());
            }
            return content;
        }
    }

    static final class Dialog extends HtmlElement implements io.github.bulixengine.api.html.HTMLDialogElement {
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
            TopLayerOps.close(EventScope.of(this), this);
        }
    }
}
