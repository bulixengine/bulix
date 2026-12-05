// replay.js の一括の結果（c[AB]<n>.json）から、主な軌跡と違う回があった一括と、その一括の中で食い違った項目を出す
const fs=require('fs');const main=process.argv[2]; // 主な軌跡の鍵（runKeys の多数派）
for(const f of fs.readdirSync('.').filter(f=>/^c[AB]\d+\.json$/.test(f))){
  const o=JSON.parse(fs.readFileSync(f,'utf8')||'{}');
  if(o.error){console.log(f,'ERROR',o.error.slice(0,100));continue;}
  const m=Object.entries(o.mismatchedSamplesByField).filter(([k,v])=>v&&k!=='perf');
  if(m.length||o.runKeys.some(k=>k!==main))console.log(f,JSON.stringify(m),o.runKeys.join(','));
}
