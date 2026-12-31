/**
 * エンジンの実装。HTML と CSS の文字列を受け取り、画素か GPU の命令にする。フォルダーは下の層から順に番号を付けてあり、上の層だけが下の層を使う。
 *
 * <p><b>入口</b>: {@link BuiltInEnginePlatform}。<b>次に読む</b>: {@code l1_base}・{@code l2_document}・{@code l3_layout}・{@code l4_paint}・{@code l5_host}。</p>
 */
package io.github.bulixengine.core;
