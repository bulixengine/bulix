const menu = document.querySelector('#menu');
const nav = document.querySelector('nav');
const dialog = document.querySelector('dialog');
const input = dialog.querySelector('input');
const results = document.querySelector('#results');

function toggleNav(open) {
  nav.classList.toggle('visible', open);
  menu.setAttribute('aria-expanded', String(open));
}
menu.onclick = () => toggleNav(!nav.classList.contains('visible'));
document.querySelector('main').onclick = () => toggleNav(false);

function search() {
  const terms = input.value.trim().toLowerCase().split(/\s+/);
  results.replaceChildren();
  for (const [title, section, href] of sections) {
    const text = (title + ' ' + section).toLowerCase();
    if (!terms.every(term => text.includes(term))) continue;
    const link = document.createElement('a');
    link.href = href;
    link.textContent = title + ' · ' + section;
    link.onclick = () => dialog.close();
    results.append(link);
  }
  if (!results.childElementCount) results.textContent = '該当なし / No matches';
}
input.oninput = search;
dialog.querySelector('form').onsubmit = event => {
  event.preventDefault();
  results.querySelector('a')?.click();
};
dialog.querySelector('button').onclick = () => dialog.close();
function openSearch() {
  toggleNav(false);
  input.value = '';
  search();
  dialog.showModal();
  input.focus();
}
document.querySelector('#search').onclick = openSearch;
document.addEventListener('keydown', event => {
  if (event.key === '/' && !dialog.open && !event.ctrlKey && !event.metaKey && !event.target.matches('input')) {
    event.preventDefault();
    openSearch();
  }
  if (event.key === 'Escape') toggleNav(false);
});

for (const pre of document.querySelectorAll('pre')) {
  const copy = document.createElement('button');
  copy.className = 'copy';
  copy.textContent = 'Copy';
  copy.onclick = async () => {
    try {
      await navigator.clipboard.writeText(pre.querySelector('code').textContent);
      copy.textContent = 'Copied';
    } catch {
      const range = document.createRange();
      range.selectNodeContents(pre.querySelector('code'));
      window.getSelection().removeAllRanges();
      window.getSelection().addRange(range);
      copy.textContent = 'Ctrl / ⌘ C';
    }
    setTimeout(() => copy.textContent = 'Copy', 1800);
  };
  pre.prepend(copy);
}
