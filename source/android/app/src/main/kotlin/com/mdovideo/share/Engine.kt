package com.mdovideo.share

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.net.*
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.Date
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.*
import javax.security.auth.x500.X500Principal

data class Peer(val id:String,val name:String,val type:String,val ip:String,val port:Int,val seen:Long,val fp:String="",val manual:Boolean=false)
data class FileOffer(val name:String,val size:Long)
data class Transfer(val id:String,val name:String,val size:Long,val done:Long,val incoming:Boolean,val peer:String,val state:String,
                    val count:Int=1,val code:String="",val error:String="",val files:List<String> = emptyList())
class Incoming(val peer:String,val name:String,val size:Long,val files:List<FileOffer>,val code:String) {
    val decision=CompletableDeferred<Boolean>()
}

object Engine {
    private const val UDP=47474
    private const val TCP=47475
    private const val MAX_HEADER=65536
    private const val MAX_FILES=100
    private const val MAX_TOTAL=1099511627776L
    private val active=setOf("Preparazione","Connessione","Attesa conferma","In corso")
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private lateinit var ctx:Context
    private lateinit var server:SSLContext
    private lateinit var client:SSLContext
    private lateinit var id:String
    private var fp=""
    private var started=false
    private val gate=AtomicBoolean(false)
    private val sockets=ConcurrentHashMap<String,Socket>()
    private val cancelled=ConcurrentHashMap.newKeySet<String>()
    private val ticks=ConcurrentHashMap<String,Long>()
    private var multicast:WifiManager.MulticastLock?=null
    var peers by mutableStateOf(emptyList<Peer>()); private set
    var transfers by mutableStateOf(emptyList<Transfer>()); private set
    var incoming by mutableStateOf<Incoming?>(null); private set
    var visible by mutableStateOf(true); private set
    var name by mutableStateOf(Build.MODEL ?: "Android"); private set
    var error by mutableStateOf(""); private set
    var foreground by mutableStateOf(false); private set
    var background by mutableStateOf(false); private set
    private fun available()=visible && (foreground || background)
    private fun prefs()=ctx.getSharedPreferences("mdoshare",Context.MODE_PRIVATE)

    @Synchronized fun start(c:Context) {
        if(started)return
        ctx=c.applicationContext
        id=prefs().getString("identity",null) ?: UUID.randomUUID().toString().also{prefs().edit().putString("identity",it).apply()}
        name=prefs().getString("name",Build.MODEL ?: "Android") ?: "Android"
        visible=prefs().getBoolean("visible",true)
        try {
            val a=JSONArray(prefs().getString("history","[]") ?: "[]")
            transfers=(0 until a.length()).map { i ->
                val j=a.getJSONObject(i);val f=j.optJSONArray("files") ?: JSONArray()
                Transfer(j.getString("id"),j.getString("name"),j.getLong("size"),j.getLong("done"),j.getBoolean("incoming"),
                    j.getString("peer"),j.getString("state"),j.optInt("count",1),"",j.optString("error"),
                    (0 until f.length()).map { f.getString(it) })
            }
        } catch (_:Exception) {}
        started=true
        scope.launch {
            try {
                tls()
                launch { announce() }
                launch { listen() }
                launch { serve() }
                launch { expire() }
            } catch(e:Exception) { error="Impossibile inizializzare la condivisione sicura: "+(e.message ?: "errore") }
        }
    }

    fun setVisible(c:Context,v:Boolean) {
        start(c); visible=v;prefs().edit().putBoolean("visible",v).apply()
        if(!v)incoming?.decision?.complete(false)
        updateLock()
    }
    fun updateForeground(v:Boolean){foreground=v;updateLock()}
    fun updateBackground(v:Boolean){background=v;updateLock()}
    fun renameDevice(v:String){name=v.trim().take(60).ifBlank{"Android"};prefs().edit().putString("name",name).apply()}
    @Synchronized private fun updateLock(){
        if(!started)return
        try {
            if(foreground || background){
                if(multicast==null) multicast=(ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager).createMulticastLock("mdoshare").apply{setReferenceCounted(false)}
                multicast?.let{if(!it.isHeld)it.acquire()}
            } else multicast?.let{if(it.isHeld)it.release()}
        }catch(_:Exception){}
    }
    fun addresses():List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList().filter{it.isUp && !it.isLoopback}.flatMap{it.interfaceAddresses}
            .mapNotNull{(it.address as? Inet4Address)?.hostAddress}.filter{!it.startsWith("169.254.")}.distinct()
    }catch(_:Exception){emptyList()}
    private fun broadcasts():Set<InetAddress>{
        val out=mutableSetOf(InetAddress.getByName("255.255.255.255"))
        try { NetworkInterface.getNetworkInterfaces().toList().filter{it.isUp && !it.isLoopback}.flatMap{it.interfaceAddresses}
            .mapNotNull{it.broadcast}.forEach{out.add(it)} }catch(_:Exception){}
        return out
    }
    private fun hex(bytes:ByteArray)=bytes.joinToString(""){ "%02x".format(it.toInt() and 255) }
    private fun fingerprint(cert:X509Certificate)=hex(MessageDigest.getInstance("SHA-256").digest(cert.encoded))
    private fun code(f:String)=f.take(8).uppercase(java.util.Locale.ROOT)
    private fun tls(){
        val alias="mdoshare_tls_v2"
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        if(!ks.containsAlias(alias)){
            val gen=KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA,"AndroidKeyStore")
            gen.initialize(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(2048).setDigests(KeyProperties.DIGEST_SHA256,KeyProperties.DIGEST_SHA384,KeyProperties.DIGEST_SHA512)
                .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1,KeyProperties.SIGNATURE_PADDING_RSA_PSS)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_PKCS1)
                .setCertificateSubject(X500Principal("CN=MDO Share")).setCertificateSerialNumber(java.math.BigInteger.ONE)
                .setCertificateNotBefore(Date(System.currentTimeMillis()-86400000L))
                .setCertificateNotAfter(Date(System.currentTimeMillis()+315360000000L)).build())
            gen.generateKeyPair()
        }
        fp=fingerprint(ks.getCertificate(alias) as X509Certificate)
        val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply{init(ks,null)}
        server=SSLContext.getInstance("TLS").apply{init(km.keyManagers,null,null)}
        // Self-signed local identities: pin discovered fingerprint and display code for manual comparison.
        val trust=object:X509TrustManager{
            override fun getAcceptedIssuers():Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain:Array<X509Certificate>,authType:String){}
            override fun checkServerTrusted(chain:Array<X509Certificate>,authType:String){require(chain.isNotEmpty());chain[0].checkValidity()}
        }
        client=SSLContext.getInstance("TLS").apply{init(null,arrayOf<TrustManager>(trust),null)}
    }
    private fun secure(s:SSLSocket):SSLSocket {
        s.enabledProtocols=s.supportedProtocols.filter{it=="TLSv1.2"||it=="TLSv1.3"}.toTypedArray()
        return s
    }
    private fun hello()=JSONObject().put("v",2).put("id",id).put("name",name).put("type","android").put("port",TCP).put("fp",fp)
    private suspend fun announce(){
        while(true){
            try{
                DatagramSocket().use{s->
                    s.broadcast=true
                    while(true){
                        if(available()){
                            val msg=hello().toString().toByteArray(Charsets.UTF_8)
                            for(a in broadcasts())try{s.send(DatagramPacket(msg,msg.size,a,UDP))}catch(_:Exception){}
                        }
                        delay(2000)
                    }
                }
            }catch(_:Exception){delay(3000)}
        }
    }
    private suspend fun listen(){
        while(true){
            try{
                DatagramSocket(null).use{s->
                    s.reuseAddress=true;s.bind(InetSocketAddress(UDP))
                    val buf=ByteArray(4096)
                    while(true){
                        val p=DatagramPacket(buf,buf.size);s.receive(p)
                        try{peer(JSONObject(String(p.data,0,p.length,Charsets.UTF_8)),p.address.hostAddress ?: continue,false)}catch(_:Exception){}
                    }
                }
            }catch(_:Exception){error="Scoperta non disponibile. Prova il collegamento tramite IP.";delay(3000)}
        }
    }
    @Synchronized private fun peer(j:JSONObject,ip:String,manual:Boolean){
        if(j.optInt("v")!=2 || j.optString("id")==id || j.optInt("port")!=TCP)return
        val f=j.optString("fp").lowercase()
        if(!f.matches(Regex("[0-9a-f]{64}")))return
        val p=Peer(j.getString("id").take(100),j.getString("name").take(60),j.optString("type"),ip,TCP,System.currentTimeMillis(),f,manual)
        peers=(peers.filter{it.id!=p.id}+p).sortedBy{it.name.lowercase()}
    }
    private suspend fun expire(){
        while(true){delay(2000);expireNow()}
    }
    @Synchronized private fun expireNow(){
        val now=System.currentTimeMillis()
        peers=peers.filter{now-it.seen < if(it.manual)120000 else 12000}
    }
    fun connect(ip:String){
        scope.launch{
            try{
                require(ip.trim().matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}"))){"Inserisci un indirizzo IPv4"}
                require(ip.trim().split(".").all{it.toInt() in 0..255}){"Indirizzo IP non valido"}
                connectSocket(Peer("",ip,"",ip.trim(),TCP,0),null).use{s->
                    val inp=BufferedInputStream(s.inputStream);val out=BufferedOutputStream(s.outputStream)
                    line(out,JSONObject().put("v",2).put("kind","probe").toString())
                    val j=JSONObject(readLine(inp));require(j.getString("fp")==fingerprint(s.session.peerCertificates[0] as X509Certificate))
                    peer(j,ip.trim(),true)
                }
                error=""
            }catch(e:Exception){error="Connessione non riuscita. Apri MDO Share sul destinatario, rendilo visibile e verifica IP e firewall."}
        }
    }
    private suspend fun serve(){
        while(true){
            try{
                (server.serverSocketFactory.createServerSocket() as SSLServerSocket).use{ss->
                    ss.enabledProtocols=ss.supportedProtocols.filter{it=="TLSv1.2"||it=="TLSv1.3"}.toTypedArray()
                    ss.reuseAddress=true;ss.bind(InetSocketAddress(TCP))
                    while(true){val c=ss.accept() as SSLSocket;scope.launch{receive(c)}}
                }
            }catch(_:Exception){error="Ricezione non disponibile: porta TCP 47475 occupata o bloccata.";delay(3000)}
        }
    }
    private suspend fun receive(c:SSLSocket){
        if(!available() || !gate.compareAndSet(false,true)){c.close();return}
        var t:Transfer?=null
        try{
            c.use{s->
                s.soTimeout=12000;s.startHandshake()
                val inp=BufferedInputStream(s.inputStream);val out=BufferedOutputStream(s.outputStream)
                val h=JSONObject(readLine(inp))
                if(h.optInt("v")==2 && h.optString("kind")=="probe"){line(out,hello().toString());return}
                require(h.optInt("v")==2 && h.optString("kind")=="offer")
                val a=h.getJSONArray("files");require(a.length() in 1..MAX_FILES)
                val files=(0 until a.length()).map{i->val f=a.getJSONObject(i);FileOffer(safe(f.getString("name")),f.getLong("size").also{require(it in 0..MAX_TOTAL)})}
                val total=files.sumOf{it.size};require(total<=MAX_TOTAL)
                val frm=h.optString("from","Dispositivo").take(60)
                val label=if(files.size==1)files[0].name else "${files.size} file"
                val free=(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: ctx.filesDir).usableSpace
                if(free>0 && free<total){line(out,"SPACE");return}
                val req=Incoming(frm,label,total,files,code(fp))
                incoming=req
                ReceiveService.notifyIncoming(ctx,frm,label)
                val ok=withTimeoutOrNull(60000){req.decision.await()} ?: false
                incoming=null;ReceiveService.clearIncoming(ctx)
                if(!ok||!available()){line(out,"NO");return}
                line(out,"OK");s.soTimeout=45000
                val tr=newTransfer(label,total,true,frm,files.size);t=tr;register(tr.id,s)
                state(tr.id,"In corso")
                var done=0L
                for(f in files){
                    val uri=store(f,inp){n->progress(tr.id,done+n)}
                    addFile(tr.id,uri.toString());done+=f.size;progress(tr.id,done);line(out,"DONE")
                }
                finish(tr.id,"Completato")
            }
        }catch(e:Exception){t?.let{finish(it.id,if(cancelled.contains(it.id))"Annullato" else "Errore",e.message ?: "Connessione interrotta")}}
        finally{incoming=null;ReceiveService.clearIncoming(ctx);gate.set(false)}
    }
    private fun safe(s:String):String{
        var v=s.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"),"_").trim(' ','.').take(160)
        if(v.isBlank()||v.substringBefore('.').uppercase() in setOf("CON","PRN","AUX","NUL","COM1","COM2","COM3","COM4","COM5","COM6","COM7","COM8","COM9","LPT1","LPT2","LPT3","LPT4","LPT5","LPT6","LPT7","LPT8","LPT9"))v="_"+v
        return v.ifBlank{"file"}
    }
    @Synchronized private fun reserve(dir:File,name:String):File{
        dir.mkdirs()
        val ext=if(name.contains('.'))"."+name.substringAfterLast('.') else ""
        val stem=if(ext.isEmpty())name else name.dropLast(ext.length)
        for(i in 0..9999){val f=File(dir,stem+(if(i==0)"" else " ($i)")+ext);if(f.createNewFile())return f}
        throw IOException("Troppi file con lo stesso nome")
    }
    private fun store(f:FileOffer,inp:InputStream,verify:Boolean=true,onProgress:(Long)->Unit):Uri{
        if(Build.VERSION.SDK_INT>=29){
            val r=ctx.contentResolver
            val cv=ContentValues().apply{put(MediaStore.Downloads.DISPLAY_NAME,f.name);put(MediaStore.Downloads.RELATIVE_PATH,"Download/MDO Share");put(MediaStore.Downloads.IS_PENDING,1)}
            val uri=r.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,cv) ?: throw IOException("Impossibile creare file")
            try{
                r.openOutputStream(uri)?.use{out->if(verify)verifyReceive(inp,out,f.size,onProgress) else pump(inp,out,f.size,onProgress)} ?: throw IOException("Impossibile scrivere")
                r.update(uri,ContentValues().apply{put(MediaStore.Downloads.IS_PENDING,0)},null,null)
                return uri
            }catch(e:Exception){r.delete(uri,null,null);throw e}
        }else{
            val dir=ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: File(ctx.filesDir,"received")
            dir.mkdirs();val part=File.createTempFile(".mdo-",".part",dir)
            var target:File?=null
            try{
                part.outputStream().use{if(verify)verifyReceive(inp,it,f.size,onProgress) else pump(inp,it,f.size,onProgress)}
                val dst=reserve(dir,f.name);target=dst
                if(!part.renameTo(dst)){part.copyTo(dst,overwrite=true);part.delete()}
                return FileProvider.getUriForFile(ctx,"${ctx.packageName}.fileprovider",dst)
            }catch(e:Exception){target?.delete();throw e}finally{part.delete()}
        }
    }
    internal fun receiveWeb(rawName:String,size:Long,inp:InputStream,socket:Socket):Uri {
        val f=FileOffer(safe(rawName),size)
        val t=newTransfer(f.name,size,true,"Browser web",1)
        try {
            register(t.id,socket);state(t.id,"In corso")
            val uri=store(f,inp,verify=false){n->progress(t.id,n)}
            addFile(t.id,uri.toString());progress(t.id,size);finish(t.id,"Completato")
            return uri
        } catch(e:Exception) {
            finish(t.id,if(cancelled.contains(t.id))"Annullato" else "Errore",e.message ?: "Connessione interrotta")
            throw e
        }
    }
    private fun verifyReceive(inp:InputStream,out:OutputStream,size:Long,progress:(Long)->Unit){
        val hash=pump(inp,out,size,progress)
        if(readLine(inp,100)!=hash)throw IOException("Verifica SHA-256 non riuscita")
    }
    private data class Prepared(val uri:Uri,val file:File?,val name:String,val size:Long)
    private fun prepare(uri:Uri):Prepared{
        var name="file";var size=-1L
        ctx.contentResolver.query(uri,null,null,null,null)?.use{c->if(c.moveToFirst()){
            val ni=c.getColumnIndex(OpenableColumns.DISPLAY_NAME);val si=c.getColumnIndex(OpenableColumns.SIZE)
            if(ni>=0)name=c.getString(ni) ?: name
            if(si>=0&&!c.isNull(si))size=c.getLong(si)
        }}
        if(size>=0)return Prepared(uri,null,safe(name),size)
        val temp=File.createTempFile("share-",".part",ctx.cacheDir)
        try{
            ctx.contentResolver.openInputStream(uri)?.use{input->temp.outputStream().use{output->input.copyTo(output,256*1024)}} ?: throw IOException("File non leggibile")
            return Prepared(uri,temp,safe(name),temp.length())
        }catch(e:Exception){temp.delete();throw e}
    }
    private fun connectSocket(peer:Peer,tid:String?):SSLSocket{
        val raw=Socket()
        try{
            if(tid!=null)register(tid,raw)
            raw.connect(InetSocketAddress(peer.ip,TCP),7000);raw.soTimeout=12000
            val s=secure(client.socketFactory.createSocket(raw,peer.ip,TCP,true) as SSLSocket)
            if(tid!=null)register(tid,s)
            s.startHandshake()
            val actual=fingerprint(s.session.peerCertificates[0] as X509Certificate)
            if(peer.fp.isNotEmpty()&&peer.fp!=actual){s.close();throw IOException("Identità cambiata: seleziona di nuovo il dispositivo")}
            return s
        }catch(e:Exception){raw.close();throw e}
    }
    fun send(peer:Peer,uri:Uri)=sendMany(peer,listOf(uri))
    fun sendMany(peer:Peer,uris:List<Uri>){
        if(uris.isEmpty())return
        scope.launch{
            val tr=newTransfer(if(uris.size==1)"File" else "${uris.size} file",0,false,peer.name,uris.size)
            val list=mutableListOf<Prepared>()
            try{
                require(uris.size<=MAX_FILES){"Massimo 100 file per invio"}
                for(uri in uris){if(cancelled.contains(tr.id))throw IOException("Annullato");list.add(prepare(uri))}
                require(list.all{it.size in 0..MAX_TOTAL} && list.sumOf{it.size}<=MAX_TOTAL){"Trasferimento troppo grande"}
                update(tr.id){it.copy(name=if(list.size==1)list[0].name else it.name,size=list.sumOf{f->f.size},state="Connessione")}
                connectSocket(peer,tr.id).use{s->
                    s.soTimeout=95000
                    val inp=BufferedInputStream(s.inputStream);val out=BufferedOutputStream(s.outputStream)
                    val a=JSONArray();list.forEach{a.put(JSONObject().put("name",it.name).put("size",it.size))}
                    val actual=fingerprint(s.session.peerCertificates[0] as X509Certificate)
                    update(tr.id){it.copy(state="Attesa conferma",code=code(actual))}
                    line(out,JSONObject().put("v",2).put("kind","offer").put("from",name).put("files",a).toString())
                    when(readLine(inp,100)){
                        "NO"->{finish(tr.id,"Rifiutato");return@launch}
                        "SPACE"->throw IOException("Spazio insufficiente sul destinatario")
                        "OK"->{}
                        else->throw IOException("Destinatario non disponibile")
                    }
                    s.soTimeout=45000;state(tr.id,"In corso");var done=0L
                    for(f in list){
                        val input=f.file?.inputStream() ?: ctx.contentResolver.openInputStream(f.uri) ?: throw IOException("File non leggibile")
                        val hash=input.use{val h=pump(it,out,f.size){n->progress(tr.id,done+n)};if(it.read()!=-1)throw IOException("File modificato durante l'invio");h}
                        line(out,hash)
                        if(readLine(inp,100)!="DONE")throw IOException("File non confermato dal destinatario")
                        done+=f.size;progress(tr.id,done)
                    }
                    finish(tr.id,"Completato")
                }
            }catch(e:Exception){finish(tr.id,if(cancelled.contains(tr.id))"Annullato" else "Errore",e.message ?: "Connessione interrotta")}
            finally{list.forEach{it.file?.delete()}}
        }
    }
    private fun readLine(inp:InputStream,limit:Int=MAX_HEADER):String{
        val b=ByteArrayOutputStream()
        while(b.size()<limit){val x=inp.read();if(x<0)throw EOFException("Connessione interrotta");if(x==10)return b.toString("UTF-8");b.write(x)}
        throw IOException("Messaggio troppo grande")
    }
    private fun line(out:OutputStream,s:String){
        val b=s.toByteArray(Charsets.UTF_8);require(b.size<MAX_HEADER);out.write(b);out.write(10);out.flush()
    }
    private fun pump(inp:InputStream,out:OutputStream,size:Long,progress:(Long)->Unit):String{
        val buf=ByteArray(256*1024);val h=MessageDigest.getInstance("SHA-256");var done=0L
        while(done<size){
            val n=inp.read(buf,0,minOf(buf.size.toLong(),size-done).toInt())
            if(n<0)throw EOFException("File incompleto")
            if(n==0)continue
            out.write(buf,0,n);h.update(buf,0,n);done+=n;progress(done)
        }
        out.flush();return hex(h.digest())
    }
    private fun register(id:String,s:Socket){if(cancelled.contains(id)){s.close();throw IOException("Annullato")};sockets[id]=s}
    fun cancel(id:String){cancelled.add(id);try{sockets[id]?.close()}catch(_:Exception){}}
    @Synchronized private fun newTransfer(name:String,size:Long,incoming:Boolean,peer:String,count:Int):Transfer{
        val t=Transfer(UUID.randomUUID().toString(),name,size,0,incoming,peer,"Preparazione",count)
        transfers=listOf(t)+transfers;return t
    }
    @Synchronized private fun update(id:String,f:(Transfer)->Transfer){transfers=transfers.map{if(it.id==id)f(it)else it}}
    private fun state(id:String,s:String)=update(id){it.copy(state=s)}
    private fun addFile(id:String,uri:String)=update(id){it.copy(files=it.files+uri)}
    private fun progress(id:String,done:Long){
        val now=System.currentTimeMillis()
        if(now-(ticks[id] ?: 0)>150 || transfers.firstOrNull{it.id==id}?.size==done){ticks[id]=now;update(id){it.copy(done=done)}}
    }
    @Synchronized private fun finish(id:String,state:String,error:String=""){
        update(id){it.copy(state=state,error=error.take(240))}
        sockets.remove(id);cancelled.remove(id);ticks.remove(id)
        persistHistory()
    }
    @Synchronized fun removeHistory(id:String){
        // Never cancel active transfers or delete their stored content.
        transfers=HistoryPolicy.remove(transfers,id,active)
        persistHistory()
    }
    @Synchronized private fun persistHistory(){
        val finished=transfers.filter{it.state !in active}.take(100)
        transfers=transfers.filter{it.state in active}+finished
        val a=JSONArray()
        finished.forEach{t->a.put(JSONObject().put("id",t.id).put("name",t.name).put("size",t.size).put("done",t.done).put("incoming",t.incoming).put("peer",t.peer).put("state",t.state).put("count",t.count).put("error",t.error).put("files",JSONArray(t.files)))}
        prefs().edit().putString("history",a.toString()).apply()
    }
}
