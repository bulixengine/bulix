package com.nishiyu.enderframelib.bench;

import com.nishiyu.enderframelib.bench.TrialRecord.Names;
import com.nishiyu.enderframelib.bench.TrialRecord.Segment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 交互に測った本エンジンと Chrome の試行を組にして比べる（計画書 M6g-0）。
 *
 * <ul>
 *   <li>組（同じ場面・同じ反復の番号の core と chrome）ごとに、仕事の値（{@link TrialRecord.Work}）を照合する。文書の要約・寸法・倍率・書体・
 *       入力の種類と数・窓の長さ・スクロールの終わりの位置・終わりの状態が違えば、その組を比較から外す（強い食い違い）。見本の要素の矩形の
 *       1 px を超える差は印だけ付ける（弱い食い違い。書体の整形の差で起きうる）。</li>
 *   <li>比は両側で名前と定義（{@link Segment#kind}）が同じ区間だけで、組ごとに「本エンジン / Chrome」を取り、その中央値を示す
 *       （中央値どうしの比ではない）。片側に無い区間は、その側が書いた理由を添えて外す。</li>
 *   <li>寸法と倍率はページから見える値を場面の定義とも照合する（M6g-1。片側が倍率をページに渡さなければ外れる）。反映された入力の数の差が
 *       {@link DisplayCheck#REFLECT_SLACK} を超える組も外す。</li>
 *   <li>時間とは別の照合の走り（{@link CheckRecord}）で、両側の矩形と升の色を場面の許容で比べる（{@link DisplayCheck}）。違えばその場面の組を
 *       全て外し、照合の記録が片側でも無ければ「未判定」とする（M6g-1）。</li>
 *   <li>有効な組が 3 未満か、先手の入れ替えが無い場面は「未判定」とする。一覧にあるのに記録の無い場面は「未実行」に並べる。記録の版
 *       （{@link TrialRecord#SCHEMA}）が違う記録は数えない。</li>
 * </ul>
 */
public final class PairSummary {
    /** 判定に要る有効な組の数。 */
    public static final int MIN_PAIRS = 3;
    /** 見本の矩形の差の許容（CSS px）。 */
    static final float PROBE_TOLERANCE = 1f;
    /** スクロールの位置の差の許容（CSS px）。 */
    static final float SCROLL_TOLERANCE = 0.5f;

    /** 組の食い違い。{@code hard} なら組を比較から外す。 */
    public record Mismatch(String scenario, int rep, String field, String core, String chrome, boolean hard) { }

    /** 1 つの区間の組ごとの比。 */
    public record Ratio(String segment, String kind, int pairs, double median, double min, double max, double medianP95) { }

    /** 1 つの場面の結果。{@code display} は表示の照合（照合の記録が片側でも無ければ null）。 */
    public record Row(String scenario, int validPairs, boolean bothOrders, String verdict, Map<String, Ratio> ratios,
                      Map<String, String> excluded, List<Mismatch> mismatches, List<TrialRecord> core, List<TrialRecord> chrome,
                      DisplayCheck.Result display) {
        /** 比較できるか（有効な組が {@link #MIN_PAIRS} 以上で、先手を入れ替え、表示の照合が通った）。 */
        public boolean comparable() {
            return validPairs >= MIN_PAIRS && bothOrders && display != null && display.same();
        }
    }

    /** 全体の結果。{@code staleRecords} は版の違う記録の数（数えない）。 */
    public record Result(List<Row> rows, Map<String, String> unexecuted, int staleRecords) {
        public Row row(String scenario) {
            for (Row r : rows) if (r.scenario().equals(scenario)) return r;
            return null;
        }
    }

    private PairSummary() { }

    /**
     * 記録を場面ごとに組にして比べる。
     *
     * @param checks  表示の照合の記録（場面ごとに core と chrome。場面の定義が無いと比べられない）
     * @param catalog 場面の一覧（記録の無い場面を「未実行」に並べ、入力の数・寸法・倍率・照合の許容を定義と照合する）。null なら記録にある場面だけで、
     *                照合の許容は {@link BenchScenarios} の同じ名前の場面から引く
     */
    public static Result summarize(List<TrialRecord> records, List<CheckRecord> checks, Collection<BenchScenario> catalog) {
        Map<String, Map<Integer, TrialRecord[]>> byScenario = new TreeMap<>();
        int stale = 0;
        for (TrialRecord r : records) {
            if (r.schema != TrialRecord.SCHEMA) {
                stale++;
                continue;
            }
            TrialRecord[] pair = byScenario.computeIfAbsent(r.scenario, k -> new TreeMap<>()).computeIfAbsent(r.rep, k -> new TrialRecord[2]);
            pair["core".equals(r.side) ? 0 : 1] = r;
        }
        Map<String, CheckRecord[]> checkBy = new TreeMap<>();
        for (CheckRecord c : checks) {
            if (c.schema != TrialRecord.SCHEMA) {
                stale++;
                continue;
            }
            checkBy.computeIfAbsent(c.scenario, k -> new CheckRecord[2])["core".equals(c.side) ? 0 : 1] = c;
        }
        Map<String, BenchScenario> defs = new LinkedHashMap<>();
        if (catalog != null) for (BenchScenario s : catalog) defs.put(s.id(), s);
        List<Row> rows = new ArrayList<>();
        Map<String, String> unexecuted = new LinkedHashMap<>();
        for (BenchScenario s : defs.values()) if (!byScenario.containsKey(s.id()) && !checkBy.containsKey(s.id())) unexecuted.put(s.id(), "記録なし");
        for (String id : checkBy.keySet()) byScenario.computeIfAbsent(id, k -> new TreeMap<>()); // 照合だけの場面も表示の照合の表に並べる
        for (var e : byScenario.entrySet()) {
            BenchScenario def = defs.get(e.getKey());
            CheckRecord[] cp = checkBy.get(e.getKey());
            BenchScenario checkDef = def != null ? def : known(e.getKey());
            DisplayCheck.Result display = cp == null || cp[0] == null || cp[1] == null || checkDef == null ? null : DisplayCheck.compare(cp[0], cp[1], checkDef);
            Row row = row(e.getKey(), e.getValue(), def, display);
            rows.add(row);
            if (row.core().isEmpty() || row.chrome().isEmpty()) {
                unexecuted.put(e.getKey(), row.core().isEmpty() && row.chrome().isEmpty() ? "時間の試行の記録なし（照合だけ）"
                        : row.core().isEmpty() ? "本エンジンの記録なし" : "Chrome の記録なし");
            }
        }
        return new Result(rows, unexecuted, stale);
    }

    private static BenchScenario known(String id) {
        for (BenchScenario s : BenchScenarios.all()) if (s.id().equals(id)) return s;
        return null;
    }

    private static Row row(String scenario, Map<Integer, TrialRecord[]> reps, BenchScenario def, DisplayCheck.Result display) {
        List<Mismatch> mismatches = new ArrayList<>();
        List<TrialRecord[]> valid = new ArrayList<>();
        List<TrialRecord> core = new ArrayList<>(), chrome = new ArrayList<>();
        boolean coreFirst = false, chromeFirst = false;
        for (var e : reps.entrySet()) {
            TrialRecord c = e.getValue()[0], h = e.getValue()[1];
            if (c != null) core.add(c);
            if (h != null) chrome.add(h);
            if (c == null || h == null) continue;
            List<Mismatch> m = compareWork(scenario, e.getKey(), c, h, def);
            mismatches.addAll(m);
            if (m.stream().anyMatch(Mismatch::hard)) continue;
            valid.add(e.getValue());
            if (c.order == 0) coreFirst = true;
            else chromeFirst = true;
        }
        Map<String, Ratio> ratios = new LinkedHashMap<>();
        Map<String, String> excluded = new LinkedHashMap<>();
        if (!valid.isEmpty()) {
            List<String> names = new ArrayList<>(valid.get(0)[0].segments.keySet());
            for (String n : valid.get(0)[1].segments.keySet()) if (!names.contains(n)) names.add(n);
            for (String n : valid.get(0)[0].missing.keySet()) if (!names.contains(n)) names.add(n);
            for (String n : valid.get(0)[1].missing.keySet()) if (!names.contains(n)) names.add(n);
            for (String name : names) {
                String why = exclusion(name, valid);
                if (why != null) excluded.put(name, why);
                else ratios.put(name, ratio(name, valid));
            }
        }
        boolean both = coreFirst && chromeFirst;
        String verdict = display != null && !display.same() ? "外した（表示が違う）"
                : valid.size() < MIN_PAIRS ? "未判定（有効な組 " + valid.size() + " < " + MIN_PAIRS + "）"
                : !both ? "未判定（先手の入れ替えが無い）"
                : display == null ? "未判定（表示の照合が無い）" : "比較可";
        if (display != null) mismatches.addAll(display.mismatches());
        return new Row(scenario, valid.size(), both, verdict, ratios, excluded, mismatches, core, chrome, display);
    }

    /** 区間 {@code name} を比べない理由（比べられれば null）。 */
    private static String exclusion(String name, List<TrialRecord[]> pairs) {
        for (TrialRecord[] p : pairs) {
            for (int side = 0; side < 2; side++) {
                TrialRecord r = p[side];
                Segment s = r.segments.get(name);
                if (s == null || s.n == 0) {
                    String why = r.missing.get(name);
                    return r.side + ": " + (why != null ? why : "区間が無い");
                }
            }
            Segment a = p[0].segments.get(name), b = p[1].segments.get(name);
            if (!a.kind.equals(b.kind)) return "区間の定義が違う（core " + a.kind + " / chrome " + b.kind + "）";
            // 割る側の代表値が 0（時計の刻みより短い）なら比は無限になる。測れていないので比べない（M6g-1。隔離しない頁の 100 µs 刻み）
            if (central(b) == 0 && central(a) != 0) return p[1].side + ": 代表値が 0（時計の刻みより短い）";
        }
        return null;
    }

    private static Ratio ratio(String name, List<TrialRecord[]> pairs) {
        double[] r50 = new double[pairs.size()], r95 = new double[pairs.size()];
        int n95 = 0;
        for (int i = 0; i < pairs.size(); i++) {
            Segment a = pairs.get(i)[0].segments.get(name), b = pairs.get(i)[1].segments.get(name);
            r50[i] = central(a) / central(b);
            if (!Double.isNaN(a.p95) && !Double.isNaN(b.p95)) r95[n95++] = a.p95 / b.p95;
        }
        double[] sorted = r50.clone();
        Arrays.sort(sorted);
        return new Ratio(name, pairs.get(0)[0].segments.get(name).kind, pairs.size(), median(r50, r50.length), sorted[0],
                sorted[sorted.length - 1], n95 == 0 ? Double.NaN : median(r95, n95));
    }

    /** 区間の代表値（p50。平均だけの区間は平均）。 */
    static double central(Segment s) {
        return Double.isNaN(s.p50) ? s.mean : s.p50;
    }

    /** 中央値（偶数個は真ん中の 2 つの平均）。 */
    static double median(double[] v, int n) {
        if (n == 0) return Double.NaN;
        double[] s = Arrays.copyOf(v, n);
        Arrays.sort(s);
        return (n & 1) == 1 ? s[n / 2] : (s[n / 2 - 1] + s[n / 2]) / 2;
    }

    /** 組の仕事の値を照合する。 */
    static List<Mismatch> compareWork(String scenario, int rep, TrialRecord core, TrialRecord chrome, BenchScenario def) {
        List<Mismatch> out = new ArrayList<>();
        TrialRecord.Work a = core.work, b = chrome.work;
        hard(out, scenario, rep, "docHash", a.docHash, b.docHash);
        hard(out, scenario, rep, "viewport", a.width + "x" + a.height, b.width + "x" + b.height);
        hard(out, scenario, rep, "dpr", fmt(a.dpr), fmt(b.dpr));
        hard(out, scenario, rep, "font", a.font, b.font);
        hard(out, scenario, rep, "input", a.input, b.input);
        hard(out, scenario, rep, "backend", a.backend, "soft".equals(b.backend) ? "cpu" : "gpu".equals(b.backend) ? "gl" : b.backend);
        hard(out, scenario, rep, "frames", String.valueOf(a.frames), String.valueOf(b.frames));
        hard(out, scenario, rep, "inputs", String.valueOf(a.inputs), String.valueOf(b.inputs));
        if (def != null) {
            // ページから見える寸法と倍率が場面の定義どおりか（片側だけが倍率を落としても、両側が同じ誤りでも外す）
            String view = def.viewWidthAfter(def.input() == BenchScenario.Input.OPEN ? 0 : def.frames()) + "x" + def.height() + "@" + fmt(def.dpr());
            hard(out, scenario, rep, "view(定義)/core", view, a.width + "x" + a.height + "@" + fmt(a.dpr));
            hard(out, scenario, rep, "view(定義)/chrome", view, b.width + "x" + b.height + "@" + fmt(b.dpr));
        }
        if (def != null && def.input() != BenchScenario.Input.OPEN) {
            hard(out, scenario, rep, "inputs(期待値)", String.valueOf(def.expectedInputs()), String.valueOf(a.inputs));
        }
        if ((a.reflected >= 0 || b.reflected >= 0) && Math.abs(a.reflected - b.reflected) > DisplayCheck.REFLECT_SLACK) {
            out.add(new Mismatch(scenario, rep, "reflected", String.valueOf(a.reflected), String.valueOf(b.reflected), true));
        }
        if (!Float.isNaN(a.scrollFinal) || !Float.isNaN(b.scrollFinal)) {
            if (!(Math.abs(a.scrollFinal - b.scrollFinal) <= SCROLL_TOLERANCE)) {
                out.add(new Mismatch(scenario, rep, "scrollFinal", fmt(a.scrollFinal), fmt(b.scrollFinal), true));
            }
            boolean direct = "SCROLL".equals(a.input) || "QUERY".equals(a.input);
            if (!(Math.abs(a.scrollTravel - b.scrollTravel) <= SCROLL_TOLERANCE)) {
                // 直接のスクロールは窓の中の動きも同じはず。減速は曲線が両エンジンで違うので、窓の中の量は印だけ
                out.add(new Mismatch(scenario, rep, "scrollTravel", fmt(a.scrollTravel), fmt(b.scrollTravel), direct));
            }
        }
        hard(out, scenario, rep, "endState", a.endState, b.endState);
        if (a.probe.length == 4 && b.probe.length == 4) {
            for (int i = 0; i < 4; i++) {
                if (Math.abs(a.probe[i] - b.probe[i]) > PROBE_TOLERANCE) {
                    out.add(new Mismatch(scenario, rep, "probe", Arrays.toString(a.probe), Arrays.toString(b.probe), false));
                    break;
                }
            }
        } else if (a.probe.length != b.probe.length) {
            out.add(new Mismatch(scenario, rep, "probe", Arrays.toString(a.probe), Arrays.toString(b.probe), false));
        }
        return out;
    }

    private static void hard(List<Mismatch> out, String scenario, int rep, String field, String a, String b) {
        if (!Objects.equals(a, b)) out.add(new Mismatch(scenario, rep, field, a, b, true));
    }

    private static String fmt(float v) {
        return Float.isNaN(v) ? "NaN" : v == (long) v ? String.valueOf((long) v) : String.valueOf(v);
    }

    // ---- Markdown ----

    /** 表にする。 */
    public static String markdown(Result res) {
        StringBuilder sb = new StringBuilder();
        sb.append("## 本エンジン / Chrome（組ごとの比の中央値。p50 の比〈cpu は平均の比〉、括弧は組の最小〜最大）\n\n");
        sb.append("比は両側で定義が同じ区間だけ。toSubmit は Chrome が描く期限まで待つので比べず、各側の分布を下の表に出す。\n\n");
        if (res.staleRecords() > 0) sb.append("版の違う記録 ").append(res.staleRecords()).append(" 件は数えなかった（記録の版 ").append(TrialRecord.SCHEMA).append("）。\n\n");
        sb.append("| 場面 | 判定 | 有効な組 | cpu | styleLayout | styleLayout p95 | draw | draw p95 | query |\n| :-- | :-- | --: | --: | --: | --: | --: | --: | --: |\n");
        for (Row r : res.rows()) {
            sb.append("| ").append(r.scenario()).append(" | ").append(r.verdict()).append(" | ").append(r.validPairs()).append(" | ")
              .append(cell(r, Names.CPU)).append(" | ").append(cell(r, Names.STYLE_LAYOUT)).append(" | ").append(p95(r, Names.STYLE_LAYOUT)).append(" | ")
              .append(cell(r, Names.DRAW)).append(" | ").append(p95(r, Names.DRAW)).append(" | ").append(cell(r, Names.QUERY)).append(" |\n");
        }
        sb.append("\n## 表示の照合（時間とは別の走り。矩形の差の最大・升の色の差が閾値を超えた升の割合の最大・升の色の差の最大・照合の走りで反映された入力 core / chrome）\n\n")
          .append("| 場面 | 照合 | 矩形 px | 升の割合 | 升の差 | 反映 core / chrome |\n| :-- | :-- | --: | --: | --: | --: |\n");
        for (Row r : res.rows()) {
            DisplayCheck.Result d = r.display();
            if (d == null) {
                sb.append("| ").append(r.scenario()).append(" | 記録なし | — | — | — | — |\n");
                continue;
            }
            sb.append("| ").append(r.scenario()).append(" | ").append(d.same() ? "同じ" : "違う").append(" | ")
              .append(Float.isInfinite(d.rectPx()) ? "—" : String.format(Locale.ROOT, "%.2f", d.rectPx())).append(" | ")
              .append(String.format(Locale.ROOT, "%.1f%%", d.cellShare() * 100)).append(" | ").append(d.cellWorst()).append(" | ")
              .append(d.reflected()[0]).append(" / ").append(d.reflected()[1]).append(" |\n");
        }
        sb.append("\n## コールド（プロセスで最初に開いた 1 回）と定常の開く\n\n| 場面 | 判定 | coldOpen 比 | open 比 | core coldOpen ms | chrome coldOpen ms |\n| :-- | :-- | --: | --: | --: | --: |\n");
        for (Row r : res.rows()) {
            if (!r.ratios().containsKey(Names.COLD_OPEN) && !r.excluded().containsKey(Names.COLD_OPEN)) continue;
            sb.append("| ").append(r.scenario()).append(" | ").append(r.verdict()).append(" | ").append(cell(r, Names.COLD_OPEN)).append(" | ")
              .append(cell(r, Names.OPEN)).append(" | ").append(ms(medianOf(r.core(), Names.COLD_OPEN))).append(" | ")
              .append(ms(medianOf(r.chrome(), Names.COLD_OPEN))).append(" |\n");
        }
        sb.append("\n## 入力 1 つあたりの和（両側の描いたフレームの数が違う場面。組ごとの「平均 × 回数 ÷ 入力の数」の比の中央値）\n\n")
          .append("1 フレームの比は、片側だけが動かないフレームを多く描く（Chrome のホイールは届いた 2 フレーム後に 1 度だけ動かし、残りのフレームは動かさない）と、")
          .append("違う仕事のフレームを比べる。同じ入力の列に掛かった時間の和で比べる（M9-2K ①）。\n\n")
          .append("| 場面 | 描いたフレーム core / chrome | cpu | draw |\n| :-- | --: | --: | --: |\n");
        for (Row r : res.rows()) {
            if (!r.comparable() || intMedian(r.core(), t -> t.work.updated).equals(intMedian(r.chrome(), t -> t.work.updated))) continue;
            sb.append("| ").append(r.scenario()).append(" | ").append(intMedian(r.core(), t -> t.work.updated)).append(" / ")
              .append(intMedian(r.chrome(), t -> t.work.updated)).append(" | ").append(perInput(r, Names.CPU)).append(" | ")
              .append(perInput(r, Names.DRAW)).append(" |\n");
        }
        sb.append("\n## 仕事の量（描いたフレームあたりの中央値の、反復の中央値。M8-14）\n\n")
          .append("解き直した数は本エンジンが節（要素と文字の節）、Chrome が UpdateLayoutTree の elementCount。組み直した数は本エンジンが整形の記憶が外れて")
          .append("組んだ箱、Chrome が Layout の dirtyObjects（組み直しの印が付いた LayoutObject。印の無い子を制約の変化で組み直した分は数えない）。")
          .append("解き直した数は同じ物差しで照らせる。組み直した数は Chrome の方が狭い数え方なので、印の始まりが同じかだけを見る（比は取らない）。\n\n")
          .append("| 場面 | 解き直した core / chrome | 組み直した core / chrome |\n| :-- | --: | --: |\n");
        for (Row r : res.rows()) {
            if (r.core().isEmpty() || r.chrome().isEmpty() || Double.isNaN(dblMedian(r.core(), t -> t.work.styleNodes))) continue;
            sb.append("| ").append(r.scenario()).append(" | ").append(count(r.core(), t -> t.work.styleNodes)).append(" / ")
              .append(count(r.chrome(), t -> t.work.styleNodes)).append(" | ").append(count(r.core(), t -> t.work.layoutBoxes)).append(" / ")
              .append(count(r.chrome(), t -> t.work.layoutBoxes)).append(" |\n");
        }
        sb.append("\n## 各試行の分布（反復の中央値。toSubmit の ms。Chrome は描く期限までの待ちを含む。入力から提示は Chrome だけ）\n\n")
          .append("| 場面 | 側 | p50 | p95 | p99 | 最大 | 入力→提示 p50・p99 | 送出 / 省略 | 落ち | GC 回数・最長 ms | 確保 KB/フレーム（呼び出し・全） |\n")
          .append("| :-- | :-- | --: | --: | --: | --: | --: | --: | --: | --: | --: |\n");
        for (Row r : res.rows()) {
            for (List<TrialRecord> side : List.of(r.core(), r.chrome())) {
                if (side.isEmpty()) continue;
                sb.append("| ").append(r.scenario()).append(" | ").append(side.get(0).side).append(" | ")
                  .append(ms(stat(side, Names.TO_SUBMIT, 50))).append(" | ").append(ms(stat(side, Names.TO_SUBMIT, 95))).append(" | ")
                  .append(ms(stat(side, Names.TO_SUBMIT, 99))).append(" | ").append(ms(stat(side, Names.TO_SUBMIT, 100))).append(" | ")
                  .append(ms(stat(side, Names.INPUT_TO_PRESENT, 50))).append("・").append(ms(stat(side, Names.INPUT_TO_PRESENT, 99))).append(" | ")
                  .append(intMedian(side, t -> t.work.updated)).append(" / ").append(intMedian(side, t -> t.work.skipped)).append(" | ")
                  .append(intMedian(side, t -> t.missed)).append(" | ")
                  .append(intMedian(side, t -> t.gc.count)).append("・").append(ms(dblMedian(side, t -> t.gc.maxMs))).append(" | ")
                  .append(side.get(0).alloc == null ? "—" : String.format(Locale.ROOT, "%.1f・%.1f", dblMedian(side, t -> t.alloc.callerBytesPerFrame / 1024.0),
                          dblMedian(side, t -> t.alloc.allThreadsBytesPerFrame / 1024.0))).append(" |\n");
            }
        }
        sb.append("\n## 比べなかった区間\n\n");
        for (Row r : res.rows()) {
            for (var e : r.excluded().entrySet()) sb.append("- ").append(r.scenario()).append(" の ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        sb.append("\n## 仕事の食い違い（強: 組を外した / 弱: 印だけ）\n\n");
        for (Row r : res.rows()) {
            for (Mismatch m : r.mismatches()) {
                sb.append("- ").append(m.hard() ? "強" : "弱").append(" ").append(m.scenario()).append(" rep ").append(m.rep()).append(" ")
                  .append(m.field()).append(": core ").append(m.core()).append(" / chrome ").append(m.chrome()).append('\n');
            }
        }
        sb.append("\n## 未実行\n\n");
        for (var e : res.unexecuted().entrySet()) sb.append("- ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        return sb.toString();
    }

    /** 区間 {@code name} の入力 1 つあたりの和（平均 × 回数 ÷ 入力の数）の、同じ反復の組ごとの比の中央値と最小〜最大。 */
    private static String perInput(Row r, String name) {
        double[] v = new double[r.core().size()];
        int n = 0;
        for (TrialRecord c : r.core()) {
            for (TrialRecord h : r.chrome()) {
                if (h.rep != c.rep) continue;
                Segment a = c.segments.get(name), b = h.segments.get(name);
                if (a == null || b == null || c.work.inputs <= 0 || h.work.inputs <= 0) continue;
                double x = a.mean * a.n / c.work.inputs, y = b.mean * b.n / h.work.inputs;
                if (y > 0 && !Double.isNaN(x / y)) v[n++] = x / y;
            }
        }
        if (n == 0) return "—";
        double[] sorted = Arrays.copyOf(v, n);
        Arrays.sort(sorted);
        return String.format(Locale.ROOT, "%.2f（%.2f〜%.2f）", median(v, n), sorted[0], sorted[n - 1]);
    }

    private static String cell(Row r, String name) {
        Ratio q = r.ratios().get(name);
        if (q == null) return r.excluded().containsKey(name) ? "外した" : "—";
        return String.format(Locale.ROOT, "%.2f（%.2f〜%.2f）", q.median(), q.min(), q.max());
    }

    private static String p95(Row r, String name) {
        Ratio q = r.ratios().get(name);
        return q == null || Double.isNaN(q.medianP95()) ? "—" : String.format(Locale.ROOT, "%.2f", q.medianP95());
    }

    private static double medianOf(List<TrialRecord> side, String name) {
        return dblMedian(side, t -> t.segments.containsKey(name) ? central(t.segments.get(name)) : Double.NaN);
    }

    private static double stat(List<TrialRecord> side, String name, int pct) {
        return dblMedian(side, t -> {
            Segment s = t.segments.get(name);
            if (s == null) return Double.NaN;
            return switch (pct) {
                case 50 -> s.p50;
                case 95 -> s.p95;
                case 99 -> s.p99;
                default -> s.max;
            };
        });
    }

    private static double dblMedian(List<TrialRecord> side, java.util.function.ToDoubleFunction<TrialRecord> f) {
        double[] v = new double[side.size()];
        int n = 0;
        for (TrialRecord t : side) {
            double x = f.applyAsDouble(t);
            if (!Double.isNaN(x)) v[n++] = x;
        }
        return median(v, n);
    }

    private static String intMedian(List<TrialRecord> side, java.util.function.ToIntFunction<TrialRecord> f) {
        double m = dblMedian(side, t -> f.applyAsInt(t));
        return Double.isNaN(m) ? "—" : m == (long) m ? String.valueOf((long) m) : String.format(Locale.ROOT, "%.1f", m);
    }

    private static String count(List<TrialRecord> side, java.util.function.ToDoubleFunction<TrialRecord> f) {
        double m = dblMedian(side, f);
        return Double.isNaN(m) ? "—" : m == (long) m ? String.valueOf((long) m) : String.format(Locale.ROOT, "%.1f", m);
    }

    private static String ms(double v) {
        return Double.isNaN(v) ? "—" : String.format(Locale.ROOT, v < 1 ? "%.3f" : "%.2f", v);
    }
}
