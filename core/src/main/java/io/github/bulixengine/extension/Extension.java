package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/**
 * 標準の HTML/CSS の外側の機能（ホストの独自要素・要素の振る舞い・既定のスタイル・ホストの値）をビューへ持ち込む拡張（計画書
 * PUBLIC_API_DESIGN の M6f-5）。拡張は明示して登録したビューにだけ効く: {@code View.Builder#extension} でビューに渡すか、
 * {@code BulixEngine.Builder#extension} でエンジンの既定（ファクトリ）にする。クラスパスにあるだけでは有効にならない。
 *
 * <pre>{@code
 * public final class GameExtension implements Extension {
 *     @Override public void install(ExtensionContext ctx) {
 *         ctx.styles().addUserSheet("game-avatar { width: 32px; height: 32px }");
 *         ctx.behaviors().register("data-countdown", Countdown::new);
 *         ctx.elements().define("game-avatar").image((attrs, src) -> "avatar:" + attrs.getOrDefault("user", "")).register();
 *         ctx.services().provide(Game.class, game);
 *     }
 * }
 * }</pre>
 *
 * <p><b>時点</b>: ビューを作るとき（最初の文書の解析より前）に、エンジンの既定 → ビューで足した拡張の順で、1 つのビューにつき 1 回だけ
 * {@link #install} を呼ぶ。登録はそこで確定し、後から変えられない。タグ・属性・サービスの型が他の拡張やエンジンの標準の名前と重なれば、
 * 両方の提供元を示す {@link IllegalStateException} でビューの組み立てを失敗させ、半端な登録を残さない。</p>
 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface Extension {

    /** このビューへ要素・振る舞い・スタイル・サービスを登録する（{@code ctx} は呼び出しの間だけ使える）。 */
    void install(ExtensionContext ctx);
}
