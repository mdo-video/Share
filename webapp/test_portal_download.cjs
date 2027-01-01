const { chromium, webkit, devices } = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const crypto = require('node:crypto');
const portal = fs.readFileSync('source/android/app/src/main/assets/web_share.html');
const archive = fs.readFileSync(process.argv[2]);
const files = Array.from({length:86}, (_,i) => ({
  id: '00000000-0000-0000-0000-'+String(i).padStart(12,'0'),
  name:'foto-'+i+'.jpg',size:1024*(i+1)
}));
const batchId=list=>crypto.createHash('sha256').update(list.map(f=>f.id).join(',')).digest('hex');
let visible=files, bulkRequests=0, individualRequests=0, directRequests=0, failList=false;
const singleBytes=Buffer.from("source photo bytes");
const server=http.createServer((req,res)=>{
  const u=new URL(req.url,'http://localhost');
  if(u.pathname==='/token/'){
    res.setHeader('Content-Type','text/html; charset=utf-8');
    res.setHeader('Content-Security-Policy',"default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; font-src data:; img-src blob: data:; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'");
    return res.end(portal);
  }
  if(u.pathname==='/token/files'){
    res.setHeader('Cache-Control','no-store');
    if(failList){res.writeHead(503);return res.end();}
    res.setHeader('Content-Type','application/json');res.setHeader('X-MDO-Batch',batchId(visible));return res.end(JSON.stringify(visible));
  }
  if(u.pathname==='/token/download-now'){
    if(u.searchParams.get('batch')!==batchId(visible)){res.writeHead(409);return res.end('QR non più valido');}
    if(req.method!=='HEAD')directRequests++;
    if(visible.length===1){
      res.writeHead(200,{'Content-Type':'application/octet-stream','Content-Disposition':'attachment; filename="foto-0.jpg"','Content-Length':singleBytes.length});
      return res.end(req.method==='HEAD'?undefined:singleBytes);
    }
    res.writeHead(200,{'Content-Type':'application/zip','Content-Disposition':'attachment; filename="MDO-Share.zip"','Transfer-Encoding':'chunked','Accept-Ranges':'none'});
    if(req.method==='HEAD')return res.end();
    for(let i=0;i<archive.length;i+=65536)res.write(archive.subarray(i,i+65536));
    return res.end();
  }
  if(u.pathname==='/token/download-all'){
    assert.equal(u.searchParams.get('batch'),batchId(files));
    if(req.method!=='HEAD')bulkRequests++;
    res.writeHead(200,{'Content-Type':'application/zip','Content-Disposition':'attachment; filename="MDO-Share.zip"','Transfer-Encoding':'chunked','Accept-Ranges':'none'});
    if(req.method==='HEAD')return res.end();
    for(let i=0;i<archive.length;i+=65536)res.write(archive.subarray(i,i+65536));
    return res.end();
  }
  if(u.pathname.startsWith('/token/download/'))individualRequests++;
  res.writeHead(404);res.end();
});
(async()=>{
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  let browser;
  try {
    const engine=process.env.SHARE_TEST_BROWSER==='chromium'?chromium:webkit;
    browser=await engine.launch({headless:true,...(process.env.SHARE_BROWSER_EXECUTABLE?{executablePath:process.env.SHARE_BROWSER_EXECUTABLE}: {})});
    const options=engine===webkit?devices['iPhone 13']:{viewport:{width:390,height:844},isMobile:true,hasTouch:true};
    const context=await browser.newContext({...options,acceptDownloads:true});
    const page=await context.newPage(),errors=[];
    page.on('pageerror',e=>errors.push(String(e)));
    const origin='http://127.0.0.1:'+server.address().port+'/token/';
    await page.goto(origin+'#quick');
    const all=page.locator('#downloadAll');
    await all.waitFor();
    assert.match(await all.textContent(),/Scarica tutti \(86\).*ZIP/);
    assert.match(await page.locator('#fileSummary').textContent(),/86 file/);
    assert.equal(await page.locator('#files a').count(),86);
    assert.equal(await page.locator('#files').isVisible(),false);
    assert.equal(await page.locator('.tabs').isVisible(),false);
    assert.equal(await page.locator('.bottom-nav').isVisible(),false);
    const bounds=await all.boundingBox();assert.ok(bounds.y+bounds.height<=await page.evaluate(()=>innerHeight),'Primary download visible without scrolling');
    await page.locator('#quickListToggle').click();assert.ok(await page.locator('#files').isVisible());
    await page.locator('#quickListToggle').click();assert.equal(await page.locator('#files').isVisible(),false);
    assert.equal(await page.locator('#files a').first().getAttribute('href'),'download/'+files[0].id);
    const pending=page.waitForEvent('download');
    await all.click();
    const download=await pending;
    assert.equal(download.suggestedFilename(),'MDO-Share.zip');
    assert.deepEqual(fs.readFileSync(await download.path()),archive);
    assert.equal(bulkRequests,1);
    assert.equal(individualRequests,0);
    visible=files.slice(0,1);
    await page.locator('#quickSingleLink').waitFor();
    await all.waitFor({state:'hidden'});
    assert.equal(await page.locator('#quickSingleLink').getAttribute('href'),'download/'+files[0].id);
    assert.equal(await page.locator('#files').isVisible(),false);
    visible=Array.from({length:1000},(_,i)=>({id:'00000000-0000-0000-0000-'+String(i).padStart(12,'0'),name:'file-'+i,size:1}));
    await all.waitFor();
    await page.getByText("1000 file · 1000 B",{exact:true}).waitFor();
    assert.match(await all.getAttribute('href'),/^download-all\?batch=[a-f0-9]{64}$/);
    assert.equal(await page.locator('#files').isVisible(),false);
    visible=files;
    await page.goto(origin+'#receive');
    await page.locator('.tabs').waitFor();
    await all.waitFor();
    assert.ok(await page.locator('.tabs').isVisible());
    assert.ok(await page.locator('#files').isVisible());
    failList=true;
    await page.locator('#refresh').click();
    await all.waitFor({state:'hidden'});
    assert.equal(await all.getAttribute('href'),null);
    // Simulate the QR opening an attachment URL directly, not the receive page.
    failList=false;visible=files;
    const directPage=await context.newPage();
    const directWaiting=directPage.waitForEvent('download');
    const navigation=directPage.goto(origin+'download-now?batch='+batchId(visible)).catch(()=>{});
    const directDownload=await directWaiting;
    await navigation;
    assert.equal(directDownload.suggestedFilename(),'MDO-Share.zip');
    assert.deepEqual(fs.readFileSync(await directDownload.path()),archive);
    assert.ok(directRequests>=1);
    const stale=await context.request.get(origin+'download-now?batch=invalid');
    assert.equal(stale.status(),409);
    visible=files.slice(0,1);
    const singlePage=await context.newPage();
    const singleWaiting=singlePage.waitForEvent('download');
    const singleNav=singlePage.goto(origin+'download-now?batch='+batchId(visible)).catch(()=>{});
    const single=await singleWaiting;
    await singleNav;
    assert.equal(single.suggestedFilename(),'foto-0.jpg');
    assert.deepEqual(fs.readFileSync(await single.path()),singleBytes);
    assert.deepEqual(errors,[]);
    await context.close();
    console.log(engine.name()+': direct QR ZIP and single-file attachment, 86-file fallback, stale QR and 1000-file list verified.');
  }finally{if(browser)await browser.close();server.close()}
})().catch(err=>{console.error(err);process.exitCode=1;});
