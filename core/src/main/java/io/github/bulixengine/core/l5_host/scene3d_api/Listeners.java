package io.github.bulixengine.core.l5_host.scene3d_api;

import io.github.bulixengine.extension.scene3d.Object3DListener;

/** 1 つの物（か場面）のイベントの受け手の列（足した順）。変えるときは列ごと差し替えるので、配っている途中の増減は次のイベントから効く。 */
final class Listeners {
    record Entry(String type, Object3DListener listener) {
    }

    Entry[] entries = {};

    /** 足したか（同じ種類の同じ受け手がもうあれば偽）。 */
    boolean add(String type, Object3DListener listener) {
        if (indexOf(type, listener) >= 0) return false;
        Entry[] next = java.util.Arrays.copyOf(entries, entries.length + 1);
        next[entries.length] = new Entry(type, listener);
        entries = next;
        return true;
    }

    boolean remove(String type, Object3DListener listener) {
        int at = indexOf(type, listener);
        if (at < 0) return false;
        Entry[] next = new Entry[entries.length - 1];
        System.arraycopy(entries, 0, next, 0, at);
        System.arraycopy(entries, at + 1, next, at, next.length - at);
        entries = next;
        return true;
    }

    private int indexOf(String type, Object3DListener listener) {
        for (int i = 0; i < entries.length; i++) if (entries[i].listener == listener && entries[i].type.equals(type)) return i;
        return -1;
    }
}
