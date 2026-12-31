package io.github.bulixengine.desktop.wayland.wire_protocol;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Wayland の要求か出来事 1 つ（計画書 §3.8 BX-258。{@code struct wl_message} の中身）: 名前・署名（{@code wayland-scanner} と同じ形）・
 * 引数ごとの interface の名前（署名の型の字の順。物でなければ {@code null}）・壊す要求か。生成物 {@link WlProtocol} が作る。
 */
public record WlMessage(String name, String signature, List<String> types, boolean destructor) {

    public WlMessage {
        if (types.size() != argCount(signature)) {
            throw new IllegalArgumentException(name + " の引数の interface の数が署名 " + signature + " と合わない: " + types);
        }
    }

    /** この要求・出来事が加わった版（署名の頭の数。無ければ 1）。 */
    int since() {
        int i = 0;
        while (i < signature.length() && Character.isDigit(signature.charAt(i))) i++;
        return i == 0 ? 1 : Integer.parseInt(signature.substring(0, i));
    }

    /** 引数の数（{@code union wl_argument} の数）。 */
    int argCount() {
        return argCount(signature);
    }

    /** {@code k} 番目の引数の型の字（{@code i u f s o n a h}）。 */
    char argType(int k) {
        int n = 0;
        for (int i = 0; i < signature.length(); i++) {
            char c = signature.charAt(i);
            if (Character.isDigit(c) || c == '?') continue;
            if (n++ == k) return c;
        }
        throw new IndexOutOfBoundsException(name + " の引数 " + k);
    }

    private static int argCount(String signature) {
        int n = 0;
        for (int i = 0; i < signature.length(); i++) {
            char c = signature.charAt(i);
            if (!Character.isDigit(c) && c != '?') n++;
        }
        return n;
    }

    /** 名前・署名・引数の interface（空白区切り。無いものは {@code .}）・壊すか（{@code "d"}）の 4 つ組の並びから作る（生成物が使う）。 */
    static WlMessage[] list(String... quads) {
        if (quads.length % 4 != 0) throw new IllegalArgumentException("4 つ組でない: " + Arrays.toString(quads));
        List<WlMessage> out = new ArrayList<>();
        for (int i = 0; i < quads.length; i += 4) {
            List<String> types = new ArrayList<>();
            if (!quads[i + 2].isEmpty()) {
                for (String t : quads[i + 2].split(" ")) types.add(".".equals(t) ? null : t);
            }
            out.add(new WlMessage(quads[i], quads[i + 1], java.util.Collections.unmodifiableList(types), "d".equals(quads[i + 3])));
        }
        return out.toArray(WlMessage[]::new);
    }
}
