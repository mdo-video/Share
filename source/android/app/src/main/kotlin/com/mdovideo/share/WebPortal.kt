package com.mdovideo.share

import android.content.Context
import android.net.Uri
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.*
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

internal data class BrowserFile(val id:String,val name:String,val size:Long,val uri:Uri)
internal data class BrowserProgress(val state:String,val sent:Long,val total:Long,val elapsedMs:Long,val count:Int,val full:Boolean){
    val active:Boolean get()=state=="sending"
    val fraction:Float get()=if(state=="sent")1f else if(total>0)(sent.toDouble()/total).toFloat().coerceIn(0f,.99f) else 0f
}
internal class BrowserOffer(val name:String,val size:Long,val ip:String){
    val decision=CompletableFuture<Boolean>()
}
internal object WebPortal {
    const val MAX_FILES=1000
    private const val MAX_SIZE=21474836480L
    private const val SESSION_MINUTES=30L
    private class Session(val ctx:Context,val server:ServerSocket,val token:String,val ip:String){
        val host=ip+":"+server.localPort
        val url="http://"+host+"/"+token+"/"
        val sockets=ConcurrentHashMap.newKeySet<Socket>()
        val uploadBusy=AtomicBoolean(false)
        val archiveBusy=AtomicBoolean(false)
        var progressOwner:ProgressReporter?=null
        val workers=ThreadPoolExecutor(4,4,0L,TimeUnit.MILLISECONDS,ArrayBlockingQueue<Runnable>(8))
        val deadline=android.os.SystemClock.elapsedRealtime()+SESSION_MINUTES*60000
        @Volatile var files=emptyList<BrowserFile>()
    }
    @Volatile private var session:Session?=null
    var url by mutableStateOf("");private set
    var error by mutableStateOf("");private set
    var files by mutableStateOf(emptyList<BrowserFile>());private set
    var incoming by mutableStateOf<BrowserOffer?>(null);private set
    var busy by mutableStateOf(false);private set
    var transferred by mutableStateOf("");private set
    var archiveSending by mutableStateOf(false);private set
    var downloadProgress by mutableStateOf<BrowserProgress?>(null);private set
    // Set after an authorized browser requests files or begins a download.
    var browserReached by mutableStateOf(false);private set

    fun addresses():List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter{it.isUp && !it.isLoopback && !it.name.startsWith("tun") && !it.name.startsWith("rmnet") && !it.name.startsWith("ccmni")}
            .flatMap{iface->iface.inetAddresses.toList().filterIsInstance<Inet4Address>().filter{it.isSiteLocalAddress}.map{it.hostAddress ?: ""}}
            .filter{it.isNotBlank()}.distinct()
    }catch(_:Exception){emptyList()}

    // Only auto-select an actual Wi-Fi link, never a mobile/VPN interface.
    fun preferredWifiAddress(ctx:Context):String? = try{
        val cm=ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val allowed=addresses().toSet()
        fun wifiAddresses(network:android.net.Network?):List<String>{
            if(network==null)return emptyList()
            val caps=cm.getNetworkCapabilities(network) ?: return emptyList()
            if(!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return emptyList()
            return cm.getLinkProperties(network)?.linkAddresses.orEmpty().map{it.address}
                .filterIsInstance<Inet4Address>().mapNotNull{it.hostAddress}.filter{it in allowed}.distinct()
        }
        val preferred=wifiAddresses(cm.activeNetwork)
        if(preferred.size==1)preferred.first() else cm.allNetworks.flatMap{wifiAddresses(it)}.distinct().singleOrNull()
    }catch(_:Exception){null}

    @Synchronized fun openSession(context:Context,ip:String){
        closeSession()
        try {
            require(ip in addresses()){"Seleziona un indirizzo Wi-Fi o hotspot valido"}
            val server=ServerSocket().apply{reuseAddress=true;bind(InetSocketAddress(InetAddress.getByName(ip),0));soTimeout=1000}
            val s=Session(context.applicationContext,server,UUID.randomUUID().toString().replace("-","")+UUID.randomUUID().toString().replace("-",""),ip)
            session=s;url=s.url;error="";transferred=""
            Thread({accept(s)},"mdoshare-web").apply{isDaemon=true;start()}
        }catch(e:Exception){error=e.message ?: "Impossibile avviare Web Share"}
    }
    /** Rotate the opaque session link, keeping the existing Wi-Fi/hotspot connection. */
    @Synchronized fun restartSameNetwork(context:Context):Boolean {
        val s=session ?: return false
        if(s.progressOwner!=null || s.archiveBusy.get() || s.uploadBusy.get()){
            error="Attendi la fine del trasferimento in corso.";return false
        }
        openSession(context,s.ip)
        return url.isNotEmpty()
    }
    @Synchronized fun closeSession(){
        val s=session
        session=null;url="";files=emptyList();busy=false;transferred="";browserReached=false;archiveSending=false;downloadProgress=null
        incoming?.decision?.complete(false);incoming=null
        if(s!=null){
            try{s.server.close()}catch(_:Exception){}
            s.sockets.forEach{try{it.close()}catch(_:Exception){}}
            s.workers.shutdownNow()
        }
    }
    private fun accept(s:Session){
        try {
            while(session===s && android.os.SystemClock.elapsedRealtime()<s.deadline){
                val c=try{s.server.accept()}catch(_:SocketTimeoutException){continue}
                if(session!==s){c.close();break}
                s.sockets.add(c)
                try{s.workers.execute{try{handle(s,c)}finally{s.sockets.remove(c);try{c.close()}catch(_:Exception){}}}}
                catch(_:RejectedExecutionException){s.sockets.remove(c);c.close()}
            }
        }catch(_:Exception){}
        finally{synchronized(this){if(session===s){closeSession();error="Sessione web terminata. Avviane una nuova.";android.os.Handler(android.os.Looper.getMainLooper()).post{if(DirectHotspot.active && url.isEmpty())DirectHotspot.stop("Sessione diretta terminata.")}}}}
    }
    @Synchronized fun addFiles(ctx:Context,uris:List<Uri>){
        val s=session ?: return
        if(busy || uris.isEmpty())return
        if(uris.size>MAX_FILES-s.files.size){error="Massimo $MAX_FILES file per sessione. Seleziona un gruppo più piccolo.";return}
        busy=true;error=""
        Thread({
            val added=mutableListOf<BrowserFile>();var failures=0
            try {
                for(uri in uris){
                    try{
                        require(uri.scheme=="content")
                        var name="file";var size=-1L
                        ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use{c->
                            if(c.moveToFirst()){name=c.getString(0) ?: name;if(!c.isNull(1))size=c.getLong(1)}
                        }
                        if(size<0)size=ctx.contentResolver.openAssetFileDescriptor(uri,"r")?.use{it.length} ?: -1
                        require(size in 0..MAX_SIZE)
                        added.add(BrowserFile(UUID.randomUUID().toString(),name.take(160),size,uri))
                    }catch(_:Exception){failures++}
                }
                synchronized(this){
                    if(session===s){
                        s.files=s.files+added;files=s.files
                        error=if(failures>0)"$failures file non disponibili: non leggibili o oltre 20 GiB." else ""
                    }
                }
            }finally{if(session===s)busy=false}
        },"mdoshare-web-files").apply{isDaemon=true;start()}
    }
    @Synchronized fun removeFile(id:String){
        val s=session ?: return
        s.files=s.files.filter{it.id!=id};files=s.files
    }
    private class ProgressReporter(val session:Session,val total:Long,val count:Int,val full:Boolean){
        private val start=android.os.SystemClock.elapsedRealtime()
        private var lastUpdate=start
        private var bytes=0L
        fun report(value:Long){
            bytes=value.coerceIn(0L,total)
            val now=android.os.SystemClock.elapsedRealtime()
            if(now-lastUpdate>=250 || bytes==total){lastUpdate=now;WebPortal.publish(this,"sending",bytes,now-start)}
        }
        fun complete(){WebPortal.publish(this,if(full)"sent" else "partial",total,android.os.SystemClock.elapsedRealtime()-start)}
        fun fail(){WebPortal.publish(this,"error",bytes,android.os.SystemClock.elapsedRealtime()-start)}
    }
    @Synchronized private fun beginProgress(s:Session,total:Long,count:Int,full:Boolean):ProgressReporter? {
        if(session!==s || s.progressOwner!=null)return null
        val reporter=ProgressReporter(s,total,count,full)
        s.progressOwner=reporter
        downloadProgress=BrowserProgress("sending",0,total,0,count,full)
        transferred="";error=""
        return reporter
    }
    @Synchronized private fun publish(reporter:ProgressReporter,state:String,sent:Long,elapsed:Long){
        val s=reporter.session
        if(session!==s || s.progressOwner!==reporter)return
        downloadProgress=BrowserProgress(state,sent,reporter.total,elapsed,reporter.count,reporter.full)
        if(state!="sending")s.progressOwner=null
    }
    private fun headers(out:OutputStream,status:String,type:String,length:Long?,extra:String=""){
        val h="HTTP/1.1 "+status+"\r\nContent-Type: "+type+(if(length!=null)"\r\nContent-Length: "+length else "")+
            "\r\nConnection: close\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\n"+
            "X-Frame-Options: DENY\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; font-src data:; img-src blob: data:; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'\r\n"+extra+"\r\n"
        out.write(h.toByteArray(StandardCharsets.US_ASCII))
    }
    private fun respond(out:OutputStream,status:String,body:String,type:String="text/plain; charset=utf-8",head:Boolean=false,extra:String=""){
        val b=body.toByteArray(Charsets.UTF_8);headers(out,status,type,b.size.toLong(),extra);if(!head)out.write(b);out.flush()
    }
    private fun handle(s:Session,c:Socket){
        c.soTimeout=15000
        val inp=BufferedInputStream(c.getInputStream(),65536);val out=BufferedOutputStream(c.getOutputStream(),65536)
        try {
            if(session!==s)return
            val r=try{WebHttp.request(inp)}catch(_:Exception){respond(out,"400 Bad Request","Richiesta non valida.");return}
            val head=r.method=="HEAD"
            if(r.headers["host"]!=s.host || r.headers["origin"]?.let{it!="http://"+s.host}==true){
                respond(out,"403 Forbidden","Accesso non autorizzato.");return
            }
            val path=r.target.substringBefore('?')
            val prefix="/"+s.token+"/"
            if(!path.startsWith(prefix)){respond(out,"404 Not Found","Link non valido.");return}
            val route=path.removePrefix(prefix)
            when {
                route.isEmpty() && (r.method=="GET"||head)->{
                    val html=s.ctx.assets.open("web_share.html").bufferedReader().use{it.readText()}
                    respond(out,"200 OK",html,"text/html; charset=utf-8",head)
                }
                route=="files" && r.method=="GET"->{
                    val a=JSONArray()
                    val snapshot=s.files
                    snapshot.forEach{f->a.put(JSONObject().put("id",f.id).put("name",f.name).put("size",f.size))}
                    respond(out,"200 OK",a.toString(),"application/json; charset=utf-8",extra="X-MDO-Batch: "+WebHttp.batchId(snapshot.map{it.id})+"\r\n")
                    if(session===s)browserReached=true
                }
                route=="download-now" && (r.method=="GET"||head)->{
                    val snapshot=s.files
                    if(snapshot.isEmpty() || r.target.substringAfter('?',"")!="batch="+WebHttp.batchId(snapshot.map{it.id})){
                        respond(out,"409 Conflict","QR non più valido. Scansiona il nuovo QR su Android.",head=head);return
                    }
                    if(snapshot.size==1)download(s,c,out,r,snapshot.first(),head)
                    else archive(s,out,r,head)
                }
                route=="download-all" && (r.method=="GET"||head)->archive(s,out,r,head)
                route.startsWith("download/") && (r.method=="GET"||head)->{
                    val f=s.files.firstOrNull{it.id==route.removePrefix("download/")}
                    if(f==null){respond(out,"404 Not Found","File non più disponibile.");return}
                    download(s,c,out,r,f,head)
                }
                route=="upload" && r.method=="POST"->{
                    if(r.headers["x-mdo-web"]!="1"){respond(out,"403 Forbidden","Richiesta non autorizzata.");return}
                    upload(s,c,inp,out,r)
                }
                else->respond(out,"404 Not Found","Pagina non trovata.")
            }
        }catch(_:Exception){ /* A closed or interrupted connection is handled by the transfer/storage layer. */ }
    }
    private fun archive(s:Session,out:OutputStream,r:WebRequest,head:Boolean){
        // Keep the archive tied to the exact list that the browser displayed.
        val query=r.target.substringAfter('?',"")
        val current=s.files
        val snapshot=if(query.startsWith("batch=")){
            if(query.removePrefix("batch=")!=WebHttp.batchId(current.map{it.id})){
                respond(out,"409 Conflict","L'elenco è cambiato: torna a Share e aggiorna.",head=head);return
            }
            current
        }else{
            // Compatibility with old cached browser pages.
            val ids=query.removePrefix("ids=").split(',')
            if(ids.size !in 2..100 || ids.toSet().size!=ids.size ||
                ids.any{!it.matches(Regex("[a-f0-9-]{36}"))}){
                respond(out,"400 Bad Request","Elenco file non valido.",head=head);return
            }
            val selection=current.associateBy{it.id}
            val selected=ids.mapNotNull{selection[it]}
            if(selected.size!=ids.size){
                respond(out,"409 Conflict","L'elenco è cambiato: torna a Share e aggiorna.",head=head);return
            }
            selected
        }
        if(snapshot.size !in 2..MAX_FILES){respond(out,"400 Bad Request","Nessun gruppo di file disponibile.",head=head);return}
        if(!head && !s.archiveBusy.compareAndSet(false,true)){
            respond(out,"409 Conflict","Un download ZIP è già in corso. Riprova al termine.");return
        }
        if(!head && session===s){archiveSending=true;transferred="";error="";browserReached=true}
        val progress=if(head)null else beginProgress(s,snapshot.sumOf{it.size},snapshot.size,true)
        try{
            // A real attachment download: no JavaScript Blob, no temporary archive, no lossy conversion.
            // Ignore Range for this generated stream; the individual downloads still support Range.
            headers(out,"200 OK","application/zip",null,
                "Content-Disposition: attachment; filename=\"MDO-Share.zip\"\r\n"+
                "Accept-Ranges: none\r\nTransfer-Encoding: chunked\r\n")
            out.flush()
            if(head)return
            val chunks=WebZip.ChunkedOutput(out)
            val items=snapshot.map{f->WebZip.Item(f.name,f.size){
                s.ctx.contentResolver.openInputStream(f.uri) ?: throw IOException("File non leggibile: "+f.name)
            }}
            WebZip.write(chunks,items,{session===s},{n->progress?.report(n)})
            chunks.finish()
            progress?.complete()
            if(session===s)transferred="Inviati al browser: "+snapshot.size+" file (ZIP)"
        }catch(e:Exception){
            progress?.fail()
            // Do not emit the terminating HTTP chunk after any file or connection failure.
            if(session===s)error="Download ZIP interrotto. Riprova; verifica che tutti i file siano leggibili."
        }finally{
            if(!head){s.archiveBusy.set(false);if(session===s)archiveSending=false}
        }
    }
    private fun download(s:Session,c:Socket,out:OutputStream,r:WebRequest,f:BrowserFile,head:Boolean){
        val range=WebHttp.range(r.headers["range"],f.size)
        if(range==null){
            headers(out,"416 Range Not Satisfiable","text/plain",0,"Content-Range: bytes */"+f.size+"\r\n");out.flush();return
        }
        val partial=r.headers.containsKey("range")
        val count=if(range.isEmpty())0L else range.last-range.first+1
        val encoded=URLEncoder.encode(f.name,"UTF-8").replace("+","%20")
        val safeAscii=f.name.replace(Regex("[^A-Za-z0-9._ -]"),"_").take(120).ifBlank{"file"}
        val extra="Content-Disposition: attachment; filename=\""+safeAscii+"\"; filename*=UTF-8''"+encoded+"\r\nAccept-Ranges: bytes\r\n"+
            (if(partial)"Content-Range: bytes "+range.first+"-"+range.last+"/"+f.size+"\r\n" else "")
        if(head){headers(out,if(partial)"206 Partial Content" else "200 OK","application/octet-stream",count,extra);out.flush();return}
        val full=range.first==0L&&count==f.size
        // Do not turn tiny Safari Range probes into a false completed transfer.
        val progress=if(session===s&&s.files.size==1&&(full||count>32768L))beginProgress(s,count,1,full)else null
        if(session===s)browserReached=true
        try{
            val input=s.ctx.contentResolver.openInputStream(f.uri) ?: run{
                progress?.fail();respond(out,"404 Not Found","File non leggibile.");return
            }
            c.soTimeout=45000
            input.use{stream->
                var skip=range.first
                while(skip>0){val n=stream.skip(skip);if(n>0)skip-=n else{if(stream.read()<0)throw EOFException();skip--}}
                headers(out,if(partial)"206 Partial Content" else "200 OK","application/octet-stream",count,extra)
                val b=ByteArray(256*1024);var left=count
                while(left>0){
                    if(session!==s)throw IOException("Sessione terminata")
                    val n=stream.read(b,0,minOf(left,b.size.toLong()).toInt())
                    if(n<0)throw EOFException()
                    if(n>0){out.write(b,0,n);left-=n;progress?.report(count-left)}
                }
                out.flush()
            }
            progress?.complete()
            if(session===s && full)transferred="Inviato al browser: "+f.name
        }catch(e:Exception){
            progress?.fail()
            if(session===s&&progress!=null)error="Download interrotto. Scansiona di nuovo il QR o riprova."
        }
    }
    private fun upload(s:Session,c:Socket,inp:InputStream,out:OutputStream,r:WebRequest){
        val size=r.headers["content-length"]?.toLongOrNull()
        if(size==null || size<0){respond(out,"411 Length Required","Il browser deve indicare la dimensione.");return}
        if(size>MAX_SIZE){respond(out,"413 Payload Too Large","Massimo 20 GiB per file.");return}
        if(!s.uploadBusy.compareAndSet(false,true)){respond(out,"409 Conflict","Un altro invio è in corso.");return}
        var offer:BrowserOffer?=null
        try{
            val name=WebHttp.name(r.target.substringAfter('?',""))
            val free=(s.ctx.getExternalFilesDir(null) ?: s.ctx.filesDir).usableSpace
            if(free>0 && free<size){respond(out,"507 Insufficient Storage","Spazio insufficiente su Android.");return}
            offer=BrowserOffer(name,size,c.inetAddress.hostAddress ?: "Browser")
            if(session!==s)return
            incoming=offer
            val accepted=try{offer.decision.get(60,TimeUnit.SECONDS)}catch(_:Exception){false}
            if(session===s && incoming===offer)incoming=null
            if(!accepted || session!==s){respond(out,"403 Forbidden","Invio rifiutato o scaduto.");return}
            c.soTimeout=45000
            try{
                Engine.receiveWeb(name,size,inp,c)
                if(session===s)transferred="Ricevuto: "+name
                respond(out,"200 OK","File salvato su Android.")
            }catch(_:Exception){respond(out,"500 Internal Server Error","Trasferimento non completato. Riprova.")}
        }finally{
            if(session===s && incoming===offer)incoming=null
            s.uploadBusy.set(false)
        }
    }
}
