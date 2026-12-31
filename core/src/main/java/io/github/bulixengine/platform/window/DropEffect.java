package io.github.bulixengine.platform.window;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * ドラッグ＆ドロップの結果または要求する効果（HTML §6.11。BX-361G）。
 */
@ApiStatus.AvailableSince("2.0")
public enum DropEffect {
    NONE("none"),
    COPY("copy"),
    MOVE("move"),
    LINK("link");

    private final String domName;

    DropEffect(String domName) {
        this.domName = domName;
    }

    /** DOM の {@code DataTransfer#dropEffect} の文字列。 */
    public String domName() {
        return domName;
    }

    /** DOM の {@code dropEffect} 文字列から変換する（未知または {@code null} は {@link #NONE}）。 */
    public static DropEffect fromDomName(@Nullable String name) {
        if (name == null) return NONE;
        return switch (name) {
            case "copy" -> COPY;
            case "move" -> MOVE;
            case "link" -> LINK;
            default -> NONE;
        };
    }
}
