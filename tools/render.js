const {chromium}=require('playwright');const fs=require('fs');
(async()=>{const b=await chromium.launch();const p=await b.newPage();
const svg=fs.readFileSync(process.argv[2],'utf8');
const sizes={mdpi:48,hdpi:72,xhdpi:96,xxhdpi:144,xxxhdpi:192};
for(const [d,s] of Object.entries(sizes)){
 for(const round of [false,true]){
  // legacy icon: crop the 108 canvas to the central 72dp (adaptive safe region) scaled to s
  const html=`<html><body style="margin:0;background:transparent"><div style="width:${s}px;height:${s}px;overflow:hidden;${round?'border-radius:50%':'border-radius:'+Math.round(s*0.22)+'px'}"><div style="width:${s*108/72}px;height:${s*108/72}px;margin:${-s*18/72}px 0 0 ${-s*18/72}px">${svg.replace('width="108" height="108"','width="100%" height="100%"')}</div></div></body></html>`;
  await p.setViewportSize({width:s,height:s});await p.setContent(html);
  await p.screenshot({path:`${process.argv[3]}/mipmap-${d}/ic_launcher${round?'_round':''}.png`,omitBackground:true});
 }}
await p.setViewportSize({width:512,height:512});
await p.setContent(`<html><body style="margin:0"><div style="width:512px;height:512px">${svg.replace('width="108" height="108"','width="100%" height="100%"')}</div></body></html>`);
await p.screenshot({path:process.argv[4]});
await b.close();})();
