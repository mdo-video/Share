const { chromium, webkit, devices } = require('playwright');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const http = require('node:http');
const portal = fs.readFileSync('source/android/app/src/main/assets/web_share.html');
const archive = fs.readFileSync(process.argv[2]);
const files = Array.from({length:86}, (_,i) => ({
  id: '00000000-0000-0000-0000-'+String(i).padStart(12,'0'),
  name:'foto-'+i+'.jpg',size:1024*(i+1)
}));
let visible=files, bulkRequests=0, individualRequests=0, failList=false;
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
    res.setHeader('Content-Type','application/json');return res.end(JSON.stringify(visible));
  }
  if(u.pathname==='/token/download-all'){
    assert.equal(u.searchParams.get('ids'),files.map(f=>f.id).join(','));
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
    await page.goto(origin+'#receive');
    const all=page.locator('#downloadAll');
    await all.waitFor();
    assert.match(await all.textContent(),/Scarica tutti \(86\).*ZIP/);
    assert.match(await page.locator('#fileSummary').textContent(),/86 file/);
    assert.equal(await page.locator('#files a').count(),86);
    assert.equal(await page.locator('#files a').first().getAttribute('href'),'download/'+files[0].id);
    const pending=page.waitForEvent('download');
    await all.click();
    const download=await pending;
    assert.equal(download.suggestedFilename(),'MDO-Share.zip');
    assert.deepEqual(fs.readFileSync(await download.path()),archive);
    assert.equal(bulkRequests,1);
    assert.equal(individualRequests,0);
    visible=files.slice(0,1);
    await page.locator('#refresh').click();
    await all.waitFor({state:'hidden'});
    assert.equal(await page.locator('#files a').count(),1);
    visible=files;
    await page.locator('#refresh').click();
    await all.waitFor();
    failList=true;
    await page.locator('#refresh').click();
    await all.waitFor({state:'hidden'});
    assert.equal(await all.getAttribute('href'),null);
    assert.deepEqual(errors,[]);
    await context.close();
    console.log(engine.name()+': one real ZIP download for 86 files; single-file and disconnected states verified.');
  }finally{if(browser)await browser.close();server.close()}
})().catch(err=>{console.error(err);process.exitCode=1;});
