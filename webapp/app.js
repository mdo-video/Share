'use strict';
const $=id=>document.getElementById(id);
const themeKey='mdo-share-theme';
const validTheme=v=>['auto','light','dark'].includes(v)?v:null;
const darkMedia=matchMedia('(prefers-color-scheme: dark)');
function storedTheme(){try{return validTheme(localStorage.getItem(themeKey))}catch{return null}}
let themeChoice=null || storedTheme() || 'auto';
function applyTheme(next,save=false){
  themeChoice=validTheme(next)||'auto';
  const actual=themeChoice==='auto'?(darkMedia.matches?'dark':'light'):themeChoice;
  // Let CSS media queries switch the palette immediately in automatic mode.
  document.documentElement.dataset.theme=themeChoice;
  document.querySelector('meta[name="theme-color"]').content=actual==='dark'?'#0C201A':'#F3F7F4';
  document.querySelectorAll('[data-choice]').forEach(btn=>btn.setAttribute('aria-pressed',String(btn.dataset.choice===themeChoice)));
  if(save)try{localStorage.setItem(themeKey,themeChoice)}catch{}
}
document.querySelectorAll('[data-choice]').forEach(btn=>btn.addEventListener('click',()=>applyTheme(btn.dataset.choice,true)));
const onThemeChange=()=>{if(themeChoice==='auto')applyTheme('auto')};
if(darkMedia.addEventListener)darkMedia.addEventListener('change',onThemeChange);else darkMedia.addListener(onThemeChange);
applyTheme(themeChoice);

let stream=null,raf=0,opening=false,mode='send';
function localSession(raw){
  try{
    const u=new URL(raw.trim()),parts=u.hostname.split('.').map(Number);
    const local=parts.length===4&&(parts[0]===10||(parts[0]===192&&parts[1]===168)||(parts[0]===172&&parts[1]>=16&&parts[1]<=31));
    if(u.protocol!=='http:'||!local||!u.port||u.username||u.password||u.search||(u.hash&&!['#send','#receive'].includes(u.hash))||!/^\/[a-f0-9]{64}\/$/.test(u.pathname))return null;
    u.hash='';return u.href;
  }catch{return null}
}
function message(s){$('status').textContent=s}
function stop(){
  cancelAnimationFrame(raf);raf=0;
  if(stream){stream.getTracks().forEach(t=>t.stop());stream=null}
  $('video').srcObject=null;$('scanner').hidden=true;
}
function openSession(raw){
  const u=localSession(raw);
  if(!u){message('Link non valido. Usa il secondo QR generato da MDO Share su Android.');return false}
  stop();opening=true;
  // Top-level navigation is intentional: HTTPS cannot reliably fetch an HTTP LAN endpoint.
  // Never send the link or token to the hosting service or save it in persistent storage.
  const dest=new URL(u);dest.searchParams.set('theme',themeChoice);dest.hash=mode;
  window.location.assign(dest.href);return true;
}
async function scan(){
  stop();opening=false;message('');
  if(!navigator.mediaDevices?.getUserMedia||typeof jsQR!=='function'){
    $('entry').hidden=false;message('Scanner non disponibile. Incolla il link o usa la fotocamera del dispositivo.');return;
  }
  $('scanner').hidden=false;
  try{
    stream=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:'environment'},width:{ideal:1280}},audio:false});
    if($('scanner').hidden){stop();return}
    const video=$('video');video.srcObject=stream;await video.play();
    const canvas=$('canvas'),ctx=canvas.getContext('2d',{willReadFrequently:true});
    let last=0;
    function frame(t){
      if(!stream||opening)return;
      if(t-last>160&&video.readyState>=2){
        last=t;const scale=Math.min(1,720/Math.max(video.videoWidth,video.videoHeight));
        canvas.width=Math.max(1,Math.round(video.videoWidth*scale));canvas.height=Math.max(1,Math.round(video.videoHeight*scale));
        ctx.drawImage(video,0,0,canvas.width,canvas.height);
        const data=ctx.getImageData(0,0,canvas.width,canvas.height);
        const qr=jsQR(data.data,data.width,data.height,{inversionAttempts:'dontInvert'});
        if(qr){if(openSession(qr.data))return;message(qr.data.startsWith('WIFI:')?'Questo è il QR Wi-Fi: usa prima la fotocamera del dispositivo per unirti alla rete.':'Inquadra il QR del link Share.')}
      }
      raf=requestAnimationFrame(frame);
    }
    raf=requestAnimationFrame(frame);
  }catch{stop();$('entry').hidden=false;message('Fotocamera non disponibile. Consenti il permesso o incolla il link.')}
}
function showPage(page){
 stop();$('entry').hidden=true;$('connect').hidden=true;$('privacy').hidden=true;
 $('home').hidden=page!=='Home';$('historyPage').hidden=page!=='History';$('settingsPage').hidden=page!=='Settings';
 for(const key of ['Home','History','Settings']){if(key===page)$('nav'+key).setAttribute('aria-current','page');else $('nav'+key).removeAttribute('aria-current')}
 message('');window.scrollTo(0,0);
}
function chooseMode(next){
 showPage('Home');mode=next;$('home').hidden=true;$('connect').hidden=false;$('privacy').hidden=false;
 $('modeLabel').textContent=next==='send'?'Invia':'Ricevi';
 $('connectTitle').textContent=next==='send'?'Invia ad Android':'Ricevi da Android';
 $('connectText').textContent=next==='send'?'Collega il destinatario, poi scegli i file da inviare.':'Collega il mittente, poi scarica i file che condivide.';
 message('');
}
$('sendMode').onclick=()=>chooseMode('send');
$('receiveMode').onclick=()=>chooseMode('receive');
$('quickScan').onclick=()=>{chooseMode('send');scan()};
$('quickLink').onclick=()=>{chooseMode('send');$('entry').hidden=false;$('link').focus()};
$('backHome').onclick=()=>showPage('Home');
for(const key of ['Home','History','Settings'])$('nav'+key).onclick=()=>showPage(key);
$('manage').onclick=()=>showPage('Settings');
$('historyConnect').onclick=()=>chooseMode('send');
$('settingsConnect').onclick=()=>chooseMode('send');
$('scan').onclick=scan;$('stop').onclick=stop;
$('manual').onclick=()=>{$('entry').hidden=!$('entry').hidden;if(!$('entry').hidden)$('link').focus()};
$('open').onclick=()=>openSession($('link').value);
$('link').addEventListener('keydown',e=>{if(e.key==='Enter')openSession($('link').value)});
window.addEventListener('pagehide',stop);
document.addEventListener('visibilitychange',()=>{if(document.hidden)stop()});
if(matchMedia('(display-mode: standalone)').matches||navigator.standalone===true)$('install').hidden=true;
if('serviceWorker'in navigator){
 let reloading=false;
 let hadController=!!navigator.serviceWorker.controller;
 navigator.serviceWorker.addEventListener('controllerchange',()=>{
   if(!hadController){hadController=true;return} // First install already displays the current shell.
   // Do not interrupt the QR scanner or a navigation to the local transfer portal.
   if(!reloading&&!opening&&!stream&&!$('connect').hidden){message('Aggiornamento disponibile: torna alla Home per riaprire Share.');return}
   if(!reloading&&!opening&&!stream){reloading=true;window.location.reload()}
 });
 navigator.serviceWorker.register('./sw.js',{updateViaCache:'none'}).then(reg=>{if(navigator.onLine)reg.update().catch(()=>{})}).catch(()=>message('Cache offline non disponibile: apri Share con Internet almeno una volta.'));
}
