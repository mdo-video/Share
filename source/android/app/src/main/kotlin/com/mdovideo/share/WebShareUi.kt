package com.mdovideo.share

import android.app.Activity
import android.graphics.Bitmap
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.mdovideo.fluid.FluidEngine

@Composable internal fun WebShareCard(pending:List<Uri>,clearPending:()->Unit){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val clipboard=LocalClipboardManager.current
    var choose by remember{mutableStateOf(false)}
    var showFiles by remember{mutableStateOf(false)}
    var options by remember{mutableStateOf(emptyList<String>())}
    var selected by remember{mutableStateOf("")}
    val link=WebPortal.url
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){uris->
        if(uris.isNotEmpty())WebPortal.addFiles(ctx,uris)
    }
    DisposableEffect(link){
        val win=(ctx as? Activity)?.window
        if(link.isNotEmpty())win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose{win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
    }
    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp){
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                Icon(Icons.Default.Language,null,tint=cs.primary,modifier=Modifier.size(32.dp))
                Column(Modifier.weight(1f)){
                    Text("Condividi con iPhone",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    Text(if(link.isEmpty())"Safari · nessuna app da installare" else "Sessione web attiva",color=cs.onSurfaceVariant)
                }
            }
            if(link.isEmpty()){
                Text("Collega iPhone e Android alla stessa rete Wi-Fi o hotspot.",color=cs.onSurfaceVariant)
                OutlinedButton(onClick={
                    options=WebPortal.addresses()
                    selected=options.firstOrNull() ?: ""
                    choose=true
                },modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Avvia Web Share")}
            }else{
                val qr=remember(link){
                    val matrix=QRCodeWriter().encode(link,BarcodeFormat.QR_CODE,420,420)
                    val pixels=IntArray(matrix.width*matrix.height){i->if(matrix[i%matrix.width,i/matrix.width])android.graphics.Color.BLACK else android.graphics.Color.WHITE}
                    Bitmap.createBitmap(pixels,matrix.width,matrix.height,Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                Image(qr,contentDescription="QR code per aprire Share su iPhone",modifier=Modifier.size(184.dp).align(Alignment.CenterHorizontally).background(Color.White,RoundedCornerShape(8.dp)))
                Text("Scansiona il QR con la fotocamera dell'iPhone e apri Safari.",color=cs.onSurfaceVariant)
                SelectionContainer{Text(link,style=MaterialTheme.typography.bodySmall,color=cs.primary)}
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(onClick={clipboard.setText(AnnotatedString(link))},modifier=Modifier.weight(1f)){Text("Copia link")}
                    OutlinedButton(onClick={WebPortal.closeSession()},modifier=Modifier.weight(1f)){Text("Termina")}
                }
                Text("File da inviare all'iPhone",fontWeight=FontWeight.Bold)
                Button(enabled=!WebPortal.busy,onClick={picker.launch("*/*")},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
                    Text(if(WebPortal.busy)"Preparazione…" else "Aggiungi file")
                }
                if(pending.isNotEmpty())OutlinedButton(enabled=!WebPortal.busy,onClick={WebPortal.addFiles(ctx,pending);clearPending()},modifier=Modifier.fillMaxWidth()){
                    Text("Usa i "+pending.size+" file selezionati")
                }
                if(WebPortal.files.isNotEmpty())TextButton(onClick={showFiles=true}){Text("Gestisci "+WebPortal.files.size+" file disponibili")}
                if(WebPortal.transferred.isNotBlank())Text(WebPortal.transferred,color=cs.primary,style=MaterialTheme.typography.bodySmall)
                Text("Mantieni Share aperta. Sessione valida 30 minuti. Connessione HTTP non cifrata: solo reti private fidate.",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
            }
            if(WebPortal.error.isNotBlank())Text(WebPortal.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
        }
    }
    if(choose)AlertDialog(onDismissRequest={choose=false},title={Text("Avvia Web Share")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Il browser può accedere solo ai file che selezioni e ogni invio verso Android richiede conferma.")
            Text("HTTP non cifrato. Chiunque abbia il link e accesso alla rete può scaricare i file selezionati. Usa una rete privata di cui ti fidi.",color=cs.error)
            if(options.isEmpty())Text("Nessuna rete Wi-Fi/hotspot IPv4 privata trovata.")
            else{
                Text("Seleziona l'indirizzo della rete condivisa:",fontWeight=FontWeight.Medium)
                options.forEach{ip->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected==ip,{selected=ip});Text(ip)}}
            }
        }
    },confirmButton={Button(enabled=selected.isNotEmpty(),onClick={WebPortal.openSession(ctx,selected);choose=false}){Text("Avvia sessione")}},dismissButton={TextButton(onClick={choose=false}){Text("Annulla")}})
    if(showFiles)AlertDialog(onDismissRequest={showFiles=false},title={Text("File disponibili")},text={
        Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState())){
            WebPortal.files.forEach{f->Row(verticalAlignment=Alignment.CenterVertically){
                Column(Modifier.weight(1f)){Text(f.name);Text(webSize(f.size),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)}
                IconButton(onClick={WebPortal.removeFile(f.id)}){Icon(Icons.Default.Close,"Rimuovi")}
            }}
        }
    },confirmButton={TextButton(onClick={showFiles=false}){Text("Chiudi")}})
}
private fun webSize(n:Long):String=when{
    n>=1073741824L->String.format(java.util.Locale.ITALY,"%.1f GB",n/1073741824.0)
    n>=1048576L->String.format(java.util.Locale.ITALY,"%.1f MB",n/1048576.0)
    n>=1024L->String.format(java.util.Locale.ITALY,"%.1f KB",n/1024.0)
    else->"$n B"
}
@Composable internal fun WebIncomingDialog(){
    val r=WebPortal.incoming ?: return
    AlertDialog(onDismissRequest={r.decision.complete(false)},title={Text("File dal browser")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(r.name,fontWeight=FontWeight.Bold)
            Text(webSize(r.size)+" · "+r.ip)
            Text("Accetta solo se sei tu a inviare il file dall'iPhone. La connessione web locale non è cifrata.",color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    },confirmButton={Button(onClick={r.decision.complete(true)}){Text("Accetta")}},dismissButton={TextButton(onClick={r.decision.complete(false)}){Text("Rifiuta")}})
}
