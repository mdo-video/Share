package com.mdovideo.share

import android.Manifest
import android.os.Build
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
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
    var directConfirm by remember{mutableStateOf(false)}
    var joinStep by remember(DirectHotspot.ssid){mutableStateOf(true)}
    val wifiPermission=if(Build.VERSION.SDK_INT>=33)Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
    val wifiRequest=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)DirectHotspot.start(ctx)else DirectHotspot.stop("Consenti l’accesso ai dispositivi Wi-Fi vicini per creare la rete temporanea.")
    }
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
                if(DirectHotspot.starting){
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text("Creazione rete Wi-Fi temporanea…")
                    TextButton(onClick={DirectHotspot.stop()}){Text("Annulla")}
                }else if(DirectHotspot.active){
                    Text("Rete temporanea: "+DirectHotspot.ssid,fontWeight=FontWeight.Bold)
                    DirectHotspot.candidates.forEach{ip->OutlinedButton(onClick={DirectHotspot.select(ctx,ip)},modifier=Modifier.fillMaxWidth()){Text(ip)}}
                    TextButton(onClick={DirectHotspot.stop()}){Text("Termina rete")}
                }else{
                    Text("Nessun router? Crea una rete privata direttamente dal telefono.",color=cs.onSurfaceVariant)
                    Button(onClick={directConfirm=true},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Connessione diretta")}
                }
                OutlinedButton(onClick={
                    options=WebPortal.addresses()
                    selected=options.firstOrNull() ?: ""
                    choose=true
                },enabled=!DirectHotspot.starting&&!DirectHotspot.active,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("Usa una rete Wi-Fi esistente")}
            }else{
                if(DirectHotspot.active){
                    Text(if(joinStep)"1 · Collega l’iPhone alla rete privata" else "2 · Apri Share in Safari",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                    if(joinStep){
                        Text("Scansiona il primo QR e conferma l’accesso alla rete. Se iPhone segnala che manca Internet, resta collegato.",color=cs.onSurfaceVariant)
                        Text(DirectHotspot.ssid,fontWeight=FontWeight.Bold)
                        SelectionContainer{Text("Password: "+DirectHotspot.password,style=MaterialTheme.typography.bodySmall)}
                    }
                }
                val qrPayload=if(DirectHotspot.active&&joinStep)DirectHotspot.wifiQr else link
                val qr=remember(qrPayload){
                    val matrix=QRCodeWriter().encode(qrPayload,BarcodeFormat.QR_CODE,420,420)
                    val pixels=IntArray(matrix.width*matrix.height){i->if(matrix[i%matrix.width,i/matrix.width])android.graphics.Color.BLACK else android.graphics.Color.WHITE}
                    Bitmap.createBitmap(pixels,matrix.width,matrix.height,Bitmap.Config.ARGB_8888).asImageBitmap()
                }
                Image(qr,contentDescription=if(DirectHotspot.active&&joinStep)"QR code per collegare iPhone alla rete Wi-Fi" else "QR code per aprire Share su iPhone",modifier=Modifier.size(184.dp).align(Alignment.CenterHorizontally).background(Color.White,RoundedCornerShape(8.dp)))
                if(DirectHotspot.active&&joinStep){
                    Button(onClick={joinStep=false},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){Text("iPhone collegato · Avanti")}
                }else{
                    Text("Scansiona il QR con la fotocamera dell'iPhone e apri Safari.",color=cs.onSurfaceVariant)
                    SelectionContainer{Text(link,style=MaterialTheme.typography.bodySmall,color=cs.primary)}
                    if(DirectHotspot.active)TextButton(onClick={joinStep=true}){Text("Mostra QR della rete")}
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                    OutlinedButton(enabled=!DirectHotspot.active||!joinStep,onClick={clipboard.setText(AnnotatedString(link))},modifier=Modifier.weight(1f)){Text("Copia link")}
                    OutlinedButton(onClick={DirectHotspot.stop()},modifier=Modifier.weight(1f)){Text("Termina")}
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
            if(DirectHotspot.error.isNotBlank())Text(DirectHotspot.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
            if(WebPortal.error.isNotBlank())Text(WebPortal.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
        }
    }
    if(directConfirm)AlertDialog(onDismissRequest={directConfirm=false},title={Text("Connessione diretta")},text={
        Text("Android crea una rete Wi-Fi temporanea protetta da password, senza Internet o consumo di dati mobili. Scansiona due QR sull’iPhone: uno per unirti alla rete, uno per aprire Safari. Potresti perdere temporaneamente la connessione Wi-Fi precedente. Il portale HTTP non usa TLS: non condividere QR o password.")
    },confirmButton={Button(onClick={
        directConfirm=false
        if(ContextCompat.checkSelfPermission(ctx,wifiPermission)==PackageManager.PERMISSION_GRANTED)DirectHotspot.start(ctx)else wifiRequest.launch(wifiPermission)
    }){Text("Crea rete")}},dismissButton={TextButton(onClick={directConfirm=false}){Text("Annulla")}})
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
