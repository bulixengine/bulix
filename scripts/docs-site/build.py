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
SITE = json.loads((HERE / "site.json").read_text(encoding="utf-8"))
REPO = SITE["repository"]
BLOB = REPO + "/blob/dev/"
# Navigation group -> [key, source, language, navigation title, introduction]
GUIDES = SITE["guides"]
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
    parts = [SITE["hero"]]
    for group, entries in GUIDES.items():
        parts.append(f'<h2>{group} <small>{SITE["subtitles"].get(group, "")}</small></h2>')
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
<title>{escape(title)} · {SITE["name"]}</title><link rel="stylesheet" href="site.css">
<script defer src="site.js"></script></head>
<body id="top"><header><div><button id="menu" aria-controls="guides" aria-expanded="false" aria-label="Menu">☰</button>
<a class="brand" href="index.html"><i></i>{SITE["name"]}</a>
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
    for path in (ROOT / "docs").glob("*.html"):
        if path.relative_to(ROOT).as_posix() not in LOCAL:
            raise ValueError(f"Add this page to site.json: {path}")
    files = {"index.html": layout("index", "ja", "利用ガイド", home())}
    for entries in GUIDES.values():
        for key, src, lang, title, intro in entries:
            files[LOCAL[src]] = layout(key, lang, title, guide(key, src, lang, title, intro))
    files["site.css"] = (HERE / "site.css").read_text(encoding="utf-8") + FORMAT.get_style_defs("pre")
    files["site.js"] = "const sections = " + json.dumps(SEARCH, ensure_ascii=False) + ";\n" + (HERE / "site.js").read_text(encoding="utf-8")
    for script in SITE.get("scripts", []):
        files["site.js"] += "\n" + (ROOT / script).read_text(encoding="utf-8")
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
