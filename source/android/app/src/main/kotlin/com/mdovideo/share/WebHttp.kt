package com.mdovideo.share

import java.io.InputStream
import java.io.IOException
import java.io.EOFException
import java.net.URLDecoder
import java.util.Locale
import java.security.MessageDigest

internal data class WebRequest(val method:String,val target:String,val headers:Map<String,String>)

internal object WebHttp {
    private const val MAX_HEADER=16384
    // Fixed-length fingerprint for a snapshot of even very large batches.
    fun batchId(ids:List<String>):String = MessageDigest.getInstance("SHA-256")
        .digest(ids.joinToString(",").toByteArray(Charsets.UTF_8))
        .joinToString(""){String.format(Locale.ROOT,"%02x",it.toInt() and 255)}
    fun directPath(ids:List<String>):String? = if(ids.isEmpty())null else "download-now?batch="+batchId(ids)
    fun request(input:InputStream):WebRequest {
        var count=0
        fun line():String {
            val b=StringBuilder()
            while(true){
                val c=input.read()
                if(c<0)throw EOFException()
                if(++count>MAX_HEADER)throw IOException("Header troppo grande")
                if(c==13){if(input.read()!=10)throw IOException("Header non valido");count++;return b.toString()}
                if(c<32 || c>126)throw IOException("Header non valido")
                b.append(c.toChar())
            }
        }
        val first=line().split(' ')
        if(first.size!=3 || first[0] !in listOf("GET","POST","HEAD") || first[2] !in listOf("HTTP/1.1","HTTP/1.0") || !first[1].startsWith("/") || first[1].startsWith("//"))
            throw IOException("Richiesta non valida")
        val headers=linkedMapOf<String,String>()
        while(true){
            val l=line()
            if(l.isEmpty())break
            val i=l.indexOf(':')
            if(i<=0)throw IOException("Header non valido")
            val k=l.substring(0,i).lowercase(Locale.ROOT)
            if(!k.matches(Regex("[a-z0-9-]+")))throw IOException("Header non valido")
            val value=l.substring(i+1).trim()
            if(headers.put(k,value)!=null && k in listOf("host","content-length","transfer-encoding","origin","range","x-mdo-web"))
                throw IOException("Header duplicato")
        }
        if(headers.containsKey("transfer-encoding"))throw IOException("Upload a blocchi non supportato")
        return WebRequest(first[0],first[1],headers)
    }
    fun name(query:String):String{
        val value=query.split('&').firstOrNull{it.startsWith("name=")}?.substringAfter('=') ?: "file"
        return URLDecoder.decode(value,"UTF-8").take(160).ifBlank{"file"}
    }
    fun range(header:String?,size:Long):LongRange? {
        if(header==null)return if(size==0L)0L..-1L else 0L..(size-1)
        if(size<=0 || !header.startsWith("bytes="))return null
        val x=header.removePrefix("bytes=").split('-')
        if(x.size!=2)return null
        if(x[0].isEmpty()){
            val suffix=x[1].toLongOrNull() ?: return null
            if(suffix<=0)return null
            return (size-minOf(suffix,size))..(size-1)
        }
        val start=x[0].toLongOrNull() ?: return null
        val end=if(x[1].isEmpty())size-1 else x[1].toLongOrNull() ?: return null
        if(start<0 || start>=size || end<start)return null
        return start..minOf(end,size-1)
    }
}
