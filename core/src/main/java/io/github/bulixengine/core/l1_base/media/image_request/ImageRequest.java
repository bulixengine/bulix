package io.github.bulixengine.core.l1_base.media.image_request;

/** {@code <img>} が選んだ候補 1 つの要求と、その結果の読み口（BX-397）。 */
public record ImageRequest(ImageChoice choice, ImageAnswer answer) { }
