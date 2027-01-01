"""docs/COVERAGE.html の §1〜§4（HTML・CSS の対応状況・描画の素因数・部品への分け方）を作り直す。

実行（リポジトリ直下。先に .\\gradlew.bat :core:compileJava）:
    python scripts/documentation/gen-coverage.py            # 分母は build/coverage-data にあれば使い、無ければ取る
    python scripts/documentation/gen-coverage.py --refresh  # 分母（MDN・WHATWG）を取り直す

文書の <!-- coverage:begin --> と <!-- coverage:end --> の間だけを書き換える。§5（差異の台帳）と §6 は手で書く。
分類（部品・描画の式・相互作用の種類）は scripts/documentation/coverage/classify.py、材料集めは scripts/documentation/coverage/detect.py。
"""
import collections
import os
import re
import sys

sys.dont_write_bytecode = True  # scripts/documentation/coverage に __pycache__ を残さない
sys.path.insert(0, os.path.join(os.path.dirname(__file__), 'coverage'))
sys.path.insert(0, os.path.join(os.path.dirname(__file__), 'docs-site'))
from render import coverage_sections  # noqa: E402
import classify as C  # noqa: E402
import detect as D  # noqa: E402

DOC = os.path.join(D.ROOT, 'docs', 'COVERAGE.html')
BEGIN, END = '<!-- coverage:begin -->', '<!-- coverage:end -->'
PRESENT = {p[0] for p in C.PRIMES if p[4]}
STAGES = ['合成', '素', '積', '余り', '新部品']
WIDE = {'inherit', 'initial', 'unset', 'revert', 'revert-layer'}


def code(xs):
    return ' '.join(f'`{x}`' for x in xs)


def fac(primes):
    """部品の欄: 部品へ展開した列と、展開の前の記号（違うときだけ）。"""
    if not primes:
        return '—'
    ex = ' '.join(C.expand(primes))
    return ex if ex == primes else f'{ex}（{primes}）'


def restage(hand, primes):
    """手で付けた段のうち素・積は、部品へ展開した数から決め直す（合成・余り・新部品は手のまま）。"""
    return stage_of(primes) if hand in ('素', '積') else hand


def stage_of(primes, residue=False, composite=False):
    ps = C.expand(primes)
    if composite:
        return '合成'
    if residue:
        return '余り'
    if any(p not in PRESENT for p in ps):
        return '新部品'
    return '素' if len(ps) <= 1 else '積'


class Axis:
    """1 つの軸の数え上げ（状態と段）。"""

    def __init__(self, name, denominator_note):
        self.name, self.note = name, denominator_note
        self.status, self.stage = collections.Counter(), collections.Counter()

    def add(self, status, stage):
        self.status[status] += 1
        if stage:
            self.stage[stage] += 1

    def total(self):
        return sum(self.status.values())


AXES = []


def axis(name, note):
    a = Axis(name, note)
    AXES.append(a)
    return a


def table(header, rows):
    cols = header.count('|') - 1
    return '\n'.join([header, '|' + '---|' * cols] + rows) + '\n'


# ---------------------------------------------------------------- CSS プロパティ

def mdn_keywords(syntax, props, syntaxes, depth=0, seen=None):
    """MDN の構文からキーワード（型・関数の名前を除く素の識別子）を集める。色の名前の一覧は展開しない。"""
    seen = seen if seen is not None else set()
    if depth > 5 or not syntax:
        return set()
    out = set()
    for ref in re.findall(r"<'([a-z-]+)'>", syntax):
        if ref not in seen and ref in props:
            seen.add(ref)
            out |= mdn_keywords(props[ref].get('syntax', ''), props, syntaxes, depth + 1, seen)
    for ref in re.findall(r'<([a-z-]+)(?:\s*\[[^\]]*\])?>', syntax):
        if ref in seen or 'color' in ref or ref in ('generic-family', 'family-name', 'counter-style-name', 'url'):
            continue
        seen.add(ref)
        if ref in syntaxes:
            out |= mdn_keywords(syntaxes[ref].get('syntax', ''), props, syntaxes, depth + 1, seen)
    stripped = re.sub(r'<[^>]*>', ' ', syntax)
    stripped = re.sub(r'[a-zA-Z-]+\(', ' ', stripped)
    for w in re.findall(r'(?<![\w-])([a-z][a-z0-9-]*)(?![\w(-])', stripped):
        out.add(w)
    return out - WIDE


def css_properties(probed, unread_ok):
    P = D.standard('properties')
    allp = D.mdn('properties')
    syn = D.mdn('syntaxes')
    lines = []
    ax = axis('CSS プロパティ', 'MDN の標準（接頭辞なし）')
    longs = {k: v for k, v in probed.items() if not v['shorthand']}
    shorts = {k: v for k, v in probed.items() if v['shorthand']}
    missing = [k for k in longs if k not in C.PROPS]
    extra = [k for k in C.PROPS if k not in longs]
    if missing or extra:
        raise SystemExit(f'classify.PROPS と登録がずれている: 足りない {missing} / 余分 {extra}')

    def longhand_status(n):
        return '⏸ G3' if n in C.G3 else ('✖' if n in C.UNREAD else '✅')

    # 3.1 登録済みのロングハンド（種類ごと）
    by_kind = collections.defaultdict(list)
    for n in C.PROPS:
        by_kind[C.PROPS[n][0]].append(n)
    kind_counts = {}
    lines.append('### 3.1 登録済みのロングハンド（{} 件）\n'.format(len(longs)))
    lines.append('`PropertyRegistry` の全ロングハンド。**種類**は §2.10 の相互作用、**部品**は §2.5 の部品（括弧の中は §2.6 の記号）、**段**は §2.9、**描くときの単位**は §2.1 の素因数（式は §2.2）。'
                 '**無効化**は `PropertyRegistry.Invalidation`。状態: ✅ 効く／✖ 登録のみ（読み手が無い）／⏸ G3 一時的に無い（計画書 §3.2 の穴。今は無い）。\n')
    for kind, *_ in C.KINDS:
        names = by_kind.get(kind, [])
        if not names:
            continue
        ok = sum(1 for n in names if longhand_status(n) == '✅')
        kind_counts[kind] = (len(names), ok)
        lines.append(f'#### {kind}（{len(names)} 件、うち効くもの {ok} 件）\n')
        rows, prev = [], None
        for n in names:
            k, sub, primes, note = C.PROPS[n]
            st = longhand_status(n)
            stage = stage_of(primes, residue=n in C.PROP_RESIDUE)
            note = C.PROP_RESIDUE.get(n, note)
            key = (sub, primes, stage, longs[n]['invalidation'], st, note)
            if prev and prev[0] == key:
                prev[1].append(n)
            else:
                prev = (key, [n])
                rows.append(prev)
        lines.append(table('| プロパティ | 副 | 部品 | 描くときの単位 | 段 | 無効化 | 状態 | 備考 |', [
            f"| {code(ns)} | {sub or '—'} | {fac(primes)} | {C.draw_units(primes)} | {stage} | {inv} | {st} | {note or '—'} |"
            for (sub, primes, stage, inv, st, note), ns in rows]))

    # 3.2 ショートハンド・別名
    rows = []
    sh_ok = 0
    for n, v in shorts.items():
        lh = v['longhands']
        if all(x in C.G3 for x in lh):
            st = '⏸ G3'
        elif any(x in C.UNREAD for x in lh):
            st = '一部 ✖'
        elif any(x in C.G3 for x in lh):
            st = '一部 ⏸ G3'
        else:
            st = '✅'
            sh_ok += 1
        rows.append(f"| `{n}` | {', '.join('`' + x + '`' for x in lh)} | {st} |")
    lines.append(f'### 3.2 ショートハンド・別名（{len(shorts)} 件。段はすべて合成、種類はすべて糖）\n')
    lines.append(table('| ショートハンド・別名 | 展開先 | 状態 |', rows))

    # 分母（MDN の標準）での状態と段
    status_of, stage_rows = {}, {}
    for n in P:
        if n in longs:
            k, sub, primes, note = C.PROPS[n]
            st = longhand_status(n)
            stage = stage_of(primes, residue=n in C.PROP_RESIDUE)
        elif n in shorts:
            lh = shorts[n]['longhands']
            st = '✅' if not any(x in C.UNREAD or x in C.G3 for x in lh) else ('⏸ G3' if all(x in C.G3 for x in lh) else '部分')
            stage = '合成'
        else:
            group = (P[n].get('groups') or ['?'])[0]
            kind, primes, note = C.UNREG_OVERRIDE.get(n, C.UNREG_GROUP.get(group, ('?', '', '')))
            if n == 'all':
                st = '✅'
            elif n in SVG_PRESENTATION:
                st = '部分'
            else:
                st = '✖'
            stage = stage_of(primes, composite=kind == '糖')
        status_of[n], stage_rows[n] = st, stage
        ax.add('✅' if st == '✅' else ('部分' if st in ('部分',) else ('⏸' if st.startswith('⏸') else '✖')), stage)

    # 3.3 未登録の標準プロパティ（仕様の群ごと）
    unreg = [n for n in sorted(P) if n not in probed]
    groups = collections.OrderedDict()
    for n in sorted(unreg, key=lambda n: ((P[n].get('groups') or ['?'])[0], n)):
        groups.setdefault((P[n].get('groups') or ['?'])[0], []).append(n)
    lines.append(f'### 3.3 未登録の標準プロパティ（{len(unreg)} 件、仕様の群ごと）\n')
    lines.append('`PropertyRegistry` に無いもの（論理プロパティは BX-318A で登録した。`overflow-inline` などの残りの論理プロパティは'
                 '写さないので ✖）。SVG の提示属性は SVG の描画器の中でだけ効く（部分）。種類・部品・段は、足すときに通る道の見込み。\n')
    rows = []
    for g, names in sorted(groups.items(), key=lambda kv: -len(kv[1])):
        sub = collections.OrderedDict()
        for n in names:
            kind, primes, note = C.UNREG_OVERRIDE.get(n, C.UNREG_GROUP.get(g, ('?', '', '')))
            sub.setdefault((status_of[n], kind, primes, stage_rows[n], note), []).append(n)
        for (st, kind, primes, stage, note), ns in sub.items():
            rows.append(f"| {g} | {code(ns)} | {st} | {kind} | {fac(primes)} | {stage} | {note or '—'} |")
    lines.append(table('| 仕様の群 | プロパティ | 状態 | 種類 | 部品 | 段 | 備考 |', rows))

    # 3.4 キーワード値
    lines.append(keyword_values(probed, allp, syn))
    return '\n'.join(lines), kind_counts, sh_ok, len(shorts), status_of


SVG_PRESENTATION = {'fill', 'fill-opacity', 'fill-rule', 'stroke', 'stroke-width', 'stroke-opacity', 'stroke-linecap',
                    'stroke-linejoin', 'stroke-miterlimit', 'stroke-dasharray', 'stroke-dashoffset', 'stop-color',
                    'stop-opacity', 'text-anchor'}


def keyword_values(probed, allp, syn):
    ax = axis('CSS のキーワード値', '登録済みのプロパティの、MDN の構文に出るキーワード')
    rows = []
    total = ok = 0
    for n, v in probed.items():
        if v['shorthand'] or n not in allp:
            continue
        kws = sorted(mdn_keywords(allp[n].get('syntax', ''), allp, syn))
        if not kws:
            continue
        if v['keywords']:
            have = set(v['keywords'])
            how = '列挙型'
        else:
            have = {k for k in kws if D.string_hits(k, 'core/l2_document/css', 'core/l2_document/box_tree', 'core/l3_layout', 'core/l4_paint', 'core/l1_base/text', 'core/replaced')}
            how = '文字列（推定）'
        got = [k for k in kws if k in have]
        lack = [k for k in kws if k not in have]
        total += len(kws)
        ok += len(got)
        for k in kws:
            ax.add('✅' if k in have else '✖', None)
        lack_s = code(lack[:14]) + (f' ほか {len(lack) - 14} 件' if len(lack) > 14 else '') if lack else '—'
        rows.append(f'| `{n}` | {len(got)}/{len(kws)} | {how} | {lack_s} |')
    head = (f'### 3.4 キーワード値（{total} 件中 {ok} 件）\n\n'
            '登録済みのロングハンドについて、MDN の構文（`syntax` と、そこから参照する型の構文）に出るキーワードを数えた。'
            '色の名前・書体の名前・数値の型は数えない。値を列挙型で持つプロパティは列挙型の定数と照らした（確か）。'
            '文字列のまま持つプロパティは、キーワードの文字列を読むコードがあるかで判定した（推定。`auto`・`none` のような'
            'ありふれた語は別の意味の参照でも当たる）。CSS 全域キーワード（`inherit`・`initial`・`unset`・`revert`・`revert-layer`）は'
            '全プロパティで効くので数えない。\n')
    return head + '\n' + table('| プロパティ | 対応 | 判定 | 無いもの |', rows)


# ---------------------------------------------------------------- セレクタ・@ 規則・関数・単位

def selectors(verdicts):
    ax = axis('CSS セレクタ', 'MDN の標準')
    rule_of = {}
    for names, primes, stage, note in C.SELECTOR_RULES:
        for n in names:
            rule_of[n] = (primes, stage, note)
    rows = []
    for n in sorted(D.standard('selectors')):
        primes, stage, note = rule_of.get(n, (None, None, None))
        if primes is None:
            raise SystemExit(f'classify.SELECTOR_RULES に無いセレクタ: {n}')
        if not stage:
            continue  # 総称
        valid, pseudo = verdicts.get(n, (False, '-'))
        st = ('部分' if n in C.SELECTOR_PARTIAL else '✅') if valid else '✖'
        if valid and pseudo == 'UNRENDERED' and st == '✅':
            st = '部分'
        note = C.SELECTOR_PARTIAL.get(n, note) if valid else note
        stage = '新部品' if any(p not in PRESENT for p in C.expand(primes)) else restage(stage, primes)
        ax.add('✅' if st == '✅' else st, stage)
        sample = C.selector_sample(n).replace('|', r'\|')  # 表の区切りと見なされないように
        rows.append(f"| `{n}` | `{sample}` | {st} | {fac(primes)} | {stage} | {note or '—'} |")
    head = ('### 3.5 セレクタ\n\n状態は見本を `SelectorParser` に通した結果（読めれば ✅、読めるが意味が近似・描かない疑似要素は部分）。\n')
    return head + '\n' + table('| セレクタ | 見本 | 状態 | 部品 | 段 | 備考 |', rows)


def at_rules():
    ax = axis('CSS の @ 規則', 'MDN の標準')
    have = D.at_rules() | {'import', 'charset'}
    rows = []
    std = sorted(D.standard('at-rules'))
    for n in std + sorted(C.AT_RULES_EXTRA):
        primes, stage, forced, note = C.AT_RULES.get(n) or C.AT_RULES_EXTRA[n]
        stage = restage(stage, primes)
        st = forced or ('✅' if n[1:] in have else '✖')
        if n in std:
            ax.add(st, stage)
        rows.append(f"| `{n}` | {st} | {fac(primes)} | {stage} | {note or '—'} |")
    return '### 3.6 @ 規則\n\n' + table('| @ 規則 | 状態 | 部品 | 段 | 備考 |', rows)


def functions():
    ax = axis('CSS の関数', 'MDN の標準')
    rule = {}
    for names, primes, stage in C.FUNC_GROUPS:
        for n in names:
            rule[n] = (primes, stage)
    rows = []
    for n in sorted(D.standard('functions'), key=str.lower):
        if n not in rule:
            raise SystemExit(f'classify.FUNC_GROUPS に無い関数: {n}')
        primes, stage = rule[n]
        stage = restage(stage, primes)
        hits = D.function_hits(n[:-2]) or D.function_hits(n[:-2].lower())
        st = C.FUNC_STATUS.get(n) or ('✅' if hits else '✖')
        ax.add(st, stage)
        rows.append(f"| `{n}` | {st} | {fac(primes)} | {stage} | {C.FUNC_NOTE.get(n, '—')} |")
    head = ('### 3.7 関数\n\n状態は関数名を読むコード（`case`・`is(\"…\")`・`\"…(\"` など）の有無。名前を小文字にして読むもの・'
            '`repeating-` を外して読むものは手で確かめた（`classify.FUNC_STATUS`）。\n')
    return head + '\n' + table('| 関数 | 状態 | 部品 | 段 | 備考 |', rows)


def units():
    ax = axis('CSS の単位', 'MDN の標準（30）＋ CSS Values 4・Contain 3 の単位')
    have = D.units()
    fam = {}
    for names, primes, note in C.UNIT_FAMILY:
        for n in names:
            fam[n] = (primes, note)
    std = sorted({u.lower() for u in D.standard('units')})
    rows = []
    groups = collections.OrderedDict()
    for u in std + [u for u in C.UNIT_EXTRA if u not in std]:
        primes, note = fam[u]
        st = '✅' if u in have else '✖'
        ax.add(st, '合成')
        groups.setdefault((note, primes, st), []).append(u)
    for (note, primes, st), us in groups.items():
        rows.append(f'| {note} | {code(us)} | {st} | {fac(primes)} |')
    head = ('### 3.8 単位\n\n単位はどれも「基準の量 × 数」で px などへ解ける合成（段は全て合成）。部品は基準を決める部品。'
            'MDN の一覧に無い新しい単位は CSS Values 4・CSS Contain 3 から足した。\n')
    return head + '\n' + table('| 基準 | 単位 | 状態 | 部品 |', rows)


# ---------------------------------------------------------------- HTML

def elements():
    ax = axis('HTML 要素', 'WHATWG HTML の要素の一覧')
    names = D.html_elements()
    missing = [n for n in names if n not in C.ELEMENTS]
    if missing:
        raise SystemExit(f'classify.ELEMENTS に無い要素: {missing}')
    groups = collections.OrderedDict((g, []) for g in ('分子', '非表示', '箱の特例', '原子', '未分類'))
    for n in names:
        groups[C.ELEMENTS[n][0]].append(n)
    rows = []
    for g, ns in groups.items():
        sub = collections.OrderedDict()
        for n in ns:
            _, st, primes, note = C.ELEMENTS[n]
            stage = restage(C.ELEMENT_STAGE_OVERRIDE.get(n, C.ELEMENT_STAGE[g]), primes)
            ax.add(st, stage)
            sub.setdefault((st, primes, stage, note), []).append(n)
        for (st, primes, stage, note), es in sub.items():
            rows.append(f"| {g} | {code(es)} | {st} | {fac(primes)} | {stage} | {note or '—'} |")
    head = ('### 4.1 要素（{} 件）\n\n'
            '**分子**は UA スタイル（`ua.css`）の宣言だけで CSS の機能へ割れ、エンジンのコードに要素の名前が出てこない（段は合成）。'
            '**非表示**は箱を作らない。**箱の特例**は箱の木を組む段かレイアウトが要素の名前を見る（余り）。**原子**は自前の中身と内在の'
            '寸法を持つ置換要素で、画像・動画・canvas・SVG は外から来る画素を色の源（S2）として塗るだけで割り切れる。フォーム部品は要素定義の部品の関数が原始的な命令（矩形と箱に相対の図形・文字）を出す（§2.11）。'
            '**未分類**は `ua.css` に無く、`display` の宣言が無いとエンジンが名前からブロックと推測する（`Display.of`。ブラウザの既定はインライン）。'
            '部品は UA スタイルが割った先の部品。\n').format(len(names))
    return head + '\n' + table('| 分け方 | 要素 | 状態 | 部品 | 段 | 名前を見る場所・足りないもの |', rows)


def attributes():
    ax = axis('HTML 属性', 'WHATWG HTML の属性の一覧（イベント属性を除く）')
    attrs = D.html_attributes()
    screen, other = [], []
    for n in sorted(attrs):
        hits = D.attribute_hits(n)
        st = '✅' if hits else '✖'
        where = '・'.join(sorted({e for e in attrs[n] if e}))[:80]
        if n in C.ATTR_SCREEN:
            primes, stage, note = C.ATTR_SCREEN[n]
            stage = restage(stage, primes)
            if n.startswith('shadowroot') or n in ('slot', 'part', 'exportparts', 'srcdoc'):
                st = '✖'
            ax.add(st, stage)
            screen.append((n, st, primes, stage, note, where))
        else:
            ax.add(st, None)
            other.append((n, st, where))
    rows = [f"| `{n}` | {where} | {st} | {fac(primes)} | {stage} | {note or '—'} |" for n, st, primes, stage, note, where in screen]
    ok = [n for n, st, _ in other if st == '✅']
    ng = [n for n, st, _ in other if st != '✅']
    head = ('### 4.2 属性（{} 件）\n\n状態は、属性を読むコード（`getAttribute(\"…\")`・`attr(\"…\")`・`has(\"…\")` など）の有無（推定。'
            '`name`・`type`・`value` のようなありふれた名前は別の意味の参照でも当たる）。画面に効く属性だけ部品を付ける。\n').format(len(attrs))
    tail = (f'\n**画面の外の属性（振る舞い・資源・メタ、{len(other)} 件）**: 読むコードがあるもの {len(ok)} 件（{code(ok)}）、'
            f'無いもの {len(ng)} 件（{code(ng)}）。\n')
    return head + '\n' + table('| 属性 | 持つ要素 | 状態 | 部品 | 段 | 備考 |', rows) + tail


def event_handlers():
    ax = axis('HTML のイベント属性', 'WHATWG HTML（`on*`）')
    hs = D.html_event_handlers()
    for _ in hs:
        ax.add('部分', '合成')
    return (f'### 4.3 イベント属性（{len(hs)} 件）\n\n`on*` の属性は名前ごとのコードを持たず、まとめて受ける（`DomValues.hasEventHandlers`）。'
            'その要素をヒットテストの対象にし、値をホストへ渡す名前として扱う。JavaScript は実行しないので、全件を部分とする（素因数 I1、段は合成）。\n\n'
            + code(hs) + '\n')


def input_types():
    ax = axis('input の種類', 'WHATWG HTML（`type` の値）')
    rows = []
    for n in D.input_types():
        st, primes, stage, note = C.INPUT_TYPES[n]
        stage = restage(stage, primes)
        ax.add(st, stage)
        rows.append(f"| `{n}` | {st} | {fac(primes)} | {stage} | {note or '—'} |")
    return ('### 4.4 `input` の種類（{} 件）\n\n'.format(len(rows))
            + table('| `type` | 状態 | 部品 | 段 | 備考 |', rows))


# ---------------------------------------------------------------- 素因数・部品・まとめ

TEST_ROOT = os.path.join(D.ROOT, 'core', 'src', 'test', 'java', 'io', 'github', 'bulixengine')


def test_source(name):
    """試験のソース。フォルダーを分け直しても動くように、名前で探す。"""
    return next(os.path.join(d, name) for d, _, files in os.walk(TEST_ROOT) if name in files)


TEST = test_source('DeclarationRewriteTest.java')
COST_TEST = test_source('PaintCostFormulaTest.java')
VERDICT = {'REDUCES': '割れる', 'DIFFERS': '割れない（部品か余りの証拠）', 'DEVIATES': '仕様では割れる。エンジンの専用の経路がずれる（不具合）'}
OLD_NAMES = {
    'D1': '色の塗り', 'D2': '画像の塗り', 'D3': '線（枠線・輪郭線・飾り線）', 'D4': '形（角丸・円・パス）', 'D5': 'ぼかし（影）',
    'D6': 'グリフの列', 'D7': '外部の画素', 'Y1': '変形', 'Y2': '合成（不透明度）', 'Y3': 'フィルタ', 'Y4': '切り抜き', 'Y5': 'マスク',
    'Y6': 'スクロール', 'Y7': '重なりの順', 'L1': 'ブロックの流れ', 'L2': '行', 'L3': 'flex', 'L4': 'grid', 'L5': '表',
    'L8': '置換要素の内在の寸法', 'G2': '無名の箱', 'G3': '生成内容', 'C2': '状態', 'V2': '色空間', 'V3': '長さの基準', 'I1': 'ヒットテスト',
}


def md_text(s):
    """表の中で HTML・強調として読まれないよう、タグの形と検証の組の名前をコードにする。"""
    names = sorted((i for i, *_ in tests()), key=len, reverse=True)
    s = re.sub('(?<![`\\w])(' + '|'.join(map(re.escape, names)) + ')(?![`\\w])', r'`\1`', s)
    return re.sub(r'(?<!`)(<[a-z]+>)', r'`\1`', s)


def tests():
    """DeclarationRewriteTest の組（id, 主張, 期待, 族の数）。文書の主張の出どころはこのテストだけ。"""
    src = open(TEST, encoding='utf-8').read()
    return re.findall(r'c\("([^"]+)", "([^"]*)", Expect\.(\w+), (\d+),', src)


def ids(s):
    return '・'.join(f'`{x}`' for x in s.split()) if s else '—（論証のみ）'


def cost_checks():
    """PaintCostFormulaTest の式のメソッドが揃っているか（文書の式の出どころ）。無ければ止める。"""
    src = open(COST_TEST, encoding='utf-8').read()
    missing = [m for *_, m in C.DRAW_FORMULAS if not re.search(r'\b' + re.escape(m) + r'\(', src)]
    if missing:
        raise SystemExit(f'PaintCostFormulaTest に式のメソッドが無い: {missing}')
    return len(re.findall(r'l\.add\(new Check\(', src))


def primes_section():
    n_kinds = cost_checks()
    out = ['## 2. 素因数（描くときの単位: px の矩形と画素）\n',
           'HTML・CSS の機能の素因数は、画面に載るときの要素そのもの: レイアウトが決める **px の矩形**と、描画が書く**画素の単位**。'
           'どちらも数なので、機能ごとに px の入力から式で求まる。式が求まれば、1 フレームの費用（どの重さの仕事を何画素するか）と'
           '結果を、描く前に予測できる（速さと予測可能性）。\n',
           '### 2.1 素因数の 2 段\n',
           '1. **px の矩形**（レイアウトの出力）: 箱・行・断片ごとの `x, y, w, h` と、余白・枠・内側の余白の幅（`LayoutFragment`）。'
           'CSS の配置・寸法の機能（§3 の「描くときの単位」が「px の矩形」のもの）は、全てこの数を決めるだけ。',
           '2. **画素の単位**（描画の出力）: 描画の命令が device px の範囲に書く画素を、1 画素の仕事の重さで分けたもの（下の表）。'
           'ソフトウェア描画が画素を書く命令は塗り・グラデーション・字形の 3 つと、層の処理（重ねる・フィルタ・切り抜き・マスク・背景のぼかし）だけで、'
           '塗りの命令は行ごとに「埋める・飛ばす・画素ごとに評価する」区間に分かれる。\n',
           table('| 画素の単位 | 1 画素の仕事 | 重さの目安 |', [f'| `{a}` | {b} | {c} |' for a, b, c in C.PIXEL_UNITS]),
           '数え方: テストの側の集計 `PaintTally` を描画器の診断の口 `RasterProbe`（状態は OFF と ON の 2 つ。命令を受け付けた時点と'
           '層を閉じる時点に渡す。OFF では何もしない）に付けて数える。塗りの区間は描くのと同じ `PaintOp.rowSpans` で分けるので、数えた画素と描いた画素は同じ。'
           '重さの目安は 1 画素の仕事の種類で、時間の主張ではない（時間は交互 A/B で測る）。\n',
           '### 2.2 機能の式\n',
           f'`PaintCostFormulaTest` が、固定の種の乱数で選んだ寸法・値の {n_kinds} 種 × 6 組で、式の予測と描画の実測が**画素 1 つまで**一致することを'
           '確かめる（式が外れたら、式か描画のどちらかが変わった）。w・h は箱（border-box）の device px、位置は整数、等倍。'
           f'角丸の四隅の欠けは {C.CORNER_LOSS}（形の値 `Ring` の円の角の行ごとの区間の規則を閉じた式にしたもの）。\n',
           table('| 機能 | CSS | 命令 | 画素の式 | 式 |',
                 [f'| {a} | {b} | {c} | {d} | `{e}` |' for a, b, c, d, e in C.DRAW_FORMULAS]),
           '### 2.3 速さと予測について分かったこと\n',
           '\n'.join(f'- {x}' for x in C.FINDINGS) + '\n',
           '### 2.4 まだ式にしていないもの\n',
           '\n'.join(f'- {x}' for x in C.NOT_YET) + '\n']
    out.append(parts_section())
    return '\n'.join(out)


def parts_section():
    ts = tests()
    by = collections.Counter(e for _, _, e, _ in ts)
    out = ['### 2.5 部品（機能の分け方。素因数ではない）\n',
           '素因数（画素と px）へ至る道筋を、機能の側から名前で呼ぶのが**部品**。前の版はこれを「素数」と呼んでいたが、部品はタグ・プロパティの'
           '組み合わせで確かめた分け方で、画面に載る単位ではない。§3・§4 の表の「部品」の欄と段（§2.9）はこの分け方で数える。\n',
           f'確かめ方: `DeclarationRewriteTest` が、機能 A と、他の部品だけで書いた宣言 B を描いて画素で比べる。B は宣言と DOM だけから決まる書き換えで'
           '書き（レイアウトの結果を見ない）、幅や値を変えた族の全てで一致したときだけ「割れる」とする。一致は書き換えの存在を示すが、不一致は'
           f'その書き換えが成り立たないことしか示さないので、部品には根拠（証拠か論証）を付ける。今は {len(ts)} 組で、割れる {by["REDUCES"]}・'
           f'割れない {by["DIFFERS"]}・エンジンがずれる {by["DEVIATES"]}。\n',
           table('| 記号 | 層 | 部品 | このエンジンでの型 | ある | 根拠 |',
                 [f"| {p[0]} | {p[1]} | {p[2]} | {p[3]} | {'✅' if p[4] else '✖'} | {md_text(p[5])} |" for p in C.PRIMES]),
           '### 2.6 部品に割れた記号（前の版の「素数」）\n',
           table('| 記号 | 前の名前 | 部品 | 検証の組 | 備考 |',
                 [f'| {s} | {OLD_NAMES[s]} | {f} | {ids(i)} | {md_text(n)} |' for s, (f, i, n) in C.COMPOSITE_SYMBOLS.items()]),
           '### 2.7 宣言の書き換えの検証の組\n',
           table('| 組 | 主張 | 結果 | 族 |', [f'| `{i}` | {md_text(c)} | {VERDICT[e]} | {n} |' for i, c, e, n in ts]),
           '**エンジンがずれる組**（直す候補。直したら `DeclarationRewriteTest` の期待を REDUCES へ移し、`regression-catalog.txt` に 1 行足す）:\n',
           '- `D5=D1*Y3`: `box-shadow` を専用の式（角丸の距離場の外側を 1 次元の誤差関数でぼかす）で描くので、角が仕様（2 次元のガウスの畳み込み。'
           '`filter: blur()` と `drop-shadow()` は一致する）より濃い。白い地で最大 61 段（角から 1px 外で、仕様の α 59 に対して 120）。辺の上は一致する。',
           '- `span-name-residue`: `text-transform: capitalize` の語の続きを、前の兄弟の文字と「語の中の書式の要素」の名前（`a`・`b`・`i`・`em`・'
           '`span`。`ElementTraits.isWordInlineFormatting`）で決めるので、`foo<strong>bar</strong>` の `bar` を新しい語として大文字にする（仕様は要素の境で'
           '語を切らない）。\n',
           '### 2.8 新しい部品が要るもの\n',
           table('| 記号 | 新しい部品 | それが要るもの |', [f'| {a} | {b} | {c} |' for a, b, c in C.NEW_PRIMES]),
           '### 2.9 段（部品でどこまで割れるか）\n',
           table('| 段 | 意味 | 足すときの費用 |', [
               '| 合成 | 他の機能の組み合わせだけで書ける（ショートハンド・別名・単位・UA スタイルの要素・提示属性） | 書き換えの規則を足すだけ |',
               '| 素 | 1 つの部品の引数 | その部品に値を 1 つ足すだけ |',
               '| 積 | 2 つ以上の部品の組み合わせ（§2.10 の相互作用の道を通る） | 道が既にあれば値を足すだけ |',
               '| 余り | 割り切れない余りが残る（エンジンが要素やプロパティの名前で特別扱いするコード） | 余りを部品の組み合わせへ割り直す仕事が要る |',
               '| 新部品 | 今の部品では表せない | 部品（書式文脈・描画の命令・層）を新しく足す |']),
           '素・積は §2.6 で記号を部品へ展開した数で決める。合成・素・積は「割り切れる」、余りは「割り切れるはずなのに割り切っていない」、'
           '新部品は「今の部品では割り切れない」。未対応の機能にも段を付ける（足すときの見込み）。\n',
           '### 2.10 相互作用の種類（部品どうしを掛け合わせる道）\n',
           table('| 記号 | 種類 | 何に効くか | このエンジンでの道 | 費用の段 |',
                 [f'| {a} | {b} | {c} | {d} | {e} |' for a, b, c, d, e in C.KINDS]),
           '副の欄の **輪** は複数パスで決まる（自分の寸法と中身が往復する）こと。費用の段 A は既存の道に値を足すだけ、B は 1 つの段に閉じる、'
           'C は相互作用の種類そのものを増やし、`ConstraintSpace` の欄・`SceneLayer` の層・記憶の鍵（計画書 §2.3）に手が入る。\n']
    comp = [v for v in C.DRAW_VOCAB if v[2]]
    out.append(f'### 2.11 描画の語彙の点検（`ElementType`、{len(C.DRAW_VOCAB)} 種）\n')
    out.append(f'描画の命令の種類は全て §2.1 の画素の単位（塗り・字形）に割れる。部品の種類の命令は {len(comp)} 種。'
               'フォーム部品とリンクは要素定義の部品の関数（`NativeControls`・`ControlPainter`）が `RECT` と箱に相対の図形（`ItemFigure`。'
               '角丸の塗りと線）・欄の並べ方を持つ `TEXT`（`TextBlock`）を出し、描画器は部品を知らない（BX-323C ②）。`<progress>` と `<button>` は'
               'UA スタイルの箱で画素まで一致する（検証の組は `RECT` の行）。\n')
    out.append(table('| 種類 | 部品 | 描くときの単位 | 余りか | 検証の組 |',
                     [f"| `{n}` | {fac(p)} | {C.draw_units(p)} | {'余り' if c else '—'} | {ids(C.DRAW_VERIFIED.get(n, ''))} |"
                      for n, p, c in C.DRAW_VOCAB]))
    return '\n'.join(out)


def summary(fetched, commit):
    rows = []
    for a in AXES:
        t = a.total()
        ok = a.status['✅']
        part = a.status['部分']
        ng = t - ok - part
        st = sum(a.stage.values())
        stage_cells = ' | '.join(str(a.stage[s]) if st else '—' for s in STAGES)
        divisible = (a.stage['合成'] + a.stage['素'] + a.stage['積']) * 100 / st if st else None
        rows.append(f"| {a.name} | {a.note} | {t} | {ok} | {part} | {ng} | **{ok * 100 / t:.1f}%** | {stage_cells} | "
                    f"{f'{divisible:.1f}%' if divisible is not None else '—'} |")
    head = ['## 1. まとめ\n',
            f'数えた時点: {fetched}（分母の取得日）、エンジンは `{commit}`。`python scripts/documentation/gen-coverage.py` で作り直す（§6）。\n',
            '- **拡充率** = ✅ / 分母。部分（読めるが一部だけ効く・近似）と ✖（未対応・登録のみ・一時的に無い）は数えない。',
            '- **段**は §2.9（部品で割れるか。素因数は §2.1）。対応していない機能にも、足すときの見込みとして付ける。**割り切れる率** = （合成＋素＋積）/ 段を付けた数。'
            '残りは余り（エンジンが名前で特別扱いする）と新部品（今の部品で表せない）。',
            '- キーワード値と、画面の外の属性には段を付けない。\n']
    return '\n'.join(head) + '\n' + table(
        '| 軸 | 分母 | 数 | ✅ | 部分 | ✖ | 拡充率 | 合成 | 素 | 積 | 余り | 新部品 | 割り切れる率 |', rows)


def main():
    sys.stdout.reconfigure(encoding='utf-8')
    refresh = '--refresh' in sys.argv
    fetched = D.fetch(refresh)
    commit = os.popen(f'git -C "{D.ROOT}" rev-parse --short HEAD').read().strip()
    samples = {n: C.selector_sample(n) for n in D.standard('selectors')}
    probed, verdicts = D.probe(samples)

    # 読み手が無いとしたものに、本当に読み手が無いか（あれば classify.UNREAD が古い）
    for n in C.UNREAD:
        camel = re.sub(r'-([a-z])', lambda m: m.group(1).upper(), n)
        hits = D.files_matching(r'\b(?:inherited|inheritedPaint|box|visual|flexGrid|table|rare)\.' + camel + r'\b', 'core', 'common',
                                exclude=D.GENERATED)
        if hits:
            raise SystemExit(f'{n} を読むコードがある（classify.UNREAD から外す）: {hits}')

    parts = []
    css, kind_counts, sh_ok, sh_total, _ = css_properties(probed, True)
    sel = selectors(verdicts)
    at = at_rules()
    fn = functions()
    un = units()
    el = elements()
    at2 = attributes()
    ev = event_handlers()
    it = input_types()
    parts.append(summary(fetched, commit))
    parts.append(primes_section())
    parts.append('## 3. CSS\n')
    parts += [css, sel, at, fn, un]
    parts.append('## 4. HTML\n')
    parts += [el, at2, ev, it]
    body = coverage_sections('\n'.join(parts))

    doc = open(DOC, encoding='utf-8').read()
    if BEGIN not in doc or END not in doc:
        raise SystemExit(f'{DOC} に {BEGIN} / {END} が無い')
    pre, rest = doc.split(BEGIN, 1)
    _, post = rest.split(END, 1)
    with open(DOC, 'w', encoding='utf-8', newline='\n') as output:
        output.write(pre + BEGIN + '\n' + body + END + post)
    for a in AXES:
        print(f'{a.name}: {a.total()} ✅{a.status["✅"]} 部分{a.status["部分"]} {dict(a.stage)}')


if __name__ == '__main__':
    main()
