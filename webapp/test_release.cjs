const {chromium}=require('playwright');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const http=require('node:http');
const path=require('node:path');
const root=path.resolve('web-dist');
const types={'.html':'text/html; charset=utf-8','.js':'application/javascript','.png':'image/png','.webmanifest':'application/manifest+json'};
(async()=>{
  fs.mkdirSync('web-check',{recursive:true});
  const server=http.createServer((req,res)=>{
    const u=new URL(req.url,'http://localhost');
    let name=u.pathname.replace(/^\/Share\//,'')||'index.html';
    const file=path.resolve(root,name);
    if(!file.startsWith(root+path.sep)||!fs.existsSync(file)){res.writeHead(404);res.end();return}
    res.setHeader('Content-Type',types[path.extname(file)]||'text/plain');
    res.end(fs.readFileSync(file));
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  const browser=await chromium.launch({headless:true});
  try{
    const origin='http://127.0.0.1:'+server.address().port+'/Share/';
    const context=await browser.newContext({viewport:{width:384,height:800},deviceScaleFactor:1,isMobile:true,hasTouch:true,colorScheme:'dark'});
    const page=await context.newPage();
    const errors=[];
    async function expectColor(expected){
      const deadline=Date.now()+5000;
      let actual;
      do{
        actual=await page.evaluate(()=>getComputedStyle(document.body).backgroundColor);
        if(actual===expected)return;
        await new Promise(resolve=>setTimeout(resolve,50));
      }while(Date.now()<deadline);
      assert.equal(actual,expected,'Rendered background did not reach expected theme');
    }
    page.on('pageerror',e=>errors.push(String(e)));
    page.on('console',m=>{if(m.type()==='error'&&/Content Security Policy|Refused to (execute|apply)/i.test(m.text()))errors.push(m.text())});
    await page.goto(origin+'?v=6');
    // Poll using direct CDP evaluation, not waitForFunction's in-page eval.
    // Keep the production CSP intact and require actual service worker control.
    const deadline=Date.now()+30000;
    let controlled=false;
    do{
      controlled=await page.evaluate(()=>navigator.serviceWorker.controller!==null);
      if(!controlled)await new Promise(resolve=>setTimeout(resolve,100));
    }while(!controlled&&Date.now()<deadline);
    assert.ok(controlled,'Service worker failed to take control');
    await page.waitForLoadState('domcontentloaded');
    await page.locator('#sendMode').waitFor();
    await expectColor('rgb(12, 32, 26)');
    assert.equal(await page.locator('#sendMode').evaluate(el=>getComputedStyle(el).alignItems),'flex-start');
    assert.match(await page.locator('#sendMode').evaluate(el=>getComputedStyle(el).backgroundImage),/rgb\(23, 104, 70\)/);
    assert.equal(await page.locator('.brand svg').evaluate(el=>Math.round(el.getBoundingClientRect().width)),64);
    assert.equal(await page.locator('.grow strong').evaluate(el=>getComputedStyle(el).display),'block');
    assert.equal(await page.locator('.bottom-nav').evaluate(el=>getComputedStyle(el).position),'fixed');
    assert.ok(await page.locator('.bottom-nav').isVisible());
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'horizontal overflow');
    await page.screenshot({path:'web-check/home-dark.png'});
    await page.locator('#receiveMode').click();
    assert.equal(await page.locator('#connectTitle').textContent(),'Ricevi da Android');
    await page.locator('#backHome').click();
    await page.locator('#navSettings').click();
    assert.ok(await page.locator('#settingsPage').isVisible());
    await page.locator('#navHistory').click();
    assert.ok(await page.locator('#historyPage').isVisible());
    await page.locator('#navHome').click();
    await context.setOffline(true);
    await page.goto(origin+'?offline=1');
    await expectColor('rgb(12, 32, 26)');
    await page.locator('#sendMode').click();
    assert.equal(await page.locator('#connectTitle').textContent(),'Invia ad Android');
    await context.setOffline(false);
    await page.locator('#backHome').click();
    await page.emulateMedia({colorScheme:'light'});
    await expectColor('rgb(243, 247, 244)');
    assert.equal(await page.locator('html').getAttribute('data-theme'),'auto');
    assert.ok(await page.evaluate(async()=>{
      await document.fonts.ready;
      return [...document.fonts].some(f=>f.family==='ShareRoboto'&&f.status==='loaded')&&document.fonts.check('16px ShareRoboto');
    }),'Embedded Roboto must actually load');
    await page.screenshot({path:'web-check/home-light.png'});
    await page.locator('#navSettings').click();
    await page.locator('[data-choice=dark]').click();
    await expectColor('rgb(12, 32, 26)');
    await page.reload();
    await expectColor('rgb(12, 32, 26)');
    await page.locator('#navSettings').click();
    assert.equal(await page.locator('[data-choice=dark]').getAttribute('aria-pressed'),'true');
    await page.locator('[data-choice=light]').click();
    await page.emulateMedia({colorScheme:'dark'});
    await expectColor('rgb(243, 247, 244)');
    await page.locator('[data-choice=auto]').click();
    await expectColor('rgb(12, 32, 26)');
    await page.emulateMedia({colorScheme:'light'});
    await expectColor('rgb(243, 247, 244)');
    await page.reload();
    await expectColor('rgb(243, 247, 244)');
    await page.emulateMedia({colorScheme:'dark'});
    await expectColor('rgb(12, 32, 26)');
    assert.deepEqual(errors,[]);
    console.log('Share rendered palette, layout, navigation and offline shell verified.');
  }finally{await browser.close();server.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
