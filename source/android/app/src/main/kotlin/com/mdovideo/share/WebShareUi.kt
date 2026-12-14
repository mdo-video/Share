package com.mdovideo.share

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.mdovideo.fluid.FluidEngine

@Composable internal fun WebShareEntry(open:()->Unit){
    val cs=MaterialTheme.colorScheme
    val running=WebPortal.url.isNotEmpty()||DirectHotspot.starting||DirectHotspot.active
    FluidEngine.Panel(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).clickable(onClick=open),radius=22.dp){
        Row(Modifier.fillMaxWidth().padding(15.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(13.dp)){
            WebIcon(Icons.Default.PhoneIphone,48)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)){
                Text("Condividi con QR Code (iPhone)",style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
                Text(if(running)"Riprendi sessione" else "iPhone e Android da browser · anche offline",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight,"Apri",tint=cs.primary)
        }
    }
}

@Composable private fun WebIcon(icon:ImageVector,size:Int=44){
    val cs=MaterialTheme.colorScheme
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(15.dp)).background(cs.primaryContainer),contentAlignment=Alignment.Center){
        Icon(icon,null,tint=cs.onPrimaryContainer,modifier=Modifier.size((size*.53f).dp))
    }
}
@Composable private fun StatusLine(text:String,icon:ImageVector=Icons.Default.Info){
    val cs=MaterialTheme.colorScheme
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
        Icon(icon,null,tint=cs.onSurfaceVariant,modifier=Modifier.size(16.dp))
        Text(text,color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun WebShareScreen(pending:List<Uri>,clearPending:()->Unit,back:()->Unit,direction:String="both"){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val clipboard=LocalClipboardManager.current
    val link=WebPortal.url
    val direct=DirectHotspot.active
    val running=link.isNotEmpty()||DirectHotspot.starting||direct
    var choose by rememberSaveable{mutableStateOf(false)}
    var directConfirm by rememberSaveable{mutableStateOf(false)}
    var stopConfirm by rememberSaveable{mutableStateOf(false)}
    var details by rememberSaveable{mutableStateOf(false)}
    var step by rememberSaveable(DirectHotspot.ssid){mutableStateOf(1)}
    var options by remember{mutableStateOf(emptyList<String>())}
    var selected by remember{mutableStateOf("")}
    val connected=WebPortal.browserReached
    LaunchedEffect(connected){if(connected)step=3}
    val joining=direct&&step==1&&!connected
    val transfer=connected&&step==3
    val wifiPermission=if(Build.VERSION.SDK_INT>=33)Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
    val wifiRequest=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)DirectHotspot.start(ctx) else DirectHotspot.stop("Permesso Wi-Fi necessario per creare una rete.")
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){uris->
        if(uris.isNotEmpty())WebPortal.addFiles(ctx,uris)
    }
    fun leave(){if(running)stopConfirm=true else back()}
    BackHandler{leave()}
    DisposableEffect(running){
        val win=(ctx as? Activity)?.window
        if(running)win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose{win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=18.dp,vertical=8.dp)){
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick={leave()}){Icon(Icons.Default.ArrowBack,"Indietro")}
            Column(Modifier.weight(1f).padding(start=4.dp)){
                Text(when(direction){"receive"->"Ricevi tramite QR Code";"send"->"Invia tramite QR Code";else->"Condividi con QR Code"},style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                Text("Share · connessione locale",style=MaterialTheme.typography.labelMedium,color=cs.onSurfaceVariant)
            }
            if(running)IconButton(onClick={stopConfirm=true}){Icon(Icons.Default.Close,"Termina sessione")}
        }
        Spacer(Modifier.height(12.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()){
            val qrSize=(maxWidth*.65f).coerceIn(136.dp,230.dp)
            LazyColumn(Modifier.fillMaxWidth().widthIn(max=620.dp).align(Alignment.TopCenter),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=12.dp)){
                if(!running){
                    item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=28.dp,hero=true){
                            Column(Modifier.fillMaxWidth().padding(22.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                                Box(Modifier.size(78.dp).clip(CircleShape).background(cs.primaryContainer),contentAlignment=Alignment.Center){
                                    Icon(Icons.Default.WifiTethering,null,tint=cs.onPrimaryContainer,modifier=Modifier.size(38.dp))
                                }
                                Text("Condividi, ovunque",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                                Text("Collega direttamente l’altro dispositivo. Non servono Internet o un router.",color=cs.onSurfaceVariant,textAlign=TextAlign.Center)
                                Button(onClick={directConfirm=true},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){Text("Connessione diretta")}
                            }
                        }
                    }
                    item{
                        FluidEngine.Panel(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable{
                            options=WebPortal.addresses();selected=options.firstOrNull() ?: "";choose=true
                        },radius=20.dp){
                            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                WebIcon(Icons.Default.Wifi)
                                Column(Modifier.weight(1f)){
                                    Text("Usa una rete Wi-Fi",fontWeight=FontWeight.SemiBold)
                                    Text("Se siete già sulla stessa rete",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ChevronRight,"Apri",tint=cs.primary)
                            }
                        }
                    }
                }else if(link.isEmpty()){
                    item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp,hero=true){
                            Column(Modifier.fillMaxWidth().padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp),horizontalAlignment=Alignment.CenterHorizontally){
                                WebIcon(Icons.Default.WifiTethering,66)
                                Text(if(DirectHotspot.starting)"Creo la rete privata…" else "Rete pronta",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                                if(DirectHotspot.starting)LinearProgressIndicator(Modifier.fillMaxWidth())
                                else DirectHotspot.candidates.forEach{ip->OutlinedButton(onClick={DirectHotspot.select(ctx,ip)},modifier=Modifier.fillMaxWidth()){Text(ip)}}
                                TextButton(onClick={DirectHotspot.stop()}){Text("Annulla")}
                            }
                        }
                    }
                }else if(!transfer){
                    item{
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            if(direct)StepDot("1","Rete",joining)
                            if(direct)Box(Modifier.weight(1f).height(1.dp).background(cs.outlineVariant))
                            StepDot(if(direct)"2" else "1","Browser",!joining)
                            Box(Modifier.weight(1f).height(1.dp).background(cs.outlineVariant))
                            StepDot(if(direct)"3" else "2","File",false)
                        }
                    }
                    item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=28.dp,hero=true){
                            Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Text(if(joining)"Collega il dispositivo" else "Apri Share",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                                Text(if(joining)"Inquadra il QR con la fotocamera e unisciti alla rete." else "Inquadra il QR e apri il link nel browser (Safari o Chrome).",style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant,textAlign=TextAlign.Center)
                                val portalLink=link+when(direction){"receive"->"#send";"send"->"#receive";else->""}
                                val payload=if(joining)DirectHotspot.wifiQr else portalLink
                                val qr=remember(payload){
                                    val matrix=QRCodeWriter().encode(payload,BarcodeFormat.QR_CODE,420,420)
                                    val pixels=IntArray(matrix.width*matrix.height){i->if(matrix[i%matrix.width,i/matrix.width])android.graphics.Color.BLACK else android.graphics.Color.WHITE}
                                    Bitmap.createBitmap(pixels,matrix.width,matrix.height,Bitmap.Config.ARGB_8888).asImageBitmap()
                                }
                                Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color.White).padding(10.dp)){
                                    Image(qr,contentDescription=if(joining)"QR Wi-Fi" else "QR Code Share",modifier=Modifier.size(qrSize))
                                }
                                if(joining){
                                    Text(DirectHotspot.ssid,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleMedium)
                                    Button(onClick={step=2;details=false},modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text("Continua")}
                                }else{
                                    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(9.dp)){
                                        if(connected)Icon(Icons.Default.CheckCircle,null,tint=cs.primary,modifier=Modifier.size(17.dp)) else CircularProgressIndicator(Modifier.size(17.dp),strokeWidth=2.dp)
                                        Text(if(connected)"Il browser ha già aperto la sessione" else "In attesa del browser…",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)
                                    }
                                    OutlinedButton(onClick={clipboard.setText(AnnotatedString(portalLink))},modifier=Modifier.fillMaxWidth()){
                                        Icon(Icons.Default.ContentCopy,null,modifier=Modifier.size(18.dp));Spacer(Modifier.width(8.dp));Text("Copia link")
                                    }
                                    if(connected)Button(onClick={step=3},modifier=Modifier.fillMaxWidth()){Text("Torna ai file")} else if(direct)TextButton(onClick={step=1;details=false}){Text("Torna al QR Wi-Fi")}
                                }
                                TextButton(onClick={details=!details}){Text(if(details)"Nascondi dettagli" else "Connessione manuale")}
                                if(details)SelectionContainer{
                                    Column(horizontalAlignment=Alignment.CenterHorizontally){
                                        Text(if(joining)"Password della rete" else "Indirizzo del portale",style=MaterialTheme.typography.labelMedium,color=cs.onSurfaceVariant)
                                        Text(if(joining)DirectHotspot.password else portalLink,style=MaterialTheme.typography.bodySmall,textAlign=TextAlign.Center)
                                    }
                                }
                            }
                        }
                    }
                    item{StatusLine(if(joining)"Se il dispositivo segnala che manca Internet, resta collegato." else "Quando il browser apre l’elenco, qui appariranno i file.")}
                }else{
                    item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp,hero=true){
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                    WebIcon(Icons.Default.PhoneIphone,54)
                                    Column(Modifier.weight(1f)){
                                        Text("Browser collegato",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                                        Text(if(direction=="receive")"Attendo i file dal browser" else "Puoi inviare e ricevere file",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                                    }
                                    Icon(Icons.Default.CheckCircle,null,tint=cs.primary,modifier=Modifier.size(26.dp))
                                }
                                Button(enabled=!WebPortal.busy,onClick={picker.launch("*/*")},modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){
                                    Icon(Icons.Default.Add,null);Spacer(Modifier.width(8.dp));Text(if(WebPortal.busy)"Preparazione…" else "Aggiungi file")
                                }
                                if(pending.isNotEmpty())OutlinedButton(enabled=!WebPortal.busy,onClick={WebPortal.addFiles(ctx,pending);clearPending()},modifier=Modifier.fillMaxWidth()){
                                    Text("Usa i "+pending.size+" file selezionati")
                                }
                                TextButton(onClick={step=2}){Text("Mostra QR Code Share")}
                            }
                        }
                    }
                    if(direction=="receive")item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                            Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                WebIcon(Icons.Default.Download)
                                Column(Modifier.weight(1f)){
                                    Text("Pronto a ricevere",fontWeight=FontWeight.Bold)
                                    Text("Seleziona Invia nel browser e accetta qui la richiesta.",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    item{
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text("File da inviare",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                            Text(WebPortal.files.size.toString(),color=cs.primary,fontWeight=FontWeight.SemiBold)
                        }
                    }
                    if(WebPortal.files.isEmpty())item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                            Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(4.dp)){
                                Text("Nessun file selezionato",fontWeight=FontWeight.Medium)
                                Text("Aggiungi file qui oppure inviali dal browser.",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    items(WebPortal.files,key={it.id}){f->
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=18.dp){
                            FilePreviewRow(PreviewFile(f.uri,f.name,f.size),"Disponibile nel browser"){WebPortal.removeFile(f.id)}
                        }
                    }
                    if(WebPortal.transferred.isNotBlank())item{StatusLine(WebPortal.transferred,Icons.Default.CheckCircle)}
                    item{StatusLine("Puoi ricevere file dal browser in qualsiasi momento.")}
                }
                if(DirectHotspot.error.isNotBlank())item{Text(DirectHotspot.error,color=cs.error,style=MaterialTheme.typography.bodySmall)}
                if(WebPortal.error.isNotBlank())item{Text(WebPortal.error,color=cs.error,style=MaterialTheme.typography.bodySmall)}
            }
        }
        if(running){
            HorizontalDivider(color=cs.outlineVariant)
            Row(Modifier.fillMaxWidth().padding(vertical=10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Icon(Icons.Default.Lock,null,tint=cs.onSurfaceVariant,modifier=Modifier.size(16.dp))
                Text("30 min · HTTP locale non cifrato",style=MaterialTheme.typography.labelSmall,color=cs.onSurfaceVariant,modifier=Modifier.weight(1f))
                TextButton(onClick={stopConfirm=true}){Text("Termina")}
            }
        }
    }
    if(stopConfirm)AlertDialog(onDismissRequest={stopConfirm=false},containerColor=cs.surfaceContainerHigh,icon={Icon(Icons.Default.Close,null)},title={Text("Terminare la sessione?")},text={Text("I trasferimenti in corso verranno interrotti e il link non sarà più valido.")},confirmButton={Button(onClick={stopConfirm=false;DirectHotspot.stop();back()}){Text("Termina")}},dismissButton={TextButton(onClick={stopConfirm=false}){Text("Continua")}})
    if(directConfirm)AlertDialog(onDismissRequest={directConfirm=false},containerColor=cs.surfaceContainerHigh,icon={Icon(Icons.Default.WifiTethering,null,tint=cs.primary)},title={Text("Crea una rete privata")},text={Text("Android creerà una rete temporanea protetta da password, senza Internet. La connessione web non usa TLS: non condividere i QR o la password. Il Wi-Fi precedente potrebbe disconnettersi.")},confirmButton={Button(onClick={
        directConfirm=false
        if(ContextCompat.checkSelfPermission(ctx,wifiPermission)==PackageManager.PERMISSION_GRANTED)DirectHotspot.start(ctx)else wifiRequest.launch(wifiPermission)
    }){Text("Crea rete")}},dismissButton={TextButton(onClick={directConfirm=false}){Text("Annulla")}})
    if(choose)AlertDialog(onDismissRequest={choose=false},containerColor=cs.surfaceContainerHigh,title={Text("Scegli rete")},text={
        Column(Modifier.heightIn(max=320.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Usa soltanto una rete privata fidata: HTTP non cifrato.",color=cs.onSurfaceVariant)
            if(options.isEmpty())Text("Nessuna rete IPv4 privata trovata.")
            options.forEach{ip->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected==ip,{selected=ip});Text(ip)}}
        }
    },confirmButton={Button(enabled=selected.isNotEmpty(),onClick={WebPortal.openSession(ctx,selected);choose=false;step=2}){Text("Avvia")}},dismissButton={TextButton(onClick={choose=false}){Text("Annulla")}})
}

@Composable private fun StepDot(number:String,label:String,active:Boolean){
    val cs=MaterialTheme.colorScheme
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)){
        Box(Modifier.size(25.dp).clip(CircleShape).background(if(active)cs.primary else cs.surfaceContainerHigh),contentAlignment=Alignment.Center){
            Text(number,color=if(active)cs.onPrimary else cs.onSurfaceVariant,style=MaterialTheme.typography.labelMedium,fontWeight=FontWeight.Bold)
        }
        Text(label,style=MaterialTheme.typography.labelMedium,color=if(active)cs.onSurface else cs.onSurfaceVariant,fontWeight=if(active)FontWeight.Bold else FontWeight.Normal)
    }
}
private fun webSize(n:Long):String=when{
    n>=1073741824L->String.format(java.util.Locale.ITALY,"%.1f GB",n/1073741824.0)
    n>=1048576L->String.format(java.util.Locale.ITALY,"%.1f MB",n/1048576.0)
    n>=1024L->String.format(java.util.Locale.ITALY,"%.1f KB",n/1024.0)
    else->"$n B"
}
@Composable internal fun WebIncomingDialog(){
    val r=WebPortal.incoming ?: return
    val cs=MaterialTheme.colorScheme
    AlertDialog(onDismissRequest={r.decision.complete(false)},containerColor=cs.surfaceContainerHigh,icon={WebIcon(Icons.Default.Download,52)},title={Text("File in arrivo")},text={
        Column(verticalArrangement=Arrangement.spacedBy(10.dp)){
            FluidEngine.Panel(Modifier.fillMaxWidth(),radius=16.dp){
                Row(Modifier.padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                    Icon(Icons.Default.Description,null,tint=cs.primary)
                    Column(Modifier.weight(1f)){Text(r.name,fontWeight=FontWeight.SemiBold);Text(webSize(r.size),color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)}
                }
            }
            Text("Da "+r.ip,style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
            Text("Accetta solo se riconosci il mittente. Connessione HTTP locale non cifrata.",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
        }
    },confirmButton={Button(onClick={r.decision.complete(true)}){Text("Accetta")}},dismissButton={TextButton(onClick={r.decision.complete(false)}){Text("Rifiuta")}})
}
