// node shoot.js <template.html> <out.png> <mode> [width height]
const {chromium}=require('playwright');const fs=require('fs');const path=require('path');
(async()=>{const [tpl,out,mode,w,h,auto]=process.argv.slice(2);
const mark=fs.readFileSync(path.join(__dirname,'kaon-mark.svg'),'utf8');
const html=fs.readFileSync(tpl,'utf8').replace('__MODE__',mode).split('__MARK__').join(mark);
const tmp=path.join(__dirname,'_r.html');fs.writeFileSync(tmp,html);
const b=await chromium.launch();const p=await b.newPage({viewport:{width:+(w||2000),height:+(h||1280)},deviceScaleFactor:1});
await p.goto('file://'+tmp,{waitUntil:'networkidle'});await p.evaluate(()=>document.fonts.ready);
if(auto){const el=await p.$('.frame');await el.screenshot({path:out,omitBackground:true});}else await p.screenshot({path:out,omitBackground:true});await b.close();})();
