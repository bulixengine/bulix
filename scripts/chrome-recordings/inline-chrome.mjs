// 行の中の配置を、実機の Chrome で測って表へ書く（BX-345 ⑱〜。InlineChromeParityTest が読む）。
//   node scripts/chrome-recordings/inline-chrome.mjs [組] [chrome の場所]   … 組は GROUPS の名前（無ければ全部）。表は core/src/test/resources/chrome_comparison/inline/<組>.txt
//
// 形は組ごとの配列に書く（1 つが 1 行の HTML。書体は 1 字が 1em 四方の Ahem）。測るのは、id のある要素の border box（行に割れた箱は行ごと）、
// 文字の続きの行ごとの左上、class に o を持つ要素のスクロールの範囲。描いた結果でしか分からない組は、画面を撮って 5px おきの色を読む。
import { readFileSync, writeFileSync } from 'node:fs';
import { chromePages } from './chrome.mjs';

const chrome = process.argv[3] || 'C:/Program Files/Google/Chrome/Application/chrome.exe';
const ahem = readFileSync('core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf').toString('base64');

const FLOAT_HEAD = '<style>body{margin:0;width:200px;font:10px/10px Ahem}.l{float:left;width:30px;height:15px}.r{float:right;width:30px;height:15px}'
  + '.w{width:80px}.h{height:25px}.n{white-space:nowrap}.b{display:inline-block;width:40px;height:30px}.s{float:left}</style>';
const L = (id, more = '', style = '') => `<i id=${id} class="l ${more}" style="${style}"></i>`;
const R = (id, more = '', style = '') => `<i id=${id} class="r ${more}" style="${style}"></i>`;
const box = (inside, style = 'width:100px') => `<div id=d style="${style}">${inside}</div>`;

const FLOATS = [
  // 行の途中の float: 入れば今の行に置いて行を寄せ、入らなければ行の下
  ...[L, R].flatMap(F => ['', 'direction:rtl;', 'text-align:right;', 'text-align:center;', 'text-align:justify;'].flatMap(st => [
    box(`aaaa${F('f')}bbb`, st + 'width:100px'),
    box(`aaaa ${F('f')}bbb`, st + 'width:100px'),
    box(`aaaa${F('f')} bbb`, st + 'width:100px'),
    box(`aaaaaaaa${F('f')}bbb cc`, st + 'width:100px'),
    box(`aaaaaaaa ${F('f')}bbb cc`, st + 'width:100px'),
    box(`aa bb cc ${F('f')} dd ee ff gg`, st + 'width:100px'),
  ])),
  // ちょうど入る・空白の分だけ入らない・閉じる箱の端
  ...['aaaaaaa', 'aaaaaaa ', 'aaaaaa ', 'aaaaaa', 'aaaaaaaa'].flatMap(t => [
    box(`${t}${L('f')}`), box(`${t}${L('f')}b`), box(`${t}${L('f')} b`), box(`<span style="padding-right:10px">${t}${L('f')}</span>b`),
    box(`<span style="padding-right:10px">${t}${L('f')}c</span>b`),
  ]),
  // 割れない並びの途中の float
  box(`aa bbbb${L('f')}ccc`), box(`aa bbbb${R('f')}cccc`), box(`aa bb${L('f')}cc`), box(`aaa bbb${L('f')}ccc dd`), box(`aaa bbb${L('f')}${R('g')}ccc dd`),
  box(`aaa <b>bbb${L('f')}</b>ccc dd`), box(`aaa <b>bbb</b>${L('f')}<u>c</u>cc dd`), box(`aaaa${L('f', 'w')}bb cc`), box(`aa${L('f', 'w')}bb cc`),
  box(`un${L('f')}bro${L('g')}ken`, 'width:0'), box(`un<span style="float:left">x</span>bro<b id=g style="float:left">float</b>ken`, 'width:0'),
  // 先頭の float（行の上端に置く。入らなければ下がり、行はその横）
  box(`${L('f')}aa bb cc dd`), box(` ${L('f')} aa bb cc dd`), box(`<span>${L('f')}aa bb cc dd</span>`), box(`<span>${L('f', 'w')}aa bb cc dd</span>`),
  box(`<span>${L('f', 'w')}${L('g', 'w')}aa bb cc dd</span>`), box(`<span>${L('f', 'w')}${R('g')}aa bb cc dd</span>`),
  box(`<span style="padding-left:20px">${L('f')}aa bb cc dd</span>`), box(`<span style="padding-left:80px">${L('f')}aa bb cc dd</span>`),
  box(`<span style="padding:0 10px">${L('f')}</span>`), box(`<span>${L('f')}</span>`), box(`<span>${L('f')}</span><span>${R('g')}</span>`),
  box(`aa<br>${L('f')}bb cc dd ee`), box(`aa ${L('f')}<br>bb cc dd ee`), box(`aa<br>${L('f')}<br>bb`), box(`aa bb cc dd ${L('f')}ee ff gg hh`),
  box(`${L('f')}aa bb cc`, 'width:100px;text-indent:20px'), box(`<span>${L('f')}</span>aa bb cc`, 'width:100px;text-indent:20px'),
  box(`<span>${L('f', 'w')}</span>aa bb cc`, 'width:100px;text-indent:30px'), box(`aa ${L('f')}bb cc`, 'width:100px;text-indent:50px'),
  // 何個も続く float: 前が下がれば後ろも下がる。順は文書の順
  box(`aaaa${L('f')}${L('g')}${L('h')}bb cc`), box(`aaaa${L('f')}${R('g')}bb cc`), box(`aaaaaaaa${L('f')}${R('g')}b cc dd ee`),
  box(`aaaa${L('f', 'w')}${L('g')}bb cc`), box(`aaaa${L('f', 'w')}${R('g')}bb cc`), box(`aaaaa${L('f')}bb ${L('g')}cc dd ee ff`),
  box(`aa${L('f', 'h')} bb cc ${L('g')}dd ee ff gg`), box(`aa bb cc dd${L('f')}${L('g', '', 'width:90px')}${R('h')} ee ff gg`),
  // clear
  box(`aa${L('f')}bb${L('g', '', 'clear:left')}cc dd ee`), box(`aa${L('f')}bb${R('g', '', 'clear:left')}cc dd ee`), box(`aa${R('f')}bb${L('g', '', 'clear:both')}cc dd ee`),
  box(`${L('f')}aa${L('g', '', 'clear:left')}bb cc dd ee`), box(`<span>${L('f')}${L('g', '', 'clear:left')}</span>aa bb cc dd ee`), box(`aa${L('f')}bb${L('g', '', 'clear:right')}cc dd ee`),
  // 外の float・前の段落の float
  `<div class=l id=o></div>` + box(`aaaa${L('f')}bbb`), `<div class="l h" id=o></div>` + box(`aa bb${L('f')} cc dd ee`), `<div class="r h" id=o></div>` + box(`aa bb${L('f')} cc dd ee`, ''),
  `<div class="l w" id=o></div>` + box(`aaaaaa ${L('f')}bb`), box(`<p id=p style="margin:0">aa${L('f', 'h')}bb</p><p id=q style="margin:0">cc dd ee ff gg hh</p>`),
  box(`<div id=e style="margin:20px 0"></div>aa${L('f')}bb`), box(`<div id=e style="margin:20px 0"></div><span>${L('f')}</span>`), box(`<p id=p style="margin:10px 0">aa</p>${L('f')}<p id=q style="margin:10px 0">bb</p>`),
  box(`<p id=p style="margin:10px 0">aa</p><span>${L('f')}</span><p id=q style="margin:10px 0">bb</p>`), box(`<p id=p style="margin:10px 0">aa</p>bb${L('f')}cc<p id=q style="margin:10px 0">dd ee</p>`),
  // インラインの中のブロックの前後
  box(`<span>aa${L('f')}bb<div id=e>cc dd ee ff</div>gg${L('g')}hh</span>`), box(`<span>aa<div id=e>cc</div>${L('f')}bb cc</span>`), box(`<span>aaaaaaaa${L('f')}<div id=e>cc dd ee ff</div>gg</span>`),
  // 相対位置
  box(`aa${L('f', '', 'position:relative;left:5px;top:3px')}bb`), box(`<span style="position:relative;left:5px;top:3px">aa${L('f')}bb</span>`),
  box(`<div id=f class=l style="position:relative;left:5px;top:3px"></div>aa bb`),
  // 行が支柱より高くなり、下の float に掛かる
  box(`${L('f')}${L('g', '', 'clear:left;width:60px')}<b id=x class=b></b> <b id=y class=b></b>`), box(`${L('f', 'w')}${R('g', 'w')}<b id=x class=b></b> <b id=y class=b></b>`),
  box(`${L('f')}${L('g', '', 'clear:left;width:60px')}aa <b id=x class=b></b> bb`), box(`${L('f')}${L('g', '', 'clear:left;width:60px')}a <span id=x style="font-size:30px;line-height:30px">b</span> cc`),
  box(`${L('f')}${L('g', '', 'clear:left;width:50px')}aaa <b id=x class=b style="width:20px"></b>bb`), box(`aa${R('f')}<b id=x class=b></b>bb cc`),
  // 折り返さない
  box(`aaaa ${L('f')} bbbbbbbbbb`, 'width:100px;white-space:nowrap'), box(`aaaaaaaaaaaa ${R('f')} bbbb`, 'width:100px;white-space:nowrap'), box(`aa <span class=n>bbbb cccc ${R('f')} dd ee</span> ff`),
  box(`aa <span class=n>bbb${R('f')} dd</span> ff`), box(`X<span id=f style="float:left">X</span>`, 'width:20px;white-space:nowrap'), box(`aaaa\n${L('f')}bb\ncc dd`, 'width:100px;white-space:pre'),
  box(`aaaa bb  ${L('f')}cc dd`, 'width:100px;white-space:pre-wrap'), box(`aaaa bbbbb${L('f')}  cc dd`, 'width:100px;white-space:pre-wrap'),
  // 容器が折り返しを許さない行は float の下へ下がらない（文字の側だけが許さないなら下がる）
  ...['nowrap', 'pre', 'pre-wrap'].flatMap(ws => ['12345678', '12 45678', '1234 6789', '12345678<br>1', '<b id=x class=b></b>5678 0', '<b id=x class=b style="width:80px"></b>', '<span style="white-space:normal">1234 5678</span>',
    `12345${L('g')}678`].map(t => box(`${L('f')}${t}`, `width:100px;white-space:${ws}`))),
  box(`${L('f')}<span class=n>12345678</span>`), box(`${L('f')}<span class=n>1234 678</span> 9`),
  // 幅の無い float は横を塞がないが、後の float の上端と clear には効く
  box(`${L('f', '', 'width:0;height:20px')}${R('g', '', 'clear:left;width:0;height:50px')}<div id=e style="overflow:hidden;margin:0 -10px;height:10px"></div>`),
  box(`${L('f', '', 'width:0;height:20px')}aa bb cc dd`), box(`aaaaaaaaaaaa${L('f', '', 'width:0;height:20px')}<br>bb`, 'width:120px'), box(`${L('f', '', 'width:0;height:20px')}<div id=e style="clear:left">aa</div>`),
  // 原子と wbr
  box(`<b id=x class=b></b>${L('f')}<b id=y class=b></b>`), box(`<b id=x class=b></b>${L('f')}<b id=y class=b style="width:20px"></b>`), box(`aaaa<wbr>${L('f')}bbbbb`), box(`aaaa${L('f')}<wbr>bbbbb`),
  box(`aa<b id=x class=b></b>${R('f')}bb`, 'width:80px'),
  // 流れの外の箱の静的位置
  box(`aa${L('f')}<b id=x style="position:absolute;width:5px;height:5px"></b>bb`), box(`aa<b id=x style="position:absolute;width:5px;height:5px"></b>${L('f')}bb`),
  // タブは容器の内容の左端から数える
  box(`${L('f')}a\tb`, 'width:200px;white-space:pre;tab-size:4'), box(`<span>${L('f')}</span>a\tb`, 'width:200px;white-space:pre;tab-size:4'), box(`<span>${R('f')}</span>a\tb`, 'width:200px;white-space:pre;tab-size:4;direction:rtl'),
  // float を避けて置く箱: 余白は float に重なってよく、箱の辺だけが float に掛からない
  ...['margin:0 5px', 'margin:0 40px', 'margin:0 -5px', 'margin:0 auto', 'margin:0 auto 0 0', 'width:40px;margin:0 10px', 'width:40px;margin:0 auto', 'width:60px;margin-left:10px', 'width:90px;margin:0 5px', 'width:40px;margin-left:-10px',
    'width:40px;margin-left:auto', 'width:65px;margin-right:10px', 'padding:0 40px', 'padding:0 10%', 'min-width:75px', 'max-width:50px;margin:0 auto', 'width:50%;margin-left:5%'].flatMap(st => [L('f'), R('f'), L('f') + R('g')].map(fl => box(`${fl}<div id=e style="overflow:hidden;height:10px;${st}"></div>`))),
  ...['margin:0 5px', 'margin:0 -5px', 'width:40px;margin:0 10px', 'width:40px;margin:0 auto', 'width:65px;margin:0 10px', 'width:90px;margin:0 5px', 'width:40px;margin-right:auto'].flatMap(st => [L('f'), R('f'), L('f') + R('g')].map(fl => box(`${fl}<div id=e style="overflow:hidden;height:10px;${st}"></div>`, 'width:100px;direction:rtl'))),
  ...['', 'margin:0 5px', 'margin:0 auto', 'margin-left:auto'].flatMap(st => [L('f'), R('f'), L('f') + R('g')].map(fl => box(`${fl}<table id=t style="border-spacing:0;${st}"><tr><td style="padding:0">aa bb</table>`))),
  // 縮小して合わせる容器: float は行の横に並ぶ分だけ max-content に足す
  ...[`aaaa${L('f')}bb`, `${L('f')}aa bb`, `<span>${L('f')}aa bb</span>`, `aa${L('f')}${R('g')}bb`, `aa${L('f')}<br>${L('g')}bbb`, `aa${L('f')}${L('g', '', 'clear:left')}bb`, `aa${L('f')}${R('g', '', 'clear:left')}bb`,
    `${L('f')}${R('g')}`, `${L('f')}${L('g', '', 'clear:left')}`, `${L('f')}<p id=p style="margin:0">aa bb</p>`, `${L('f')}<p id=p style="margin:0">aa<br>bbbbbb</p>`,
    `${L('f')}<p id=p style="margin:0;overflow:hidden">aa bb</p>`, `${L('f')}${R('g')}<p id=p style="margin:0 10px">aa</p>`, `${L('f')}<p id=p style="margin:0;clear:left">aaaa</p>`, `aa bb<p id=p style="margin:0">aa</p>${L('f')}cc`,
    `${L('f')}<p id=p style="margin:0">${L('g')}aa</p>`, `${L('f')}<b id=x class=b></b>`, `<span>aa${L('f')}<div id=e>cc</div>dd</span>`, `${L('f', '', 'margin-left:-50px')}aa`, `aa ${L('f')}`, `${L('f')}<p id=p style="margin:0"></p>aa`,
    `${L('f')}<p id=p style="margin:0"></p><p id=q style="margin:0">aa</p>`, `${L('f')}<ul id=u style="margin:0;padding:0 0 0 10px"><li id=v style="display:block">aa bb</li><li style="display:block">aa bb cc</li></ul>`,
    `${L('f')}<table id=t style="border-spacing:0"><tr><td style="padding:0">aa</table>`, `${L('f')}<div id=e style="display:flex;margin:0 5px">aa</div>`].flatMap(inside => [box(inside, 'float:left'), box(inside, 'width:min-content')]),
];

const SPACE_HEAD = '<style>body{margin:0;width:200px;font:10px/10px Ahem}.l{float:left;width:30px;height:15px}.p{padding:0 10px}.n{white-space:nowrap}'
  + '.e{white-space:pre}.w{white-space:pre-wrap}.k{white-space:break-spaces}.i{white-space:pre-line}.s{float:left}.o{overflow:hidden}</style>';
const MODES = ['normal', 'nowrap', 'pre', 'pre-wrap', 'pre-line', 'break-spaces'];
const text = (mode, inside, style = 'width:60px', cls = '') => `<div id=d class="${cls}" style="white-space:${mode};${style}">${inside}</div>`;

const SPACES = [
  // 空白・タブ・改行の並び × white-space
  ...['aa bb cc', 'aa  bb  cc', '  aa bb', 'aa bb  ', 'aaaa   bb', 'aaaaaa bb', 'aaaaaa   bb', 'aa\nbb  \n cc', 'aa\n\n  bb\n', 'aa\tbb', '\taa', 'aaaa\t\tbb', 'aaaaaa\tbb',
    'aaaa \tbb', 'aaaa\t bb', 'aaaaaaaaa bb', 'aa          bb', '          bb', 'aa\u3000\u3000bb', 'aaaaa\u3000\u3000bb', 'aaaaaa\u3000bb', 'aa\u00a0\u00a0bb cc'].flatMap(t => MODES.map(m =>
      text(m, t, 'tab-size:4;width:60px', 'o'))),
  // 行の揃えと、行末の空白
  ...['aa bb  ', 'aa bb  cc', 'aaaaa   bb', 'aaaa  \nbb', 'aa  bb cc dd', 'aaa\u3000\u3000\u3000\u3000bb'].flatMap(t => MODES.flatMap(m =>
    ['text-align:right', 'text-align:center', 'text-align:justify', 'direction:rtl', 'text-align-last:justify'].map(a => text(m, t, 'width:60px;' + a)))),
  // 中身から決まる幅
  ...['aa bb  ', '  aa bb', 'aa   bbb', 'aa\nbbbb  \nc', 'aa\tbb', 'a\u3000\u3000b'].flatMap(t => MODES.flatMap(m =>
    ['width:max-content', 'width:min-content', 'float:left', 'width:0;overflow-wrap:anywhere', 'width:min-content;overflow-wrap:anywhere'].map(w => text(m, t, 'tab-size:4;' + w)))),
  // 要素の境目の空白: 畳む・保つの混ざり、行末の開始端・終了端
  ...['aa <span id=s class=p></span>', 'aa <span id=s class=p></span> ', 'aa <span id=s class=p> </span>', 'aa <span id=s class=p></span><span id=t class=p></span>',
    'aa <span id=s class=p> <span id=t class=p></span></span> ', 'aa <span id=s class=p></span> bbb', 'aa <span id=s class=p></span>bbb', 'aa <span id=s class=p>bbb</span>',
    'aaaa <span id=s class=p>bb</span> cc', 'aa <span id=s class=e>  </span> bb', 'aa <span id=s class=w>  </span> bb', 'aa <span id=s class=k>  </span> bb',
    '<span id=s class=w>aa  </span>  bb', '<span id=s class=w>aaaaa  </span>  bb', '<span id=s class=k>aaaaa  </span>  bb', '<span id=s class=n>aaaa bb</span> cc', 'aa <span id=s class=n>bbb cc</span> dd',
    'aa <span id=s class=n>bb</span> <span id=t class=n>cc</span> dd', 'aa<span id=s class=n> bbbb </span>cc', 'aa <span id=s class=e>\t</span> bb', 'aaaa<span id=s class=e>\t</span>bb', 'aaaaa <span id=s class=e>\t\t</span> bb',
    'aa <span id=s class=i>\n</span> bb', 'aa<span id=s class=e>\n</span>bb', 'aa <span id=s class=e>\n\n</span> bb', '<span id=s>aa </span><span id=t> bb</span> <u id=u> cc</u>'].flatMap(t =>
    ['', 'text-align:right', 'direction:rtl'].flatMap(a => [text('normal', t, 'tab-size:4;width:60px;' + a), text('normal', t, 'tab-size:4;width:max-content;' + a),
      text('normal', t, 'tab-size:4;width:min-content;' + a)])),
  // 折り返さない箱の末の空白の後ろは割れない・箱の末の空白は箱の中・改行の直後に閉じる箱は同じ行
  ...['aaaa<span id=s class=e>  </span><u id=u>bb</u>', 'aaaa<span id=s class=e>\t</span> <u id=u>bb</u>', 'aaaa<span id=s class=n> </span><u id=u>bb</u>', 'aaaa<span id=s class=n>b </span><u id=u>bb</u>',
    'aaaa<span id=s class=e>b </span><u id=u>bb</u>', 'aaaa<span id=s class=e>b-</span><u id=u>bb</u>', 'aaaa<span id=s class=n>\u3000</span><u id=u>bb</u>', 'aa <span id=s class=p>b </span><u id=u>cc</u>',
    'aa <span id=s class=p>b</span> <u id=u>cc</u>', 'aa<span id=s class=p><br></span><u id=u>bb</u>', 'aa<span id=s class=p>b<br></span><u id=u>bb</u>', 'aa<span id=s class=p>b<br></span> <u id=u>bb</u>',
    'aa<span id=s class=p>b<br></span>', 'aa<span id=s class=p>b<br><i id=i class=p></i></span><u id=u>bb</u>', 'aa<span id=s class="p e">\n</span><u id=u>bb</u>', 'aa<span id=s class="p e">b\n\n</span><u id=u>bb</u>',
    'aa<span id=s class=p></span> <u id=u>bbb</u>', 'aa<span id=s class=p></span><u id=u>bbb</u>', 'aa <span id=s class=p></span>', 'aa<span id=s class=p></span>', 'aa<span id=s class=p> </span><u id=u>bbb</u>',
    'aa <i id=s style="display:inline-block;width:20px"></i> <u id=u>bbb</u>'].flatMap(t => ['width:50px', 'width:60px', 'width:90px', 'width:60px;direction:rtl', 'width:200px;direction:rtl', 'width:max-content', 'width:min-content']
      .map(w => text('normal', t, 'tab-size:4;' + w))),
  // 両端揃えの機会: 空白・U+3000・和字
  ...['aa\u3000<u id=u>bb</u> <u id=v>cc</u>', 'aa\u3000\u3000<u id=u>bb</u>', '\u3000\u3000<u id=u>bb</u>', 'あ<u id=u>bb</u>', 'aa\u00a0<u id=u>bb</u>', 'aa <u id=u>bb  </u>', '<u id=u>aa</u> bb <u id=v>  </u>'].flatMap(t =>
    ['normal', 'pre-wrap', 'break-spaces'].flatMap(m => ['', 'direction:rtl;'].map(d => text(m, t, d + 'text-align-last:justify;width:200px')))),
  // break-spaces: 空白の 1 つ 1 つの後ろで折り返す
  ...['<span id=s>aa</span><span id=t>  </span><span id=u>bb</span>', '<span id=s>aaaaa</span><span id=t>  </span><span id=u>bb</span>', '<span id=s>aaaaaa</span><span id=t>  </span><span id=u>bb</span>',
    '<span id=s>aa bb</span><span id=t>cc  d</span><span id=u> e</span>', '<span id=s>aa bbb</span><span id=t> </span><span id=u>e</span>', 'a<wbr><span id=s>a</span><span id=t>\t</span><span id=u>\t\t</span>bb',
    '<span id=s>aaaaa</span><span id=t>\t</span>bb', '<span id=s>aa</span><span id=t>\u3000\u3000\u3000\u3000\u3000</span><span id=u>bb</span>', '<span id=s>aaaaaa</span><span id=t>\u3000</span><span id=u>bb</span>'].flatMap(t =>
    ['', 'text-align:right', 'overflow-wrap:anywhere', 'word-break:break-all', 'line-break:anywhere'].map(a => text('break-spaces', t, 'tab-size:4;width:60px;' + a))),
  // 字下げとタブ・float とタブ
  ...['pre', 'pre-wrap', 'break-spaces'].flatMap(m => [text(m, 'a\tb\n\tc', 'tab-size:4;text-indent:20px;width:100px'), text(m, '<i id=f class=l></i>a\tb\n\tc', 'tab-size:4;width:100px'),
    text(m, 'a\tb\n\tc', 'tab-size:25px;width:100px'), text(m, 'a\tb', 'tab-size:0;width:100px')]),
  // 字下げは縮小して合わせる幅に入る（% は 0）
  ...['aa bb cc', '<i id=f class=l></i>aa bb', 'aa<br>bb cc dd', '<p id=p style="margin:0">aa bb</p>cc', 'aa bb<p id=p style="margin:0">cc</p>dd ee'].flatMap(t =>
    ['20px', '-10px', '50%'].flatMap(i => ['max-content', 'min-content'].map(w => text('normal', t, `text-indent:${i};width:${w}`)))),
  // 右から左の分離の中の空白・ぶら下がらないタブの並び
  ...['x <span id=s dir=rtl> x </span> x', '<b id=b dir=rtl>x <u id=u dir=ltr> x </u> x</b>', 'aaaa <span id=s class=e>bb\tcc</span> dd', 'aa <span id=s class=e>\tbb\t</span> dd', 'aaaaa <span id=s class=e>\t\t</span> bb'].flatMap(t =>
    ['60px', '70px', '80px', '200px'].map(w => text('normal', t, 'tab-size:4;width:' + w))),
  // 要素の中のぶら下がる空白・負の余白で行の幅より右へ出た箱は、スクロールの範囲にどう入るか。何も指さない img は場所を取らない
  ...['pre-wrap', 'break-spaces', 'pre'].flatMap(m => ['aa<span id=s>       </span>bb', '<span id=s>aa       </span>bb', 'aa<span id=s class=p>       </span>bb', '<span id=s>aa<u id=u>       </u></span>', 'aa<span id=s>\t\t\t</span>bb'].map(t =>
    text(m, t, 'tab-size:4;width:60px', 'o'))),
  ...['aa<span id=s class=p>       </span>bb', 'aa<span id=s class=p>  </span>bbbb', 'aa<span id=s class=p>   </span> bbbb', 'aa<span id=s class=p>  <u id=u class=p> </u></span>bbbb', 'aa <span id=s class=p>bb </span>'].flatMap(t =>
    ['text-align:right', 'text-align:center', 'width:max-content', 'width:min-content'].map(a => text('pre-wrap', t, 'width:60px;' + a, 'o'))),
  text('nowrap', '<span id=s style="margin-right:-60px">aaaaaaaaaa</span>', 'width:50px', 'o'), text('pre-wrap', '<span id=s style="margin-right:-60px">aaaaaaaaaa</span>', 'width:50px', 'o'),
  ...['aa<img id=i>bb', 'aa <img id=i src=""> bb', '<img id=i>', 'aa<img id=i style="width:20px;height:5px">bb', '<img id=i style="display:block">aa'].map(t => text('normal', t)),
  // 揃えて折り返す（text-wrap: balance）
  ...['aa bb cc dd ee', 'aaaa bb cc ddd', 'aa bb<br>cc dd ee ff gg hh ii', 'aa <span id=s class=p>bb cc</span> dd ee', 'aa bb cc dd ee ff gg hh ii jj kk'].flatMap(t =>
    ['width:100px', 'width:110px', 'width:80px', 'width:100px;text-align:center', 'width:100px;text-indent:20px'].map(w => `<div id=d style="text-wrap:balance;${w}">${t}</div>`)),
  ...['aa bb cc dd ee ff gg', 'aaaa bb cc ddd ee f'].flatMap(t => [`<i id=f class=l></i><div id=d style="text-wrap:balance;width:120px">${t}</div>`,
    `<i id=f class=l style="height:5px"></i><div id=d style="text-wrap:balance;width:120px">${t}</div>`, `<div id=d style="text-wrap:balance;width:120px"><i id=f class=l></i>${t}</div>`]),
];

const ORDER_HEAD = '<style>body{margin:0;width:1000px;font:10px/10px Ahem}div{white-space:nowrap}.i{unicode-bidi:isolate}.o{unicode-bidi:isolate-override}'
  + '.e{unicode-bidi:embed}.v{unicode-bidi:bidi-override}.p{unicode-bidi:plaintext}.b{display:inline-block}</style>';
/** 入れ子の分離・埋め込み・上書きの中に、字（左から右・右から左・数字・記号）を並べた段落。乱数の種は決めてあり、字は段落の中で重ならない。 */
function mixed(count) {
  let seed = 20261226;
  const next = n => (seed = (seed * 1103515245 + 12345) & 0x7fffffff, (seed >> 8) % n);
  const kinds = ['i', 'i', 'i', 'o', 'e', 'v', 'p', 'b', ''], out = [];
  for (let k = 0; k < count; k++) {
    const pools = ['abcdefghijkl', 'אבגדהוזחטיכל', '123456789', '-+*!?'].map(p => [...p]);
    const inside = depth => {
      let t = '';
      for (let i = 0, n = 1 + next(4); i < n; i++) {
        if (depth < 3 && next(3) === 0) {
          const cls = kinds[next(kinds.length)];
          t += `<span${cls ? ' class=' + cls : ''} dir=${next(2) ? 'rtl' : 'ltr'}>${inside(depth + 1)}</span>`;
        } else for (let j = 0, m = 1 + next(3), pool = pools[next(4)]; j < m && pool.length; j++) t += pool.shift();
        if (next(4) === 0) t += ' ';
      }
      return t;
    };
    out.push(`<div dir=${next(2) ? 'rtl' : 'ltr'}>${inside(0)}</div>`);
  }
  return out;
}
const ORDERS = [
  // 分離の外側の数字と中の右から左の語は、段の高さが並んでも 1 続きに裏返さない
  ...['rtl', 'ltr'].flatMap(d => ['אב', 'aאב', 'אבb', 'aאבb', '1אב', 'אב2', '1אב2', '12'].flatMap(m => ['1', 'a', 'ג', '-'].flatMap(t => [
    `<div dir=${d}><span class=i>${m.replace('1', '3')}</span>${t}</div>`, `<div dir=${d}>${t}<span class=i>${m.replace('1', '3')}</span></div>`,
    `<div dir=${d}>${t}<span class=i>${m.replace('1', '3')}</span>4</div>`]))),
  ...['rtl', 'ltr'].flatMap(d => ['1&#x2067;אב&#x2069;2', '1&#x2066;3&#x2069;2', '1&#x2066;3', 'א&#x2069;1', '1&#x2067;אב&#x2066;c5&#x2067;ד&#x2069;&#x2069;6&#x2069;2', '1 &#x2068;ab&#x2069; 2 &#x2068;אב&#x2069; 3',
    '1<span class=i> אב </span>2', '1 <span class=i>אב</span> 2'].map(t => `<div dir=${d}>${t}</div>`)),
  ...mixed(500),
];

const CUT_HEAD = '<style>html{color-scheme:only light;background:white}body{margin:0;width:200px;font:10px/10px Ahem;color:blue}u{color:red;text-decoration:none}s{color:lime;text-decoration:none}'
  + '.e{overflow:hidden;white-space:nowrap;text-overflow:ellipsis}.a{display:inline-block;width:30px;height:10px;background:magenta;vertical-align:top}.p{padding:0 10px;background:yellow}'
  + '.f{float:right;width:30px;height:10px;background:cyan}</style>';
const cut = (inside, style = 'width:100px') => `<div class=e style="${style}">${inside}</div>`;
const CUTS = [
  // 文字・要素の境目・空白・原子・箱の端 × 向き × 幅
  ...['<u>aaaaaaaaaaaaaaa</u>', '<u>aaaa</u><s>bbbbbbbbbbbb</s>', '<u>aaaa</u> <s>bbbbbbbbb</s>', '<u>aaaa </u><s>bbbbbbbbb</s>', '<u>aaaa</u><s> bbbbbbbbb</s>', '<u>aaaa bbbb cccc dddd</u>',
    '<u>aaa</u> <s>bbb</s> <u>ccc</u> <s>ddd</s>', '<u>aaa</u><i class=a></i><s>bbbbbbbbb</s>', '<i class=a></i> <i class=a></i> <i class=a></i> <i class=a></i>', '<i class=a style="width:130px"></i><u>aa</u>',
    '<i class=a style="margin:0 5px"></i><i class=a style="margin:0 5px"></i><i class=a style="margin:0 5px"></i>', '<u class=p>aaa</u><s class=p>bbbbbbb</s>', '<u class=p>aaaaaaaa</u>', '<u class=p>aaaa <s class=p>bbbb</s></u>',
    '<u style="letter-spacing:5px">aaaaaaaaaa</u>', '<u style="word-spacing:5px">aa bb cc dd ee ff</u>', '<bdo dir=rtl><u>aaaa</u><s>bbbbbbbb</s></bdo>', '<bdo dir=ltr><u>aaaa</u><s>bbbbbbbb</s></bdo>',
    '<u>aa</u><bdo dir=rtl><s>bbbbb</s><u>cc</u></bdo><s>dddddd</s>', '<u>aa</u> <bdo dir=rtl><s>bbb</s> <u>ccc</u></bdo> <s>dddddd</s>'].flatMap(t =>
    ['', 'direction:rtl;'].flatMap(d => ['100px', '95px', '60px', '55px', '25px', '10px', '5px', '0'].map(w => cut(t, d + 'width:' + w)))),
  // 代わりの文字列
  ...['"XY"', '"X Y"', '""', '" X"', '"X "', '"X\\A  Y"', 'clip', 'inherit'].flatMap(m => ['', 'direction:rtl;'].flatMap(d => ['100px', '95px', '15px'].map(w => cut('<u>aaaa bbbbbbb</u><s>cc</s>', `${d}width:${w};text-overflow:${m.replaceAll('"', "'")}`)))),
  // 効く箱: overflow の値・余白・無名の行・途中で折り返す行・行ごと・float の横・揃え・字下げ・流れの外の箱・相対位置
  ...['overflow:clip', 'overflow:auto;scrollbar-width:none', 'overflow:visible', 'overflow-x:visible;overflow-y:clip', 'padding:0 20px', 'text-align:right', 'text-align:center', 'text-align:justify', 'text-indent:30px', 'text-indent:-30px',
    'white-space:pre', 'white-space:pre-wrap', 'white-space:normal', 'direction:rtl;text-align:left', 'text-overflow:clip', 'line-height:20px', 'display:inline-block', 'display:flex',
    'direction:rtl;padding:0 20px'].flatMap(st => ['<u>aaaaaaaaaaaaaa</u>', '<u>aa bbbbbbbbbbbb cc</u>', '<u>aaaaaa    </u>', '<u>aaaaaaaaaa</u>', '<u>aaaaaa</u><div><s>bbbbbbbbbbbb</s></div><u>cccccccccccc</u>', '<u>aaaaaaaaaaaaaa</u><br><s>bbb</s><br><s>cccccccccccc</s>',
    '<b class=f></b><u>aaaaaaaaaaaa</u>', '<u>aaa<b style="position:absolute;width:10px;height:5px;background:cyan"></b>aaaaaaaaaaaa</u>', '<u style="position:relative;left:10px">aaaaaaaaaaaaaa</u>',
    '<u style="font-size:20px;line-height:20px">aaaaaaa</u>'].map(t => cut(t, 'width:100px;' + st))),
  // 表のセル
  ...['<u>aaaaaaaaaaaaaa</u>', '<u>aaaa</u> <s>bbbbbbb</s>'].flatMap(t => ['', 'direction:rtl;'].map(d => `<div style="display:table;table-layout:fixed;width:100px">${cut(t, d + 'display:table-cell')}</div>`)),
  // 語の間を広げる書式は、切らない行でも同じ位置に描く
  ...['nowrap', 'normal', 'pre'].map(m => cut('<u style="word-spacing:5px">aa bb cc</u>', 'white-space:' + m)),
  // 最初の行の書式・縦書き
  ...['width:100px', 'width:100px;direction:rtl', 'width:95px;white-space:pre'].map(st => `<style>.e::first-line{letter-spacing:5px}</style>` + cut('<u>aaaaaaaaaaaaaaaa</u><br><u>aaaaaaaaaaaaaaaa</u>', st)),
  ...['vertical-rl', 'vertical-lr', 'sideways-lr'].flatMap(m => ['', 'direction:rtl;'].flatMap(d => ['<u>aaaaaaaaaaaaaa</u>', '<u>aaaa</u> <s>bbbbbbb</s>', '<u>aaa</u><i class=a style="width:10px;height:30px"></i><s>bbbbbbb</s>'].map(t => cut(t, `${d}height:80px;writing-mode:${m}`)))),
];

const DECOR_HEAD = '<style>html{color-scheme:only light;background:white;overflow:hidden}body{margin:0;width:200px;font:10px/10px Ahem;color:blue}u{color:red;text-decoration:none}s{color:lime;text-decoration:none}'
  + '.a{display:inline-block;width:20px;height:10px;background:magenta;vertical-align:top}.y{background:yellow}.c{background:cyan}ul,ol{margin:0;padding:0 0 0 40px}</style>';
const DECOR = [
  // ::first-line の背景は最初の行の書体の内容領域（行の高さでなく）を、行の中身の幅だけ塗る
  ...['', 'line-height:30px', 'line-height:5px', 'padding:10px', 'text-indent:20px', 'text-align:right', 'text-align:center', 'direction:rtl', 'width:50px', 'text-align:justify;width:55px'].flatMap(st =>
    ['aa bb cc', 'aa<br>bb', '<u style="font-size:20px">a</u> b', '<u style="padding:0 10px">a</u> b', 'aa<i class=a style="height:20px"></i>', 'aa  ', '<i class=a></i>', '<b style="float:left;width:20px;height:10px"></b>aa']
      .map(t => `<style>#d::first-line{background:cyan;color:transparent}</style><div id=d style="${st}">${t}</div>`)),
  '<style>#d::first-line{background:cyan;color:transparent}</style><div id=d><p style="margin:0;padding:10px">aa<br>b</p>cc</div>',
  ...['font-size:20px', 'font-size:5px', 'line-height:30px', 'font-size:20px;line-height:1', 'letter-spacing:5px'].flatMap(l => ['aa bb', '<u>a</u> b', '<u style="font-size:10px">a</u> b'].map(t =>
    `<style>#d::first-line{background:cyan;color:transparent;${l}}</style><div id=d>${t}</div>`)),
  // 縦の揃えと負の行間: 要素の背景は自分の文字と同じ所
  ...['10px', '5px', '20px', '40px'].flatMap(lh => ['top', 'bottom', 'text-top', 'text-bottom', 'middle', 'super', '5px', '-10px'].flatMap(v => [
    `<div style="font-size:20px;line-height:${lh};padding:20px 0"><span class=y style="vertical-align:${v}">a</span></div>`,
    `<div style="font-size:20px;line-height:${lh};padding:20px 0">a <span class=y style="vertical-align:${v}"><u>a</u></span> <span class=c>a</span></div>`,
    `<div style="font-size:20px;line-height:${lh};padding:20px 0">a <span class=y style="vertical-align:${v};font-size:10px;padding:5px 0"><u>aa</u></span> a</div>`,
    `<div style="font-size:10px;line-height:${lh};padding:20px 0">a <span class=y style="vertical-align:${v};font-size:20px">a<u style="vertical-align:${v}">a</u></span> a</div>`])),
  // ::first-letter の背景・浮動・余白と、引用符
  ...['background:yellow', 'background:linear-gradient(yellow 0 0)', 'background:yellow;font-size:20px', 'background:linear-gradient(yellow 0 0);font-size:20px;line-height:10px', 'float:left;background:yellow;font-size:20px;line-height:20px',
    'float:left;background:linear-gradient(yellow 0 0);padding:5px', 'background:yellow;padding:0 5px;margin:0 5px', 'float:right;background:yellow'].flatMap(l => ['aaa bb cc', '<u>a</u>bb', '<u>aa</u>', '(a) bb'].map(t =>
      `<style>#d::first-letter{color:transparent;${l}}</style><div id=d style="width:60px">${t}</div>`)),
  ...['<q>aa</q>', 'a<q>b<q>c</q></q>', '<q lang=ja>aa</q>', '<q style="quotes:none">aa</q>', '<q><u>a</u></q>b'].flatMap(t => ['', 'q::before{color:red}', 'q::before{content:none}', 'q::after{content:"xx";color:lime}', '#d::first-letter{color:red}', 'q{quotes:"ab" "c" "d" "e"}'].map(r =>
    `<style>${r}</style><div id=d>${t}</div>`)),
  // 効果を持つインラインの箱は、中の原子ごと掛かる
  ...['opacity:0', 'position:relative;z-index:-1', 'position:relative;left:10px', 'visibility:hidden', 'filter:opacity(0)'].flatMap(e => ['a<span style="E">b<i class=a></i>b</span>c', 'a<span style="E"><i class=a></i></span>c', 'a<span style="E"><b style="font-weight:400"><i class=a></i></b></span>c',
    'a<span style="E">b<i class=a style="float:left"></i></span>c', 'a<span style="E"><i class=a style="position:absolute"></i></span>c'].map(t => `<div style="background:yellow">${t.replace('E', e)}</div>`)),
  ...['position:absolute', 'position:fixed', 'position:absolute;display:block'].flatMap(p => ['ltr', 'rtl'].flatMap(d => ['left:10px', 'left:10px;top:10px', 'right:10px'].map(o =>
    `<div style="background:yellow;direction:${d};padding:10px 0">a<span style="position:relative;${o}"><b style="font-weight:400"><i class=a style="${p}"></i></b></span>c</div>`))),
  // 画像のマーカーと、行の無い項目
  ...['', 'list-style-position:inside'].flatMap(p => ['aa', '', '<div></div>', '<p style="margin:0">aa</p>', '<i class=a style="height:30px;vertical-align:baseline"></i>'].flatMap(t => ['10px', '30px', '5px'].map(lh =>
    `<ul style="line-height:${lh};${p};list-style-image:url(&quot;data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='13' height='15'%3E%3Crect width='13' height='15' fill='red'/%3E%3C/svg%3E&quot;)"><li class=y>${t}</li><li>bb</li></ul>`))),
  // 固有の大きさの無い画像・グラデーションのマーカー（書体の ascent の半分。Ahem 25px で 10px）
  ...['', 'list-style-position:inside', 'direction:rtl;padding:0 40px 0 0'].flatMap(p => ['linear-gradient(red 0 0)', "url(&quot;data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' style='background:red'/%3E&quot;)"].map(i =>
    `<ul style="font-size:25px;line-height:30px;${p};list-style-image:${i}"><li class=y><s style="font-size:10px;margin-left:${/inside/.test(p) ? 3 : 0}px">aa</s></li></ul>`)),
  // 行の中のリスト項目（inline list-item）: マーカーは箱の中の最初
  ...['inline list-item', 'inline flow-root list-item'].flatMap(d => ['a<span class=y style="D">bb</span>c', 'a<span class=y style="D">bb</span><span class=c style="D"><u>c</u></span>', 'aaaa aaaa <span class=y style="D">bb cc dd ee ff gg hh</span>', 'a<span class=y style="D;padding:0 10px"></span>c']
    .map(t => `<ol style="width:150px;list-style-position:inside;list-style-type:'xx'">${t.replaceAll('D', 'display:' + d)}</ol>`)),
];

const GROUPS = {
  floats: ['行の中の float と、横の文字の位置', FLOAT_HEAD, FLOATS],
  'white-space': ['空白・タブ・改行と、行末の空白の位置', SPACE_HEAD, SPACES],
  order: ['右から左の字・数字・分離を混ぜた行の、字の並び', ORDER_HEAD, ORDERS, 'order'],
  ellipsis: ['あふれた行の切り方（text-overflow）', CUT_HEAD, CUTS, 'colors'],
  decor: ['行の箱の飾り（::first-line・::first-letter・縦の揃え・引用符・マーカー・効果）', DECOR_HEAD, DECOR, 'colors'],
};
const FORMS = {
  measure: '#id と行ごとの x,y,幅,高さ、%id とスクロールの範囲の幅,高さ、文字の続きごとの左上（文書の順。空白は飛ばす）',
  order: '見える字を左から描いた順に',
  colors: '描いた 200×100 の 5px おきの色（x = 2, 7, …、y = 5, 15, …。行は / で切り、末の白は除く）。r u の字・g s の字・b 容器の字・m 原子・y 箱の背景・c float と流れの外の箱',
};

const RIG = `
  globalThis.measure = html => {
    const host = document.getElementById('host');
    host.innerHTML = html;
    const n = v => { const u = Math.round(v * 64) / 64; return String(u === 0 ? 0 : u); }, out = [];
    const walk = document.createTreeWalker(host, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT);
    while (walk.nextNode()) {
      const k = walk.currentNode;
      if (k.nodeType === 1) {
        if (!k.id) continue;
        out.push('#' + k.id + ' ' + [...k.getClientRects()].map(r => [r.left, r.top, r.width, r.height].map(n).join(',')).join(';'));
        if (k.classList.contains('o')) out.push('%' + k.id + ' ' + k.scrollWidth + ',' + k.scrollHeight);
      } else {
        const g = document.createRange();
        let row = null;
        const flush = () => { if (row) out.push(JSON.stringify(row.s) + ' ' + n(row.x) + ',' + n(row.y)); row = null; };
        for (let i = 0; i < k.data.length; i++) {
          const c = k.data[i];
          if (c === ' ' || c === '\\n' || c === '\\t') { if (row && row.gap === undefined) row.gap = true; continue; }
          g.setStart(k, i); g.setEnd(k, i + 1);
          const r = g.getClientRects()[0];
          if (!r) continue;
          if (row && !row.gap && row.y === r.top && Math.abs(row.right - r.left) < 0.05) { row.s += c; row.right = r.right; }
          else { flush(); row = { s: c, x: r.left, y: r.top, right: r.right }; }
        }
        flush();
      }
    }
    return out.join(' ');
  };
  /** 見える字を、左から描いた順に。 */
  globalThis.order = html => {
    const host = document.getElementById('host'), found = [];
    host.innerHTML = html;
    const walk = document.createTreeWalker(host, NodeFilter.SHOW_TEXT);
    while (walk.nextNode()) {
      for (let i = 0; i < walk.currentNode.data.length; i++) {
        const c = walk.currentNode.data[i], g = document.createRange();
        if (c === ' ' || c >= '\\u2066' && c <= '\\u2069') continue;
        g.setStart(walk.currentNode, i); g.setEnd(walk.currentNode, i + 1);
        found.push([g.getBoundingClientRect().left, c]);
      }
    }
    return JSON.stringify(found.sort((a, b) => a[0] - b[0]).map(f => f[1]).join(''));
  };
  globalThis.show = html => { document.getElementById('host').innerHTML = html; };
  globalThis.colors = async png => {
    const i = new Image(), c = document.createElement('canvas'), g = c.getContext('2d');
    i.src = 'data:image/png;base64,' + png;
    await i.decode();
    c.width = i.width; c.height = i.height;
    g.drawImage(i, 0, 0);
    const names = { 'ff0000': 'r', '00ff00': 'g', '0000ff': 'b', 'ff00ff': 'm', 'ffff00': 'y', '00ffff': 'c', 'ffffff': '.' }, rows = [];
    for (let y = 5; y < i.height; y += 10) {
      const d = g.getImageData(0, y, i.width, 1).data;
      let s = '';
      for (let x = 2; x < i.width; x += 5) s += names[[0, 1, 2].map(k => d[4 * x + k].toString(16).padStart(2, '0')).join('')] ?? '?';
      rows.push(s.replace(/\\.+$/, ''));
    }
    return JSON.stringify(rows.join('/').replace(/\\/+$/, ''));
  };
`;
/** 画面を撮って色を読む。 */
async function shoot(tab, html) {
  await tab.js(`show(${JSON.stringify(html)})`);
  const { data } = await tab.send('Page.captureScreenshot', { format: 'png', clip: { x: 0, y: 0, width: 200, height: 100, scale: 1 } });
  return tab.js(`colors(${JSON.stringify(data)})`);
}

const names = process.argv[2] ? [process.argv[2]] : Object.keys(GROUPS);
await chromePages(chrome, 1, async tab => {
  await tab.send('Page.enable');
  await tab.send('Emulation.setDeviceMetricsOverride', { width: 400, height: 300, deviceScaleFactor: 1, mobile: false });
  const version = (await tab.js('navigator.userAgent')).match(/Chrome\/(\d+)/)[1];
  for (const name of names) {
    const [title, head, cases, form = 'measure'] = GROUPS[name];
    await tab.js(`document.open(); document.write(${JSON.stringify('<!DOCTYPE html>' + head + '<body><div id=host></div>')}); document.close(); (async () => { ${RIG}
      const f = new FontFace('Ahem', Uint8Array.from(atob('${ahem}'), c => c.charCodeAt(0))); await f.load(); document.fonts.add(f); await document.fonts.ready; })()`);
    const rows = [];
    for (const html of new Set(cases)) rows.push(JSON.stringify(html) + ' => ' + await (form === 'colors' ? shoot(tab, html) : tab.js(`${form}(${JSON.stringify(html)})`)));
    writeFileSync(`core/src/test/resources/chrome_comparison/inline/${name}.txt`, `# ${title}の、Chrome ${version} の結果（BX-345。書体は Ahem 10px、body の幅 200px）。生成物（node scripts/chrome-recordings/inline-chrome.mjs ${name}）。\n`
      + `# 行: HTML（JSON の文字列） => ${FORMS[form]}\n# head ` + head + '\n' + rows.join('\n') + '\n');
    console.log(name + ': ' + rows.length + ' 行');
  }
});
