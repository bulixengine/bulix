/**
 * 頁のイベントの処理が、途中で文書を変えても壊れないこと。処理と変更の組み合わせを総当たりで見る。
 *
 * <p><b>入口</b>: {@link HandlerMatrix}・{@link HandlerChangeMatrixTest}・{@link HandlerReentranceTest}。<b>次に読む</b>: {@code whole_page.user_input}。</p>
 */
package io.github.bulixengine.whole_page.handler_interference;
