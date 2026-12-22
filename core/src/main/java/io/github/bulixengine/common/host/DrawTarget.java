package io.github.bulixengine.common.host;

import io.github.bulixengine.core.paint.ExcludedNodes;
import io.github.bulixengine.core.paint.RenderFrame;

/**
 * 1 つの描画先が前に描いたもの（描画のスレッドだけが読み書きする。M6f-7B）: フレームの値（確定したフレームが同じ実体で、その補間も止まって
 * いれば描かない）・描いた時刻・除いた要素（変われば同じフレームでも描き直す）・見た描き直しの求めの回数。
 */
final class DrawTarget {
    RenderFrame frame;
    double at;
    ExcludedNodes exclude;
    long redraws;
    long fonts;
}
