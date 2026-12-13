const {chromium,webkit,devices}=require('playwright');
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
    const name=u.pathname.replace(/^\/Share\//,'')||'index.html';
    const file=path.resolve(root,name);
    if(!file.startsWith(root+path.sep)||!fs.existsSync(file)){res.writeHead(404);res.end();return}
    res.setHeader('Content-Type',types[path.extname(file)]||'text/plain');
    res.end(fs.readFileSync(file));
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
  try{
    const origin='http://127.0.0.1:'+server.address().port+'/Share/';
    const profiles=[
      ['chromium-small',chromium,{viewport:{width:320,height:568},isMobile:true,hasTouch:true}],
      ['chromium-large',chromium,{viewport:{width:430,height:932},isMobile:true,hasTouch:true}],
      ['chromium-tablet',chromium,{viewport:{width:768,height:1024},isMobile:true,hasTouch:true}],
      ['webkit-iphone',webkit,{...devices['iPhone 13']}],
      ['webkit-landscape',webkit,{...devices['iPhone 13 landscape']}],
    ];
    for(const [name,engine,options] of profiles){
      const browser=await engine.launch({headless:true});
      try{
        for(const colorScheme of ['light','dark']){
          const context=await browser.newContext({...options,colorScheme,deviceScaleFactor:1});
          try{
            const page=await context.newPage(),errors=[];
            page.on('pageerror',e=>errors.push(String(e)));
            await page.goto(origin);
            await page.locator('#sendMode').waitFor();
            await page.evaluate(async()=>{await document.fonts.ready});
            const check=async()=>{
              const dims=await page.evaluate(()=>{
                const nav=document.querySelector('.bottom-nav').getBoundingClientRect();
                return {width:innerWidth,scrollWidth:document.documentElement.scrollWidth,left:nav.left,right:nav.right,background:getComputedStyle(document.body).backgroundColor};
              });
              assert.ok(dims.scrollWidth<=dims.width+1,name+' horizontal overflow');
              assert.ok(dims.left>=-1&&dims.right<=dims.width+1,name+' navigation outside viewport');
              assert.equal(dims.background,colorScheme==='light'?'rgb(243, 247, 244)':'rgb(12, 32, 26)');
              assert.ok(await page.locator('.bottom-nav').isVisible());
            };
            await check();
            await page.screenshot({path:'web-check/'+name+'-'+colorScheme+'-home.png'});
            await page.locator('#navSettings').click();
            assert.ok(await page.locator('#settingsPage').isVisible());
            await check();
            await page.screenshot({path:'web-check/'+name+'-'+colorScheme+'-settings.png'});
            await page.locator('#navHistory').click();
            assert.ok(await page.locator('#historyPage').isVisible());
            await check();
            await page.locator('#navHome').click();
            await page.locator('#receiveMode').click();
            assert.equal(await page.locator('#connectTitle').textContent(),'Ricevi da Android');
            await page.locator('#manual').click();
            await page.locator('#link').fill('bad link');
            await page.locator('#open').click();
            assert.match(await page.locator('#status').textContent(),/Link non valido/);
            await check();
            await page.screenshot({path:'web-check/'+name+'-'+colorScheme+'-manual.png'});
            assert.deepEqual(errors,[]);
            console.log(name,colorScheme,'PASS');
          }finally{await context.close()}
        }
      }finally{await browser.close()}
    }
  }finally{server.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
