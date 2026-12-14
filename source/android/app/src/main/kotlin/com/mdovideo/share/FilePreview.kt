package com.mdovideo.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.util.LruCache
import android.util.Size
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mdovideo.fluid.FluidEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal data class PreviewFile(val uri:Uri,val name:String,val size:Long=-1,val type:String="")
private data class PreviewPage(val bitmap:Bitmap,val pages:Int=1)
private val thumbCache=object:LruCache<String,Bitmap>(12*1024*1024){
    override fun sizeOf(key:String,value:Bitmap)=value.byteCount
}

private fun kind(f:PreviewFile):String {
    val mime=f.type.lowercase()
    val ext=f.name.substringAfterLast('.',"").lowercase()
    return when{
        mime=="application/pdf"||ext=="pdf"->"pdf"
        mime.startsWith("image/")||ext in setOf("jpg","jpeg","png","heic","heif","webp","gif","bmp","avif")->"image"
        mime.startsWith("video/")||ext in setOf("mov","mp4","mkv","avi","webm","m4v","3gp")->"video"
        mime.startsWith("audio/")||ext in setOf("mp3","wav","aac","flac","m4a")->"audio"
        else->"other"
    }
}
private fun icon(f:PreviewFile)=when(kind(f)){
    "image"->Icons.Default.Image
    "video"->Icons.Default.Movie
    "audio"->Icons.Default.AudioFile
    else->Icons.Default.Description
}

internal fun describeFile(ctx:Context,uri:Uri):PreviewFile {
    var name=uri.lastPathSegment?.substringAfterLast('/') ?: "File"
    var size=-1L
    try{
        ctx.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE),null,null,null)?.use{c->
            if(c.moveToFirst()){
                val ni=c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si=c.getColumnIndex(OpenableColumns.SIZE)
                if(ni>=0&&!c.isNull(ni))name=c.getString(ni) ?: name
                if(si>=0&&!c.isNull(si))size=c.getLong(si)
            }
        }
    }catch(_:Exception){}
    val mime=try{ctx.contentResolver.getType(uri) ?: ""}catch(_:Exception){""}
    return PreviewFile(uri,name,size,mime)
}
private fun sizeLabel(n:Long):String=when{
    n<0->"Dimensione non disponibile"
    n>=1073741824L->String.format(java.util.Locale.ITALY,"%.1f GB",n/1073741824.0)
    n>=1048576L->String.format(java.util.Locale.ITALY,"%.1f MB",n/1048576.0)
    n>=1024L->String.format(java.util.Locale.ITALY,"%.1f KB",n/1024.0)
    else->"$n B"
}
private fun pdf(ctx:Context,uri:Uri,page:Int,edge:Int):PreviewPage?{
    val fd=ctx.contentResolver.openFileDescriptor(uri,"r") ?: return null
    val renderer=try{PdfRenderer(fd)}catch(e:Exception){fd.close();throw e}
    renderer.use{r->
        if(r.pageCount<=0)return null
        r.openPage(page.coerceIn(0,r.pageCount-1)).use{p->
            val scale=edge.toFloat()/maxOf(p.width,p.height).coerceAtLeast(1)
            val b=Bitmap.createBitmap((p.width*scale).roundToInt().coerceAtLeast(1),(p.height*scale).roundToInt().coerceAtLeast(1),Bitmap.Config.ARGB_8888)
            b.eraseColor(android.graphics.Color.WHITE)
            p.render(b,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            return PreviewPage(b,r.pageCount)
        }
    }
}
private fun image(ctx:Context,uri:Uri,edge:Int):Bitmap?{
    if(Build.VERSION.SDK_INT>=28){
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver,uri)){decoder,info,_->
            val s=info.size
            val scale=minOf(1f,edge.toFloat()/maxOf(s.width,s.height).coerceAtLeast(1))
            decoder.setTargetSize((s.width*scale).roundToInt().coerceAtLeast(1),(s.height*scale).roundToInt().coerceAtLeast(1))
            decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }
    val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true}
    ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,bounds)}
    var sample=1
    while(maxOf(bounds.outWidth,bounds.outHeight)/sample>edge*2)sample*=2
    return ctx.contentResolver.openInputStream(uri)?.use{BitmapFactory.decodeStream(it,null,BitmapFactory.Options().apply{inSampleSize=sample})}
}
private fun render(ctx:Context,f:PreviewFile,page:Int,edge:Int):PreviewPage?=try{
    when(kind(f)){
        "pdf"->pdf(ctx,f.uri,page,edge)
        "image","video"->{
            val thumb=if(Build.VERSION.SDK_INT>=29 && (edge<=256||kind(f)=="video"))try{ctx.contentResolver.loadThumbnail(f.uri,Size(edge,edge),null)}catch(_:Exception){null}else null
            val b=thumb ?: if(kind(f)=="image")image(ctx,f.uri,edge) else {
                val r=MediaMetadataRetriever()
                try{
                    r.setDataSource(ctx,f.uri)
                    if(Build.VERSION.SDK_INT>=27)r.getScaledFrameAtTime(-1,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,edge,edge)
                    else null // do not allocate a full-resolution video frame on old devices
                }finally{try{r.release()}catch(_:Exception){}}
            }
            b?.let{PreviewPage(it)}
        }
        else->null
    }
}catch(_:Exception){null}

@Composable internal fun FileThumbnail(f:PreviewFile,modifier:Modifier=Modifier){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val key=f.uri.toString()+"|"+f.size+"|"+f.name
    val b by produceState<Bitmap?>(initialValue=thumbCache.get(key),key1=key){
        if(value==null)value=withContext(Dispatchers.IO){
            render(ctx,f,0,180)?.bitmap?.also{thumbCache.put(key,it)}
        }
    }
    Box(modifier.size(50.dp).clip(RoundedCornerShape(13.dp)).background(cs.primaryContainer),contentAlignment=Alignment.Center){
        b?.let{Image(it.asImageBitmap(),null,modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)}
            ?: Icon(icon(f),null,tint=cs.onPrimaryContainer,modifier=Modifier.size(25.dp))
    }
}
@Composable internal fun FilePreviewRow(f:PreviewFile,subtitle:String="",remove:(()->Unit)?=null){
    var show by remember(f.uri){mutableStateOf(false)}
    val cs=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable{show=true}.heightIn(min=52.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
            FileThumbnail(f)
            Column(Modifier.weight(1f)){
                Text(f.name,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
                Text(sizeLabel(f.size)+(if(subtitle.isNotBlank())" · "+subtitle else ""),style=MaterialTheme.typography.labelSmall,color=cs.onSurfaceVariant)
            }
            Icon(Icons.Default.Visibility,"Anteprima",tint=cs.primary,modifier=Modifier.size(19.dp))
        }
        if(remove!=null)IconButton(onClick=remove){Icon(Icons.Default.Close,"Rimuovi",tint=cs.onSurfaceVariant)}
    }
    if(show)FilePreviewDialog(f){show=false}
}
@Composable internal fun UriPreviewRow(uri:Uri,subtitle:String="",remove:(()->Unit)?=null){
    val ctx=LocalContext.current
    val f by produceState(PreviewFile(uri,"File"),uri){
        value=withContext(Dispatchers.IO){describeFile(ctx,uri)}
    }
    FilePreviewRow(f,subtitle,remove)
}
internal fun openFile(ctx:Context,f:PreviewFile){
    try{
        val intent=Intent(Intent.ACTION_VIEW).setDataAndType(f.uri,f.type.ifBlank{
            when(kind(f)){"pdf"->"application/pdf";"image"->"image/*";"video"->"video/*";"audio"->"audio/*";else->"*/*"}
        }).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(intent)
    }catch(_:Exception){Toast.makeText(ctx,"Nessuna app disponibile per aprire il file",Toast.LENGTH_SHORT).show()}
}
@Composable internal fun FilePreviewDialog(f:PreviewFile,close:()->Unit){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    var page by remember(f.uri){mutableStateOf(0)}
    var pageCount by remember(f.uri){mutableStateOf(1)}
    var loading by remember(f.uri){mutableStateOf(true)}
    val rendered by produceState<PreviewPage?>(null,f.uri,page){
        value=null;loading=true
        val result=withContext(Dispatchers.IO){render(ctx,f,page,1440)}
        value=result
        if(result!=null)pageCount=result.pages
        loading=false
    }
    Dialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false)){
        Surface(Modifier.fillMaxWidth().widthIn(max=640.dp).padding(horizontal=16.dp,vertical=20.dp),shape=RoundedCornerShape(28.dp),color=cs.surfaceContainerHigh,contentColor=cs.onSurface){
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                    FileThumbnail(f)
                    Column(Modifier.weight(1f)){
                        Text("Anteprima",style=MaterialTheme.typography.labelMedium,color=cs.primary)
                        Text(f.name,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                        Text(sizeLabel(f.size),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    }
                    IconButton(onClick=close){Icon(Icons.Default.Close,"Chiudi")}
                }
                BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min=140.dp,max=440.dp).clip(RoundedCornerShape(16.dp)).background(cs.surfaceContainerLowest),contentAlignment=Alignment.Center){
                    if(loading)CircularProgressIndicator(Modifier.size(32.dp))
                    else rendered?.let{r->
                        Image(r.bitmap.asImageBitmap(),"Anteprima di "+f.name,Modifier.fillMaxWidth().heightIn(max=420.dp),contentScale=ContentScale.Fit)
                    } ?: Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
                        Icon(icon(f),null,tint=cs.primary,modifier=Modifier.size(46.dp))
                        Text("Anteprima non disponibile",fontWeight=FontWeight.Medium)
                        Text("Puoi aprire il file con un'app compatibile.",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                    }
                }
                if(kind(f)=="pdf"&&pageCount>1){
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
                        IconButton(enabled=page>0&&!loading,onClick={page--}){Icon(Icons.Default.ChevronLeft,"Pagina precedente")}
                        Text("Pagina "+(page+1)+" di "+pageCount,style=MaterialTheme.typography.labelLarge)
                        IconButton(enabled=page+1<pageCount&&!loading,onClick={page++}){Icon(Icons.Default.ChevronRight,"Pagina successiva")}
                    }
                }
                Button(onClick={openFile(ctx,f)},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                    Icon(if(kind(f)=="video"||kind(f)=="audio")Icons.Default.PlayArrow else Icons.Default.OpenInNew,null,modifier=Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if(kind(f)=="video"||kind(f)=="audio")"Riproduci con…" else "Apri con…")
                }
            }
        }
    }
}
