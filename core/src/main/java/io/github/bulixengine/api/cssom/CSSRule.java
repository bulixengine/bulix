package io.github.bulixengine.api.cssom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** 規則 1 つ（CSSOM §6.4.2 CSSRule）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CSSRule {

    short STYLE_RULE = 1;
    short IMPORT_RULE = 3;
    short MEDIA_RULE = 4;
    short FONT_FACE_RULE = 5;
    short PAGE_RULE = 6;
    short KEYFRAMES_RULE = 7;
    short KEYFRAME_RULE = 8;
    short NAMESPACE_RULE = 10;
    short SUPPORTS_RULE = 12;

    /** 規則の直列化（{@code cssText}）。 */
    String getCssText();

    /** 規則を持つシート（{@code parentStyleSheet}）。シートから外した規則は null。 */
    @Nullable
    CSSStyleSheet getParentStyleSheet();

    /** 規則の種類（{@code type}。上の定数。定数の無い規則は 0）。 */
    short getType();
}
