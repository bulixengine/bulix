package io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard;

import io.github.bulixengine.core.l2_document.dom.event_objects.DragDataStore;
import io.github.bulixengine.platform.window.Clipboard;
import org.jetbrains.annotations.Nullable;

/**
 * 1 つのビューから見たクリップボードの中身（BX-376）。窓のクリップボード（{@link Clipboard}）が受けるのは文字だけなので、頁の入れたほかの形式は、このビューだけが持つ。
 * それが中身なのは、窓の文字が、一緒に入れた文字のままの間だけ（ほかの所でコピーされたら捨てる。文字を入れなかったコピーでは、窓の文字を空にする）。
 */
public final class ClipboardContents {
    private Clipboard window = Clipboard.inMemory();
    /** 頁が最後に入れた中身（窓の文字が替わったら null）。 */
    @Nullable
    private DragDataStore own;

    /** 窓のクリップボード（null ならこのビューの中だけのメモリ）。 */
    void window(@Nullable Clipboard clipboard) {
        window = clipboard != null ? clipboard : Clipboard.inMemory();
        own = null;
    }

    /** 選んだ文字 {@code text} を置く。 */
    public void put(String text) {
        own = null;
        window.set(text);
    }

    /** 頁の書いた中身 {@code data} を置く。 */
    public void put(DragDataStore data) {
        put(textOf(data));
        own = data.copy(DragDataStore.Mode.READ_ONLY);
    }

    /** 今の中身（{@code plain} なら文字だけ）。窓には 1 度だけ聞く。 */
    public DragDataStore read(boolean plain) {
        String text = window.get();
        if (text == null) text = "";
        if (own != null && !lines(text).equals(lines(textOf(own)))) own = null;
        if (own != null && !plain) return own;
        DragDataStore out = new DragDataStore(DragDataStore.Mode.READ_ONLY);
        if (!text.isEmpty()) out.putString("text/plain", text);
        return out;
    }

    private static String textOf(DragDataStore data) {
        String s = data.plainText();
        return s != null ? s : "";
    }

    /** 改行をそろえた文字（OS のクリップボードは、改行を CR LF に替えて返すことがある）。 */
    private static String lines(String s) { return s.replace("\r\n", "\n"); }
}
