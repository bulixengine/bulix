package io.github.bulixengine.host;

import java.net.IDN;
import java.util.Locale;
import org.jetbrains.annotations.ApiStatus;

/**
 * ホストが決める通信の規則（{@link HttpFetcher#create} に渡す。PUBLIC_API_DESIGN の M6f-7G-4）。取得のたびに読むので、実行中に設定が変わって
 * よい（MOD は設定画面の値を読む実装を渡す）。転送（リダイレクト）の先も 1 段ごとに同じ規則で確かめ直す。
 */
@ApiStatus.AvailableSince("2.0")
public interface NetworkPolicy {

    /** false なら外部の取得を全て断る。 */
    boolean allowExternal();

    /** true ならループバック・LAN・リンクローカルなど公開でないアドレスへ解決される宛先を断る（DNS の引き直しで抜けられないよう、確かめたアドレスへ直に繋ぐ）。 */
    boolean blockPrivate();

    /** 通常の取得で許すホストか（{@code host} は小文字にし IDN を ASCII に直した名前）。 */
    boolean isHostAllowed(String host);

    /** 外部を許し、公開でないアドレスを断り、ホストは問わない（単体の利用の既定）。 */
    static NetworkPolicy publicOnly() {
        return fixed(true);
    }

    /** 外部を許し、公開でないアドレスも許す（試験・信頼できる環境）。 */
    static NetworkPolicy permissive() {
        return fixed(false);
    }

    /**
     * ドメインの規則（{@code example.com}・{@code *.example.com}・{@code .example.com}）に {@code host} が一致するか。サブドメインも一致する。
     * 規則の大文字・末尾のドット・IDN は直して比べ、空の規則は何にも一致しない。
     */
    static boolean matchesDomain(String rule, String host) {
        if (rule == null || host == null) return false;
        String r = rule.trim().toLowerCase(Locale.ROOT);
        while (r.startsWith("*.")) r = r.substring(2);
        while (r.startsWith(".")) r = r.substring(1);
        while (r.endsWith(".")) r = r.substring(0, r.length() - 1);
        if (r.isEmpty()) return false;
        if (!r.chars().allMatch(c -> c < 0x80)) {
            try {
                r = IDN.toASCII(r, IDN.ALLOW_UNASSIGNED).toLowerCase(Locale.ROOT);
            } catch (IllegalArgumentException e) {
                return false;
            }
        }
        return host.equals(r) || host.endsWith("." + r);
    }

    private static NetworkPolicy fixed(boolean blockPrivate) {
        return new NetworkPolicy() {
            @Override public boolean allowExternal() { return true; }
            @Override public boolean blockPrivate() { return blockPrivate; }
            @Override public boolean isHostAllowed(String host) { return true; }
        };
    }
}
