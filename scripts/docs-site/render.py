"""Render Markdown snippets from the READMEs and the coverage report generator."""
from markdown_it import MarkdownIt


def render(text):
    parser = MarkdownIt("commonmark", {"html": False}).enable(["table", "strikethrough"])
    tokens = parser.parse(text)
    for token in tokens:
        if token.type == "th_open":
            token.attrSet("scope", "col")
    result = parser.renderer.render(tokens, parser.options, {})
    return result.replace("<table>", '<div class="table"><table>').replace("</table>", "</table></div>")


def coverage_sections(text):
    html = render(text)
    for n in range(1, 5):
        marker = f"<h2>{n}. "
        if html.count(marker) != 1:
            raise ValueError(f"Missing or duplicate coverage section {n}")
        html = html.replace(marker, f'<h2 id="section-{n}">{n}. ')
    return html
