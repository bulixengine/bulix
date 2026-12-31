package io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts;

/** 塊の鍵の型か（鍵の表の番人 {@code KeyInputsTest} が、名前に依らずに集めるため）。 */
public final class ChunkKeys {
    private ChunkKeys() {
    }

    public static boolean is(Class<?> t) {
        return ChunkInput.class.isAssignableFrom(t);
    }
}
