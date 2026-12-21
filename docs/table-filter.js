// Large reference tables can be filtered without hiding other sections.
for (const table of document.querySelectorAll('.table table')) {
  const rows = [...table.querySelectorAll('tbody tr')];
  if (rows.length < 20) continue;
  const english = document.documentElement.lang === 'en';
  const label = document.createElement('label');
  label.className = 'filter';
  const field = document.createElement('input');
  field.type = 'search';
  field.placeholder = english ? 'Filter rows' : 'この表を絞り込む';
  field.setAttribute('aria-label', field.placeholder);
  const tally = document.createElement('output');
  const box = table.closest('.table');
  const contents = rows.map(row => [...row.cells].map(cell => cell.textContent.toLowerCase()).join(' '));
  function filter() {
    const terms = field.value.trim().toLowerCase().split(/\s+/);
    let count = 0;
    rows.forEach((row, i) => {
      row.hidden = !terms.every(term => contents[i].includes(term));
      if (!row.hidden) count++;
    });
    box.scrollTop = 0;
    tally.textContent = count + ' / ' + rows.length;
  }
  field.oninput = filter;
  label.append(field, tally);
  box.before(label);
  filter();
}
