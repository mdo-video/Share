/* Build replaces these placeholders with the content revision and exact assets. */
const CACHE = 'mdo-share-launcher-__REVISION__';
const ASSETS = __ASSETS__;
const SHELL = new URL('./index.html', self.registration.scope).href;
self.addEventListener('install', event => event.waitUntil((async () => {
  const cache = await caches.open(CACHE);
  await cache.addAll(ASSETS.map(path => new Request(new URL(path, self.registration.scope), {cache:'reload'})));
  const shell=await cache.match(SHELL);
  if(!shell || !(await shell.text()).includes('name="share-revision" content="__REVISION__"')) throw Error('Mismatched Share shell revision');
  await self.skipWaiting();
})()));
self.addEventListener('activate', event => event.waitUntil((async () => {
  await Promise.all((await caches.keys()).filter(k=>k.startsWith('mdo-share-launcher-')&&k!==CACHE).map(k=>caches.delete(k)));
  await self.clients.claim();
})()));
self.addEventListener('fetch', event => {
  const req=event.request,u=new URL(req.url);
  if(req.method!=='GET'||u.origin!==self.location.origin||!u.href.startsWith(self.registration.scope))return;
  if(req.mode==='navigate'){
    event.respondWith((async()=>{
      try{const response=await fetch(req,{cache:'no-store'});if(response.ok)return response}catch{}
      return (await (await caches.open(CACHE)).match(SHELL))||Response.error();
    })());return;
  }
  // Match only the current cache. Old HTML/CSS/JS never get mixed with new files.
  event.respondWith((async()=> (await (await caches.open(CACHE)).match(req))||fetch(req))());
});
