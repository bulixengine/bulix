package io.github.bulixengine.core.media;

/** {@code <img>} が選んだ候補 1 つの要求と、その結果の読み口（M6f-13）。 */
public record ImageRequest(ImageChoice choice, ImageAnswer answer) { }
