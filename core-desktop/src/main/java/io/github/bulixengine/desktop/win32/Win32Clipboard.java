package io.github.bulixengine.desktop.win32;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.window.Clipboard;

/**
 * Windows のクリップボードの文字（{@code CF_UNICODETEXT}。FFM。計画書 §3.8 BX-259 ②）。窓 {@code owner} を持ち主にして開き、
 * 開けない（他のアプリが開いている）ときは空の文字・書かない、として扱う。
 */
public final class Win32Clipboard implements Clipboard {
    private final Win32Handles handles;
    private final long owner;

    Win32Clipboard(Win32Handles handles, long owner) {
        this.handles = handles;
        this.owner = owner;
    }

    @Override
    public String get() {
        if (!handles.openClipboard(owner)) return "";
        try {
            long h = (long) Win32.GetClipboardData.invokeExact(Win32.CF_UNICODETEXT);
            return h == 0L ? "" : Win32Ole.readWideHGlobal(h);
        } catch (Throwable t) {
            throw Win32.rethrow(t);
        } finally {
            handles.closeClipboard();
        }
    }

    /** 渡せたメモリは OS のものになる。渡せなければ自分で放す。 */
    @Override
    public void set(String text) {
        if (!handles.openClipboard(owner)) return;
        OwnedResources mine = new OwnedResources();
        mine.own(handles::closeClipboard);
        try {
            handles.emptyClipboard();
            long h = Win32Ole.allocWideHGlobal(handles, text);
            if (h != 0L && !handles.setClipboardText(h)) mine.own(() -> handles.globalFree(h));
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
        mine.close();
    }
}
