const {chromium}=require('playwright');const fs=require('fs');
const mark=fs.readFileSync(__dirname+'/kaon-mark.svg','utf8');
const star='<svg viewBox="0 0 24 24" fill="none" stroke="#fff" stroke-width="1.5" stroke-linejoin="round"><path d="M12 2.8l2.8 5.7 6.3.9-4.55 4.43 1.07 6.27L12 17.1l-5.62 2.95 1.07-6.27L2.9 9.4l6.3-.9z"/></svg>';
const items=[['badge-download.png',mark,'DOWNLOAD THE','Latest APK'],['badge-star.png','<div style="width:84px;height:84px">'+star+'</div>','STAR ON','GitHub']];
(async()=>{const b=await chromium.launch();const p=await b.newPage({viewport:{width:646,height:250}});
for(const [out,ic,top,big] of items){const h=fs.readFileSync(__dirname+'/badge.html','utf8').replace('__ICON__',ic).replace('__TOP__',top).replace('__BIG__',big);
fs.writeFileSync(__dirname+'/_b.html',h);await p.goto('file://'+__dirname+'/_b.html');await p.evaluate(()=>document.fonts.ready);await p.screenshot({path:__dirname+'/'+out,omitBackground:true});}
await b.close();})();
