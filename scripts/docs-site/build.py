"""Build the reader guides. Only explicitly listed documents are published."""
from html import escape
from html.parser import HTMLParser
import json
from pathlib import Path
import posixpath
import re
from urllib.parse import unquote, urlsplit

from xml.etree import ElementTree as ET

from render import render
from pygments import highlight
from pygments.formatters import HtmlFormatter
from pygments.lexers import get_lexer_by_name
from pygments.util import ClassNotFound

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
OUT = ROOT / "build" / "docs-site"
REPO = "https://github.com/nishiyu24/EnderFrameLib"
BLOB = REPO + "/blob/dev/"
# Key, source, language, navigation title, introduction
GUIDES = {
    "Bulix": [
        ("viewer", "docs/standalone-viewer.html", "ja", "HTML を表示する", "JDK 21 でウィンドウを開くか、画面を使わずに PNG を出力します。"),
        ("engine", "core/README.md", "en", "Java API", "Embed a view, render a frame and forward user input from your application."),
        ("demos", "core/demo/README.md", "ja", "デモを動かす", "HTML と Java のサンプルで、描画や入力の動作を確かめます。"),
        ("migration", "docs/migration.html", "en", "Migration", "Check changes to CSS rendering, live documents and UI state before upgrading."),
    ],
    "EnderFrameLib": [
        ("minecraft", "mod/docs/getting-started.html", "en", "Getting started", "Install the NeoForge mod and open your first server-driven interface."),
        ("commands", "mod/docs/COMMAND_GUIDE.html", "ja", "コマンドとデータパック", "ゲーム内で画面を開き、HUD やホログラムを操作します。"),
        ("state", "mod/docs/headless-state.html", "en", "UIState", "Bind machine data to client templates and in-world displays."),
        ("client", "mod/docs/client-and-hybrid.html", "en", "Client & hybrid UI", "Choose which side owns the document and handles input."),
        ("devkit", "mod/docs/commands-and-devkit.html", "en", "Commands & DevKit", "Preview a page in your browser and try it in game."),
    ],
    "技術資料": [
        ("coverage", "docs/COVERAGE.html", "ja", "HTML・CSS 対応表", "機能名から対応状況とブラウザとの違いを調べます。"),
        ("architecture", "docs/ARCHITECTURE.html", "ja", "アーキテクチャ", "エンジンの構成と、クライアント・サーバーの役割を確認します。"),
        ("algorithms", "docs/ENGINE_ALGORITHMS.html", "ja", "データ構造とアルゴリズム", "HTML が画素になるまでを、レイアウトや描画の実装から追います。"),
        ("benchmark", "docs/BENCHMARK.html", "ja", "ベンチマーク", "測定条件、描画時間、メモリ、通信量の記録を比較します。"),
        ("measurement", "docs/LOW_END_PC_MEASUREMENT.html", "ja", "低性能 PC での計測", "テスト環境の準備から結果の保存までを説明します。"),
    ],
    "MOD の動作確認": [
        ("test-blocks", "mod/docs/TEST_SPEC_BLOCKS_ITEMS.html", "ja", "ブロックとアイテム", "描画見本の表示を確認します。"),
        ("test-input", "mod/docs/TEST_SPEC_CONTAINER_IME.html", "ja", "コンテナと IME", "スロット操作、JEI 連携、日本語入力を試します。"),
        ("test-drag", "mod/docs/TEST_SPEC_DRAG_DROP.html", "ja", "ドラッグ＆ドロップ", "画面上とワールド内でドロップ先の挙動を確認します。"),
        ("test-media", "mod/docs/TEST_SPEC_MEDIA.html", "ja", "画像・動画・音声", "メディアの再生条件とトラブルの再現手順を確認します。"),
        ("test-candidate", "mod/docs/TEST_SPEC_MANUAL_7H7.html", "ja", "配布候補の実機確認", "開発起動と配布 JAR の操作を区別して記録します。"),
    ],
}
LOCAL = {src: key + ".html" for group in GUIDES.values() for key, src, *_ in group}
FORMAT = HtmlFormatter(nowrap=True, style="monokai")
SEARCH = []


def content(src):
    path = ROOT / src
    if path.suffix == ".html":
        article = ET.parse(path).find("body/main/article")
        if article is None or article.find("h1") is None:
            raise ValueError(f"Missing main article or title in {src}")
        lead = article.find("p[@class='intro']")
        if lead is not None:
            article.remove(lead)
    else:
        raw = path.read_text(encoding="utf-8")
        raw = re.sub(r"^\[!\[.*?\]\(https://img\.shields\.io/.*$", "", raw, flags=re.M)
        article = ET.fromstring("<article>" + render(raw) + "</article>")
    article.remove(article.find("h1"))
    return article


def guide(key, src, lang, title, intro):
    article = content(src)
    page = key + ".html"
    SEARCH.append([title, intro, page])
    toc = []
    ids = set()
    for heading in article.iter():
        if heading.tag not in ("h2", "h3", "h4"):
            continue
        text = re.sub(r"^[^a-zA-Z0-9\u3000-\u9fff]+", "", "".join(heading.itertext())).strip()
        anchor = heading.get("id") or re.sub(r"[^\w-]+", "-", text.lower()).strip("-") or "section"
        while anchor in ids:
            anchor += "-2"
        ids.add(anchor)
        heading.set("id", anchor)
        if heading.tag in ("h2", "h3"):
            SEARCH.append([title, text, page + "#" + anchor])
            toc.append(f'<a class="{heading.tag}" href="#{anchor}">{escape(text)}</a>')
    for link in article.iter("a"):
        href = link.get("href")
        if not href or href.startswith("#"):
            continue
        if href.startswith(BLOB):
            path = href[len(BLOB):]
        elif href.startswith(("https://", "http://", "mailto:")):
            continue
        else:
            path = posixpath.normpath(posixpath.join(posixpath.dirname(src), href))
        base, separator, fragment = path.partition("#")
        if base in LOCAL:
            link.set("href", LOCAL[base] + separator + fragment)
        elif (ROOT / base).is_file():
            link.set("href", BLOB + path)
        else:
            raise ValueError(f"Missing target in {src}: {href}")
    for block in article.findall(".//pre/code"):
        language = block.get("class", "").removeprefix("language-")
        if not language:
            continue
        try:
            colored = highlight(block.text or "", get_lexer_by_name(language), FORMAT)
        except ClassNotFound:
            continue
        rich = ET.fromstring("<code>" + colored + "</code>")
        block.text = rich.text
        block.extend(rich)
    body = "".join(ET.tostring(part, encoding="unicode", method="html") for part in article)
    return f"""<div class="reading">
    <article><div class="eyebrow">{'日本語' if lang == 'ja' else 'English'} / {key}</div>
    <h1>{escape(title)}</h1><p class="intro">{escape(intro)}</p>
    <details class="mobile-toc"><summary>目次 / Contents</summary>{''.join(toc)}</details>
    {body}<footer><a href="{BLOB + src}">GitHub ↗</a> · <a href="#top">↑ Top</a></footer></article>
    <aside><b>{'このページ' if lang == 'ja' else 'On this page'}</b>{''.join(toc)}</aside></div>"""


def home():
    parts = ["""<section class="hero"><div class="eyebrow">Java 21+ &nbsp; / &nbsp; NeoForge 1.21.1</div>
    <h1>HTML と CSS で<br>Java の UI をつくる。</h1>
    <p>デスクトップでの描画から、Minecraft のゲーム画面まで。<br>使いたい環境に合わせてガイドを選べます。</p>
    <a class="start" href="viewer.html">HTML を表示する →</a>
    <a class="alt" href="commands.html">ゲーム内で試す →</a></section>"""]
    for group, entries in GUIDES.items():
        subtitle = {"Bulix": "Java アプリ・画像出力", "EnderFrameLib": "Minecraft MOD"}.get(group, "")
        parts.append(f'<h2>{group} <small>{subtitle}</small></h2>')
        for key, _, lang, title, intro in entries:
            parts.append(f'<a class="row" href="{key}.html" lang="{lang}"><strong>{escape(title)}</strong>'
                         f'<span>{escape(intro)}</span><small>{lang.upper()} ↗</small></a>')
    return '<div class="home">' + "".join(parts) + "</div>"


def layout(key, lang, title, content):
    nav = ['<a href="index.html">ガイド一覧</a>']
    for name, entries in GUIDES.items():
        nav.append(f"<b>{name}</b>")
        for slug, _, _, label, _ in entries:
            nav.append(f'<a href="{slug}.html">{escape(label)}</a>')
    navigation = "".join(nav).replace(f'href="{key}.html"', f'aria-current="page" href="{key}.html"')
    return f"""<!doctype html>
<html lang="{lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self'; base-uri 'none'; form-action 'none'">
<title>{escape(title)} · Bulix / EnderFrameLib</title><link rel="stylesheet" href="site.css">
<script defer src="site.js"></script></head>
<body id="top"><header><div><button id="menu" aria-controls="guides" aria-expanded="false" aria-label="Menu">☰</button>
<a class="brand" href="index.html"><i></i>Bulix <span>/ EnderFrameLib</span></a>
<button id="search">検索 / Search <kbd>/</kbd></button><a class="git" href="{REPO}">GitHub ↗</a></div></header>
<div class="shell"><nav id="guides" aria-label="Guides">{navigation}</nav><main>{content}</main></div>
<dialog aria-label="検索 / Search"><form><input aria-label="検索 / Search" type="search" placeholder="項目を検索 / Search sections" autofocus>
<button type="button" aria-label="Close">×</button></form><div id="results"></div></dialog></body></html>
"""


class Check(HTMLParser):
    def __init__(self, html):
        super().__init__()
        self.ids = set()
        self.links = []
        self.feed(html)

    def handle_starttag(self, tag, attrs):
        values = dict(attrs)
        if "id" in values:
            if values["id"] in self.ids:
                raise ValueError("Duplicate id " + values["id"])
            self.ids.add(values["id"])
        for attr in ("href", "src"):
            if attr in values:
                self.links.append(values[attr])


def main():
    for folder in ("docs", "mod/docs"):
        for path in (ROOT / folder).glob("*.html"):
            if path.relative_to(ROOT).as_posix() not in LOCAL:
                raise ValueError(f"Add this page to GUIDES: {path}")
    files = {"index.html": layout("index", "ja", "利用ガイド", home())}
    for entries in GUIDES.values():
        for key, src, lang, title, intro in entries:
            files[LOCAL[src]] = layout(key, lang, title, guide(key, src, lang, title, intro))
    files["site.css"] = (HERE / "site.css").read_text(encoding="utf-8") + FORMAT.get_style_defs("pre")
    files["site.js"] = "const sections = " + json.dumps(SEARCH, ensure_ascii=False) + ";\n" + (HERE / "site.js").read_text(encoding="utf-8")
    files["site.js"] += "\n" + (ROOT / "docs/table-filter.js").read_text(encoding="utf-8")
    files[".nojekyll"] = ""
    checks = {name: Check(html) for name, html in files.items() if name.endswith(".html")}
    for name, check in checks.items():
        for href in check.links:
            url = urlsplit(href)
            if url.scheme in ("http", "https", "mailto"):
                continue
            target = url.path or name
            if target not in files or (url.fragment and unquote(url.fragment) not in checks[target].ids):
                raise ValueError(f"Broken link in {name}: {href}")
    OUT.mkdir(parents=True, exist_ok=True)
    extra = {p.name for p in OUT.iterdir()} - files.keys()
    if extra:
        raise ValueError(f"Unexpected files in site output: {extra}")
    for name, content in files.items():
        (OUT / name).write_text(content, encoding="utf-8", newline="\n")
    print(f"Checked {len(checks)} pages, {len(SEARCH)} search entries -> {OUT}")


if __name__ == "__main__":
    main()
