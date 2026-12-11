// Chrome で「記録した入力を同じ時刻で再生し、時刻ごとの状態と画素が毎回同じか」を方式ごとに試す。
//   node replay.js <realtime|fakeclock|seek|virtual|beginframe> <base|fork|common> [runs=3] [chromePath] [extraArgs...]
//   seek = fakeclock ＋ Web Animations API: 偽の時計の各フレームで document.getAnimations() を pause し、各アニメーションを最初に見えた偽の時刻からの経過に置く（2026-12-04）
//   common = :core と共通の機能だけ（プログラムからのスムーズスクロールを除く）。commonfont = common ＋ 環境変数 PX_FONT の書体を Web フォントで全部の文字に使う。
//   PNG_DIR を渡すと、1 回目の再生の各標本の画面を <PNG_DIR>/<t>.png に書く（OS をまたいだ画素の比較用）。beginframe は chrome-headless-shell と --deterministic-mode を渡す
// 出力: 1 行の JSON（各回の標本と、回の間で食い違った標本の数）
const http=require('http'),fs=require('fs'),path=require('path'),cp=require('child_process'),os=require('os'),crypto=require('crypto');
const [,, mode='virtual', variant='base', runsArg='3', chromeArg, ...extra] = process.argv;
const CHROME = chromeArg && chromeArg!=='-' ? chromeArg : 'C:/Program Files/Google/Chrome/Application/chrome.exe';
// 環境変数 PAGE=pupil で瞳孔の頁（pupil.html。版は第 2 引数をそのまま ?v= に渡す）。SCRIPT=central は中心の例の台本（200 ms に光を押すだけ）
const PUPIL=process.env.PAGE==='pupil';
const PAGE=fs.readFileSync(path.join(__dirname,PUPIL?'pupil.html':'page.html'),'utf8');
const LOG=!PUPIL?[{t:200,type:'move',x:140,y:100},{t:700,type:'click',x:100,y:240},{t:1500,type:'move',x:500,y:560},{t:1600,type:'wheel',x:190,y:400,dy:200}]
  :process.env.SCRIPT==='central'?[{t:200,type:'click',x:120,y:270}]
  // SCRIPT=hold: 200 ms に光を押し、500 ms に止めるボタンを押し、1000 ms にもう一度押す（版 hold・holdbug）
  :process.env.SCRIPT==='hold'?[{t:200,type:'click',x:120,y:270},{t:500,type:'click',x:260,y:270},{t:1000,type:'click',x:260,y:270}]
  // SCRIPT=toggle: 光を 700 ms に点け、OFF_AT ms に消す（入力の時刻の掃引。sweep.js）。FINE=1 で、標本の間の入力をその時刻まで時計を進めてから渡す
  :process.env.SCRIPT==='toggle'?[{t:200,type:'move',x:200,y:130},{t:700,type:'click',x:120,y:270},{t:+process.env.OFF_AT,type:'click',x:120,y:270},{t:2000,type:'wheel',x:570,y:140,dy:200}].filter(e=>e.type!=='wheel'||process.env.NOWHEEL!=='1') // NOWHEEL=1: ホイールを除く（スクロールの揺れを分けて見る）
  :[{t:200,type:'move',x:200,y:130},{t:700,type:'click',x:120,y:270},{t:2000,type:'wheel',x:570,y:140,dy:200}];
const BF=mode==='beginframe'||mode==='beginframeack'; // beginframeack = beginframe ＋ 入力をページが処理し終えたのを確かめてからフレームを進める（2026-12-09）
const STEP=+(process.env.STEP||50), END=+(process.env.END||2500), SHOTS=process.env.SHOTS!=='0';
const FAKE=`(()=>{let now=0;const RD=Date,D0=1700000000000;const timers=[];let id=1,rafs=[],rid=1,nextFrame=16;
class FD extends RD{constructor(...a){if(a.length)super(...a);else super(D0+now);}static now(){return D0+now;}}
window.Date=FD;Object.defineProperty(performance,'now',{value:()=>now});
window.setTimeout=(f,ms=0,...a)=>{const i=id++;timers.push({i,at:now+Math.max(0,+ms||0),f:()=>f(...a)});return i;};
window.clearTimeout=i=>{const k=timers.findIndex(x=>x.i===i);if(k>=0)timers.splice(k,1);};
window.requestAnimationFrame=f=>{const i=rid++;rafs.push({i,f});return i;};
window.cancelAnimationFrame=i=>{rafs=rafs.filter(r=>r.i!==i);};
const SEEK=__SEEK__;const seekAll=()=>{if(!SEEK)return;for(const a of document.getAnimations()){if(a.__t0===undefined){a.pause();a.__t0=now;}a.currentTime=now-a.__t0;}};
window.__clock={runFor(ms){const end=now+ms;for(;;){const nt=timers.length?Math.min(...timers.map(x=>x.at)):Infinity;const n=Math.min(nt,nextFrame);if(n>end)break;now=n;
 if(n===nt){const k=timers.findIndex(x=>x.at===nt);timers.splice(k,1)[0].f();}else{nextFrame+=16;seekAll();const rs=rafs;rafs=[];for(const r of rs)r.f(now);}}now=end;seekAll();}};})();`;
// TRACE=1（2026-12-11。第 3 章の確認）: 頁の中で、本物の rAF の各フレームの document.timeline の時刻、入力・アニメーションの事象、
// class の書き換え（タイマーの発火）を、そのときのフレームの数・timeline の時刻・頁の performance.now（偽の時計の方式では偽の時刻）と一緒に記録する。
// 標本ごとに Date の絶対値・timeline の時刻・各アニメーションの startTime・currentTime も採る。BeginFrame の方式は各フレームの hasDamage も残す。
// 偽の時計より先に入れるので、本物の rAF と performance.now を握っている。記録は DUMP と同じ名前の .trace に書く
const TRACE=process.env.TRACE==='1';
const TRACE_JS=`(()=>{const raf=window.requestAnimationFrame.bind(window),rpn=performance.now.bind(performance);
const T=window.__trace={frames:[],ev:[]};
const at=()=>({tl:document.timeline.currentTime,f:T.frames.length,pn:performance.now(),real:rpn()});
(function fr(){T.frames.push(document.timeline.currentTime);raf(fr);})();
const id=e=>e&&e.id||(e&&e.nodeName)||'?';
for(const k of ['mouseover','mousedown','click','wheel'])window.addEventListener(k,e=>T.ev.push({k,id:id(e.target),...at()}),true);
for(const k of ['animationstart','animationiteration','animationend','animationcancel','transitionrun','transitionstart','transitionend','transitioncancel'])
  window.addEventListener(k,e=>T.ev.push({k,id:id(e.target),n:e.animationName||e.propertyName,el:e.elapsedTime,
    st:(e.target.getAnimations?e.target.getAnimations().map(a=>a.startTime):null),...at()}),true);
new MutationObserver(ms=>{for(const m of ms)T.ev.push({k:'class',id:id(m.target),v:m.target.className,...at()});})
  .observe(document,{subtree:true,attributes:true,attributeFilter:['class']});
window.__traceProbe=()=>({dateAbs:Date.now(),tl:document.timeline.currentTime,f:T.frames.length,
  anims:document.getAnimations().map(a=>({id:id(a.effect&&a.effect.target),n:a.animationName||a.transitionProperty,st:a.startTime,ct:a.currentTime,ps:a.playState,t0:a.__t0}))});})();`;
const sleep=ms=>new Promise(r=>setTimeout(r,ms));
const sha=s=>crypto.createHash('sha1').update(s).digest('hex').slice(0,10);
let runIndex=0, lastPng=null;

async function session(url){
  const dbg=9300+Math.floor(Math.random()*600);
  const prof=fs.mkdtempSync(path.join(os.tmpdir(),'pxc-'));
  const args=['--no-first-run','--user-data-dir='+prof,'--window-size=800,600','--remote-debugging-port='+dbg,'--remote-allow-origins=*','--hide-scrollbars',...extra];
  if(!extra.some(a=>a.startsWith('--headless'))&&!/headless-shell/.test(CHROME))args.unshift('--headless=new');
  args.push('about:blank');
  const child=cp.spawn(CHROME,args,{stdio:'ignore'});
  let tabs;for(let i=0;i<75;i++){try{tabs=await(await fetch(`http://127.0.0.1:${dbg}/json`)).json();if(tabs.find(t=>t.type==='page'))break;}catch(e){}await sleep(200);}
  let tab=tabs.find(t=>t.type==='page');
  if(BF){ // BeginFrame 制御つきのタブを作る（ブラウザ側の口から）
    const ver=await(await fetch(`http://127.0.0.1:${dbg}/json/version`)).json();const bws=new WebSocket(ver.webSocketDebuggerUrl);await new Promise(r=>bws.onopen=r);
    const tid=await new Promise(r=>{bws.onmessage=m=>{const o=JSON.parse(m.data);if(o.id===1)r(o.result&&o.result.targetId||JSON.stringify(o));};bws.send(JSON.stringify({id:1,method:'Target.createTarget',params:{url:'about:blank',enableBeginFrameControl:true}}));});
    for(let i=0;i<50;i++){tabs=await(await fetch(`http://127.0.0.1:${dbg}/json`)).json();tab=tabs.find(t=>t.id===tid);if(tab)break;await sleep(100);}
    if(!tab)throw new Error('no begin-frame target: '+tid);
  }
  const ws=new WebSocket(tab.webSocketDebuggerUrl);await new Promise(r=>ws.onopen=r);
  let id=0;const pend=new Map(),waiters=[];
  ws.onmessage=m=>{const o=JSON.parse(m.data);if(o.id&&pend.has(o.id)){pend.get(o.id)(o);pend.delete(o.id);}else if(o.method){for(const w of waiters.splice(0))(w.m===o.method?w.r(o.params):waiters.push(w));}};
  const send=(method,params={},timeout=60000)=>new Promise(r=>{const i=++id;const to=setTimeout(()=>{pend.delete(i);r({timeout:true});},timeout);pend.set(i,o=>{clearTimeout(to);r(o);});ws.send(JSON.stringify({id:i,method,params}));});
  const on=(m,timeout=60000)=>new Promise(r=>{const to=setTimeout(()=>r({timeout:true}),timeout);waiters.push({m,r:p=>{clearTimeout(to);r(p);}});});
  const close=()=>{try{ws.close();}catch(e){}child.kill();};
  return {send,on,close,url};
}
async function input(s,ev,tsSec){
  if(ev.type==='move')return s.send('Input.dispatchMouseEvent',{type:'mouseMoved',x:ev.x,y:ev.y,timestamp:tsSec});
  if(ev.type==='click'){await s.send('Input.dispatchMouseEvent',{type:'mousePressed',x:ev.x,y:ev.y,button:'left',clickCount:1,timestamp:tsSec});
    return s.send('Input.dispatchMouseEvent',{type:'mouseReleased',x:ev.x,y:ev.y,button:'left',clickCount:1,timestamp:tsSec});}
  if(ev.type==='wheel')return s.send('Input.dispatchMouseEvent',{type:'mouseWheel',x:ev.x,y:ev.y,deltaX:0,deltaY:ev.dy,timestamp:tsSec});
}
const probe=async s=>{const o=await s.send('Runtime.evaluate',{expression:TRACE?'JSON.stringify(Object.assign(__probe(),{x:__traceProbe()}))':'JSON.stringify(__probe())',returnByValue:true});return o.timeout?{timeout:true}:JSON.parse(o.result.result.value);};
const shot=async(s,frame)=>{if(!SHOTS)return null;
  if(frame){const o=await s.send('HeadlessExperimental.beginFrame',{frameTimeTicks:frame.ticks,interval:frame.interval,screenshot:{format:'png'}},10000);
    if(o.timeout)return 'TIMEOUT';if(o.error)return 'ERR:'+o.error.message;return o.result.screenshotData?sha(o.result.screenshotData):'nodamage';}
  const o=await s.send('Page.captureScreenshot',{format:'png'},5000);if(o.timeout)return 'TIMEOUT';if(o.error)return 'ERR:'+o.error.message;
  if(process.env.PNG_ALL){fs.mkdirSync(process.env.PNG_ALL,{recursive:true});fs.writeFileSync(path.join(process.env.PNG_ALL,`r${runIndex}-${shotT}.png`),Buffer.from(o.result.data,'base64'));}
  return sha(o.result.data);};
let shotT=0; // PNG_ALL: 各回の各標本の画面を r<回>-<t>.png に書く（realtime 以外の非 BeginFrame の方式）

async function run(port){
  const s=await session(PUPIL?`http://127.0.0.1:${port}/?v=${encodeURIComponent(variant)}${process.env.PX_FONT?'&font':''}`
    :`http://127.0.0.1:${port}/${variant==='fork'?'?fork':variant==='common'?'?common':variant==='commonfont'?'?common&font':''}`);
  const samples=[];const wall0=Date.now();
  await s.send('Page.enable');await s.send('Runtime.enable');
  if(TRACE)await s.send('Page.addScriptToEvaluateOnNewDocument',{source:TRACE_JS});
  const bfLog=[];
  if(mode==='fakeclock'||mode==='seek')await s.send('Page.addScriptToEvaluateOnNewDocument',{source:FAKE.replace('__SEEK__',String(mode==='seek'))});
  if(mode==='beginframeack')await s.send('Page.addScriptToEvaluateOnNewDocument',{source:"document.addEventListener('click',()=>{window.__nc=(window.__nc||0)+1;},true)"});
  const FINE=process.env.FINE==='1';
  const due=t=>LOG.filter(e=>e.t<=t&&e.t>t-STEP&&(!FINE||e.t===t)); // 入力はその時刻以後の最初の標本の直後に渡す（STEP が入力の時刻を割り切らないとき）
  if(mode==='realtime'||mode==='fakeclock'||mode==='seek'){
    const load=s.on('Page.loadEventFired');await s.send('Page.navigate',{url:s.url});await load;await sleep(300);
    const start=Date.now();
    for(let t=0;t<=END;t+=STEP){
      if(mode==='realtime'){const w=start+t-Date.now();if(w>0)await sleep(w);}
      else if(FINE&&t>0){let cur=t-STEP;for(const e of LOG.filter(e=>e.t>t-STEP&&e.t<t).sort((a,b)=>a.t-b.t)){await s.send('Runtime.evaluate',{expression:`__clock.runFor(${e.t-cur})`});cur=e.t;await input(s,e);}
        await s.send('Runtime.evaluate',{expression:`__clock.runFor(${t-cur})`});}
      else if(t>0||mode==='seek')await s.send('Runtime.evaluate',{expression:`__clock.runFor(${t>0?STEP:0})`});
      const p=await probe(s);shotT=t;const h=mode==='realtime'&&process.env.REALSHOT!=='1'?null:await shot(s);samples.push({t,p,h,late:mode==='realtime'?Date.now()-start-t:undefined});
      for(const e of due(t))await input(s,e);
    }
  } else if(mode==='virtual'){
    await s.send('Emulation.setVirtualTimePolicy',{policy:'pause'});
    const exp0=s.on('Emulation.virtualTimeBudgetExpired');
    await s.send('Page.navigate',{url:s.url});
    await s.send('Emulation.setVirtualTimePolicy',{policy:'pauseIfNetworkFetchesPending',budget:300});await exp0;
    for(let t=0;t<=END;t+=STEP){
      if(t>0){const ex=s.on('Emulation.virtualTimeBudgetExpired');const r=await s.send('Emulation.setVirtualTimePolicy',{policy:'advance',budget:STEP});if(r.error)throw new Error(r.error.message);await ex;}
      const p=await probe(s);const h=await shot(s);samples.push({t,p,h});
      for(const e of due(t))await input(s,e);
    }
  } else if(BF){
    // chrome-headless-shell --deterministic-mode: 仮想時間を 16ms 刻みで進め、その時刻で 1 frame を明示的に出す。
    // frameTimeTicks は仮想時間の基準＋経過（ずらすと CSS animation が止まる）。入力は frame を待つので await せずに frame を出す。
    let vt=0,base=null;
    const frame=async(d,shotIt)=>{const r=await s.send('Emulation.setVirtualTimePolicy',{policy:'advance',budget:d});vt+=d;base=r.result.virtualTimeTicksBase;
      const o=await s.send('HeadlessExperimental.beginFrame',{frameTimeTicks:base+vt,interval:16,screenshot:shotIt&&SHOTS?{format:'png'}:undefined});
      if(TRACE)bfLog.push({vt,d,dmg:o.result?!!o.result.hasDamage:null});
      if(o.timeout)return 'TIMEOUT';if(o.error)return 'ERR:'+o.error.message;lastPng=o.result.screenshotData||null;return o.result.screenshotData?sha(o.result.screenshotData):(shotIt?'nodamage':null);};
    await s.send('Emulation.setVirtualTimePolicy',{policy:'pause'});
    await s.send('Page.navigate',{url:s.url});
    // 頁の script と Web フォントの読み込みが終わるまで進める
    for(let k=0;k<200;k++){await frame(16,false);const o=await s.send('Runtime.evaluate',{expression:"typeof __probe==='function'&&document.fonts.status==='loaded'",returnByValue:true});if(o.result.result.value===true)break;}
    for(let k=0;k<19;k++)await frame(16,false); // 読み込み後 ~300ms（他の方式と揃える）
    let pendingInputs=[],clicks=0;
    for(let t=0;t<=END;t+=STEP){
      let h=null;
      if(t>0){for(let k=0;k<STEP;){const d=Math.min(16,STEP-k);k+=d;h=await frame(d,k>=STEP);await Promise.all(pendingInputs);pendingInputs=[];}}
      else h=await frame(1,true);
      const p=await probe(s);samples.push({t,p,h});
      if(process.env.PNG_DIR&&runIndex===0&&lastPng){fs.mkdirSync(process.env.PNG_DIR,{recursive:true});fs.writeFileSync(path.join(process.env.PNG_DIR,t+'.png'),Buffer.from(lastPng,'base64'));}
      for(const e of due(t)){pendingInputs.push(input(s,e));
        if(mode==='beginframeack'&&e.type==='click'){ // ページの click が走るまで、実時間で待つ（フレームは進めない）
          clicks++;for(let k=0;k<2500;k++){const o=await s.send('Runtime.evaluate',{expression:'window.__nc|0',returnByValue:true},5000);if(o.result&&o.result.result&&o.result.result.value>=clicks)break;await sleep(2);}}}
    }
  }
  let trace=null;
  if(TRACE){const o=await s.send('Runtime.evaluate',{expression:'JSON.stringify(__trace)',returnByValue:true},20000);
    trace=o.timeout||!o.result||!o.result.result?null:JSON.parse(o.result.result.value);if(trace)trace.bf=bfLog;}
  s.close();runIndex++;return {samples,wallMs:Date.now()-wall0,trace};
}

const srv=http.createServer((q,r)=>{
  if(q.url.startsWith('/font.ttf')&&process.env.PX_FONT){r.setHeader('Content-Type','font/ttf');r.end(fs.readFileSync(process.env.PX_FONT));return;}
  r.setHeader('Content-Type','text/html');r.end(PAGE);}).listen(0,async()=>{
  const port=srv.address().port;const runs=[];
  try{for(let i=0;i<+runsArg;i++)runs.push(await run(port));}catch(e){console.log(JSON.stringify({mode,variant,error:String(e.stack||e)}));srv.close();process.exit(1);}
  const fields=Object.keys(runs[0].samples[0].p||{}).concat(['shot']);const diff={};
  for(const f of fields)diff[f]=0;
  for(let k=0;k<runs[0].samples.length;k++){for(const f of fields){const v=r=>f==='shot'?r.samples[k]?.h:JSON.stringify(r.samples[k]?.p?.[f]);const a=v(runs[0]);if(runs.some(r=>v(r)!==a))diff[f]++;}}
  const pick=ts=>Object.fromEntries(ts.map(t=>[t,runs.map(r=>{const s=r.samples.find(x=>x.t===t);return s&&{...s.p,shot:s.h,late:s.late};})]));
  const scrollRuns=runs.map(r=>r.samples.filter(x=>x.t>=700&&x.t<=1100).map(x=>x.p.scroll).join(','));const groups={};for(const k of scrollRuns)groups[k]=(groups[k]||0)+1;
  const runKeys=runs.map(r=>sha(JSON.stringify(r.samples.map(x=>[x.t,{...x.p,perf:0},x.h]))));
  console.log(JSON.stringify({runKeys,scrollGroups:groups,perfExample:runs.map(r=>r.samples[5].p.perf),
  mode,variant,chrome:CHROME,extra,samples:runs[0].samples.length,mismatchedSamplesByField:diff,wallMs:runs.map(r=>r.wallMs),at:pick((process.env.AT||'250,400,900,1700').split(',').map(Number))}));
  if(process.env.DUMP)fs.writeFileSync(process.env.DUMP,JSON.stringify(runs.map(r=>r.samples))); // 各回の全標本（食い違いの調べ用）
  if(process.env.DUMP&&TRACE)fs.writeFileSync(process.env.DUMP+'.trace',JSON.stringify(runs.map(r=>r.trace)));
  srv.close();process.exit(0);
});
