/**
 * 単体のアプリの窓。OS の窓と描画先を開いて、画面を動かす。
 *
 * <p>窓は中身を待たずに開き、ビュー（{@link WindowContent}）と GPU の描画器は別のスレッドで用意して（{@link Preparation}）、窓のスレッドが受け取る。</p>
 *
 * <p><b>入口</b>: {@link WindowApp}・{@link ViewWindow}・{@link WindowRenderer}。<b>次に読む</b>: {@code l5_host.view_surface}。</p>
 */
package io.github.bulixengine.core.l5_host.native_window;
