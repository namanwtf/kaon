// node tools/icon/store_icon.js <icon.svg> <out.png>: the 512 px store icon, the part of the adaptive icon a launcher shows
// (the middle 72 of its 108 dp), square; stores round the corners themselves.
const {chromium}=require('playwright');const fs=require('fs');
(async()=>{const [src,out]=process.argv.slice(2);const s=512;const b=await chromium.launch();const p=await b.newPage({viewport:{width:s,height:s}});
const svg=fs.readFileSync(src,'utf8').replace('width="108" height="108"',`width="${s*1.5}" height="${s*1.5}"`);
await p.setContent(`<body style="margin:0;overflow:hidden"><div style="margin:${-s/4}px 0 0 ${-s/4}px">${svg}</div></body>`);
await p.screenshot({path:out,clip:{x:0,y:0,width:s,height:s}});await b.close();})();
