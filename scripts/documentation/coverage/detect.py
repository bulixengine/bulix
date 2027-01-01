"""対応表の材料を集める: 分母（MDN・WHATWG）の取得、エンジンへの問い合わせ（CoverageProbe）、ソースの走査。

分類（素因数）は持たない。分類は classify.py、文書の出力は scripts/documentation/gen-coverage.py が持つ。
"""
import json
import os
import re
import subprocess
import urllib.request

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', '..'))
CACHE = os.path.join(ROOT, 'build', 'coverage-data')
MAIN = os.path.join(ROOT, 'core', 'src', 'main', 'java', 'io', 'github', 'bulixengine')

SOURCES = {
    **{f'mdn-{n}.json': f'https://raw.githubusercontent.com/mdn/data/main/css/{n}.json'
       for n in ('properties', 'selectors', 'at-rules', 'functions', 'units', 'syntaxes')},
    'whatwg-indices.html': 'https://html.spec.whatwg.org/multipage/indices.html',
    'whatwg-input.html': 'https://html.spec.whatwg.org/multipage/input.html',
}


def fetch(refresh=False):
    """分母の資料を build/coverage-data に置く（無いか refresh のときだけ取る）。取得日を返す。"""
    os.makedirs(CACHE, exist_ok=True)
    stamp = os.path.join(CACHE, 'fetched-on.txt')
    for name, url in SOURCES.items():
        path = os.path.join(CACHE, name)
        if refresh or not os.path.exists(path):
            req = urllib.request.Request(url, headers={'User-Agent': 'coverage-generator'})
            with urllib.request.urlopen(req, timeout=60) as r, open(path, 'wb') as f:
                f.write(r.read())
            import datetime
            open(stamp, 'w', encoding='utf-8').write(datetime.date.today().isoformat())
    return open(stamp, encoding='utf-8').read().strip() if os.path.exists(stamp) else '?'


def _read(name):
    return open(os.path.join(CACHE, name), encoding='utf-8').read()


def mdn(name):
    return json.loads(_read(f'mdn-{name}.json'))


def standard(name):
    """MDN の status: standard（接頭辞の無いもの）の名前 → 項目。"""
    return {k: v for k, v in mdn(name).items() if v.get('status') == 'standard' and not k.startswith('-')}


# ---- WHATWG HTML

def _rows(table_html):
    body = table_html[table_html.find('<tbody>'):]
    for r in re.split(r'<tr>', body)[1:]:
        m = re.match(r'\s*<th[^>]*>(.*?)(?=<td>)(.*)', r, re.S)
        if m:
            yield m.group(1), re.split(r'<td>', m.group(2))[1:]


def _table(text, caption):
    i = text.find(caption)
    return text[i:text.find('</table>', i)]


def _plain(s):
    return re.sub(r'\s+', ' ', re.sub(r'<[^>]+>', '', s)).strip()


def html_elements():
    t = _read('whatwg-indices.html')
    out = []
    for th, _ in _rows(_table(t, '<caption>List of elements</caption>')):
        out += re.findall(r'<code[^>]*>(?:<a[^>]*>)?([a-z0-9]+)(?:</a>)?</code>', th)
    return sorted(set(out))


def html_attributes():
    """属性名 → それを持つ要素の説明（同じ名前が要素ごとに複数行あるのでまとめる）。"""
    t = _read('whatwg-indices.html')
    out = {}
    for th, tds in _rows(_table(t, 'List of attributes (excluding event handler')):
        out.setdefault(_plain(th), []).append(_plain(tds[0]) if tds else '')
    return out


def html_event_handlers():
    t = _read('whatwg-indices.html')
    return sorted(set(re.findall(r'<th[^>]*>\s*<code[^>]*>(?:<a[^>]*>)?(on[a-z]+)',
                                 _table(t, 'List of event handler content attributes'))))


def input_types():
    return sorted(set(re.findall(r'attr-input-type-([a-z-]+)-keyword', _read('whatwg-input.html'))))


# ---- エンジン

def probe(selector_samples):
    """CoverageProbe を走らせ、(登録済みのプロパティ, セレクタの判定) を返す。"""
    classes = os.path.join(ROOT, 'core', 'build', 'classes', 'java', 'main')
    if not os.path.isdir(classes):
        raise SystemExit('core/build/classes/java/main が無い。先に .\\gradlew.bat :core:compileJava')
    src = os.path.join(ROOT, 'scripts', 'documentation', 'coverage', 'CoverageProbe.java')
    stdin = ''.join(f'{k}\t{v}\n' for k, v in selector_samples.items())
    res = subprocess.run(['java', '-cp', classes, src], input=stdin.encode('utf-8'), capture_output=True, check=True)
    props, sels = {}, {}
    for line in res.stdout.decode('utf-8').splitlines():
        f = line.split('\t')
        if f[0] == 'P':
            props[f[1]] = {'shorthand': f[2] == 'SH', 'inherited': f[3] == 'inh', 'invalidation': f[4],
                           'longhands': [x for x in f[5].split(',') if x], 'keywords': [x for x in f[6].split(',') if x]}
        elif f[0] == 'S':
            sels[f[1]] = (f[2] == 'valid', f[3])
    return props, sels


_SRC_CACHE = {}


def sources(*packages):
    """main の下のパッケージ（'core/l2_document/css' など）の .java の本文。"""
    key = packages
    if key not in _SRC_CACHE:
        out = {}
        for pkg in packages:
            base = os.path.join(MAIN, *pkg.split('/'))
            for dp, _, fn in os.walk(base):
                for f in fn:
                    if f.endswith('.java'):
                        p = os.path.join(dp, f)
                        out[os.path.relpath(p, MAIN).replace(os.sep, '/')] = open(p, encoding='utf-8').read()
        if packages and not out:
            raise SystemExit(f'Java の探索結果が 0 件です: {MAIN} {packages}')
        _SRC_CACHE[key] = out
    return _SRC_CACHE[key]


def files_matching(pattern, *packages, exclude=None):
    rx = re.compile(pattern)
    return sorted(p for p, t in sources(*packages).items() if rx.search(t) and not (exclude and re.search(exclude, p)))


GENERATED = r'core/l2_document/css/computed_style/(BoxGeomStyle|FlexGridStyle|InheritedPaintStyle|InheritedStyle|RareStyle|StyleDiff|StyleProperties|TableStyle|VisualStyle)\.java$'


def case_literals(path):
    """1 つのファイルの case ラベルの文字列（複数ラベルの case も全部）。"""
    t = sources('core')[path]
    out = set()
    for m in re.finditer(r'case\s+((?:"[^"]*"\s*,\s*)*"[^"]*")\s*(?:->|:)', t):
        out.update(re.findall(r'"([^"]*)"', m.group(1)))
    return out


def at_rules():
    return case_literals('core/l2_document/css/stylesheet/CssParser.java')


def units():
    # 単位の唯一の表（CssUnits.Unit の列挙。BX-325 ①）。定数名を小文字にしたものが単位の名前
    out = set()
    t = sources('core').get('core/l1_base/primitives/css_units/CssUnits.java', '')
    m = re.search(r'public enum Unit \{(.*?);', t, re.S)
    if m:
        out.update(u.lower() for u in re.findall(r'\b([A-Z][A-Z0-9]*)\(', m.group(1)) if u not in ('Category', 'Basis', 'Axis', 'FontMetric'))
    for p in ('core/l2_document/css/property_values/length_and_calc/UnitText.java', 'core/l2_document/css/property_values/length_and_calc/LengthResolver.java'):
        out |= case_literals(p)
    # 角度・時間・解像度・周波数・fr は値の種類ごとの読み手が持つ
    for p, t in sources('core').items():
        for m in re.finditer(r'case\s+((?:"[^"]*"\s*,\s*)*"[^"]*")\s*(?:->|:)', t):
            for u in re.findall(r'"([^"]*)"', m.group(1)):
                if u in ('deg', 'rad', 'grad', 'turn', 's', 'ms', 'dpi', 'dpcm', 'dppx', 'x', 'fr', 'hz', 'khz', 'q', 'cm', 'mm', 'in', 'pt', 'pc'):
                    out.add(u)
    for u in ('deg', 'rad', 'grad', 'turn', 'ms', 'dppx', 'dpi', 'dpcm', 'fr', 'cm', 'mm', 'in', 'pt', 'pc', 'q'):
        if any(re.search(r'endsWith\("' + u + r'"\)|"' + u + r'"\s*->|equals\("' + u + r'"\)', t) for t in sources('core').values()):
            out.add(u)
    return {u.lower() for u in out}


def function_hits(name):
    """関数名を読むコードのファイル（関数を読む形の参照だけ）。"""
    pat = (r'"' + re.escape(name) + r'\("|case\s+(?:"[^"]*"\s*,\s*)*"' + re.escape(name) + r'"|\.is\("' + re.escape(name)
           + r'"\)|equals(?:IgnoreCase)?\("' + re.escape(name) + r'"\)|startsWith\("' + re.escape(name) + r'\("|name\(\)\.equals\("'
           + re.escape(name) + r'"\)')
    return files_matching(pat, 'core', exclude=GENERATED)


def attribute_hits(name):
    pat = (r'(?:getAttribute|hasAttribute|attr|attrOr|has|containsKey|get|removeAttribute|setAttribute)\(\s*(?:[a-z]+,\s*)?"'
           + re.escape(name) + r'"')
    return files_matching(pat, 'core', 'common', 'api')


def string_hits(literal, *packages):
    return files_matching(r'"' + re.escape(literal) + r'"', *packages, exclude=GENERATED)
