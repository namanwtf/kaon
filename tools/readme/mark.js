// node mark.js <out.png> <size>: the Kaon mark as a PNG
const {chromium}=require('playwright');const fs=require('fs');
(async()=>{const [out,size]=process.argv.slice(2);const s=+size;const b=await chromium.launch();const p=await b.newPage({viewport:{width:s,height:s}});
await p.setContent('<body style="margin:0;background:transparent">'+fs.readFileSync(__dirname+'/kaon-mark.svg','utf8').replace('width="512" height="512"',`width="${s}" height="${s}"`)+'</body>');
await p.screenshot({path:out,omitBackground:true,clip:{x:0,y:0,width:s,height:s}});await b.close();})();
