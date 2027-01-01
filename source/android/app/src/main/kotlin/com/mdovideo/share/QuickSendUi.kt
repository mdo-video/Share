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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.mdovideo.fluid.FluidEngine

/** One explicit batch, a fresh local token, Wi-Fi QR when possible. */
@Composable internal fun QuickSendScreen(uris:List<Uri>,back:()->Unit,reselect:()->Unit){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val clipboard=LocalClipboardManager.current
    val link=WebPortal.url
    val running=link.isNotEmpty()||DirectHotspot.starting||DirectHotspot.active
    var selection by rememberSaveable{mutableStateOf(ArrayList(uris))}
    var pageQr by rememberSaveable{mutableStateOf(false)}
    var showAgain by rememberSaveable{mutableStateOf(false)}
    var selectionError by rememberSaveable{mutableStateOf("")}
    var autoTried by rememberSaveable{mutableStateOf(false)}
    var wifiUnavailable by rememberSaveable{mutableStateOf(false)}
    var ownsDirect by rememberSaveable{mutableStateOf(false)}
    var ownedLink by rememberSaveable{mutableStateOf("")}
    var appliedLink by rememberSaveable{mutableStateOf("")}
    var joinWifi by rememberSaveable{mutableStateOf(true)}
    var replaceExisting by rememberSaveable{mutableStateOf(false)}
    var stopConfirm by rememberSaveable{mutableStateOf(false)}
    var manual by rememberSaveable{mutableStateOf(false)}
    var options by remember{mutableStateOf(emptyList<String>())}
    var ip by rememberSaveable{mutableStateOf("")}
    var listOpen by rememberSaveable{mutableStateOf(false)}
    val ownLink=link.isNotEmpty()&&link==ownedLink
    val ownRunning=ownLink||(ownsDirect&&(DirectHotspot.starting||DirectHotspot.active))
    val valid=selection.isNotEmpty()&&selection.size<=WebPortal.MAX_FILES

    fun openWifi(address:String){
        ownsDirect=false;joinWifi=false
        WebPortal.openSession(ctx,address)
        ownedLink=WebPortal.url
    }
    fun tryWifi(){
        if(!valid)return
        autoTried=true
        val address=WebPortal.preferredWifiAddress(ctx)
        wifiUnavailable=address==null
        if(address!=null)openWifi(address)
    }
    fun startDirect(){
        if(!valid)return
        ownsDirect=true;joinWifi=true
        DirectHotspot.start(ctx)
    }
    val wifiPermission=if(Build.VERSION.SDK_INT>=33)Manifest.permission.NEARBY_WIFI_DEVICES else Manifest.permission.ACCESS_FINE_LOCATION
    val requestWifi=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)startDirect()else DirectHotspot.stop("Permesso Wi-Fi necessario per la rete diretta.")
    }
    val morePicker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){chosen->
        if(chosen.isNotEmpty()){
            if(chosen.size>WebPortal.MAX_FILES){selectionError="Seleziona al massimo ${WebPortal.MAX_FILES} file."}
            else if(WebPortal.downloadProgress?.active==true||WebPortal.archiveSending){
                selectionError="Attendi la fine dell’invio prima di cambiare i file."
            }else{
                selectionError=""
                val rotated=WebPortal.restartSameNetwork(ctx)
                if(rotated){
                    selection=ArrayList(chosen);appliedLink="";ownedLink=WebPortal.url
                    joinWifi=false;pageQr=false;showAgain=false;listOpen=false
                }else if(WebPortal.url.isEmpty()){
                    DirectHotspot.stop();ownsDirect=false;selection=ArrayList(chosen);ownedLink="";appliedLink=""
                    pageQr=false;showAgain=false;tryWifi()
                }else selectionError=WebPortal.error
            }
        }
    }
    LaunchedEffect(Unit){
        if(!autoTried && valid){
            autoTried=true
            if(running)replaceExisting=true else tryWifi()
        }
    }
    LaunchedEffect(link,ownsDirect){
        if(ownsDirect&&link.isNotEmpty()&&DirectHotspot.active)ownedLink=link
    }
    LaunchedEffect(link,ownedLink){
        if(valid&&link.isNotEmpty()&&link==ownedLink&&appliedLink!=link){
            appliedLink=link
            WebPortal.addFiles(ctx,selection)
        }
    }
    fun leave(){if(ownRunning)stopConfirm=true else back()}
    BackHandler{leave()}
    DisposableEffect(ownRunning){
        val win=(ctx as? Activity)?.window
        if(ownRunning)win?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose{win?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)}
    }
    val files=if(ownLink)WebPortal.files else emptyList()
    val preparing=ownLink&&(appliedLink!=link||WebPortal.busy)
    val ready=ownLink&&!preparing&&files.isNotEmpty()
    val progress=if(ownLink)WebPortal.downloadProgress else null
    val sending=progress?.active==true||ownLink&&WebPortal.archiveSending
    val done=progress?.state=="sent"&&!sending
    LaunchedEffect(sending){if(sending)showAgain=false}
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=18.dp,vertical=8.dp)){
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick={leave()}){Icon(Icons.Default.ArrowBack,"Indietro")}
            Text("Invia a iPhone",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
            if(ownRunning)IconButton(onClick={stopConfirm=true}){Icon(Icons.Default.Close,"Termina sessione")}
        }
        Box(Modifier.weight(1f).fillMaxWidth()){
            Column(Modifier.align(Alignment.TopCenter).widthIn(max=620.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=10.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp){
                    Row(Modifier.fillMaxWidth().padding(16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                        Box(Modifier.size(46.dp).clip(RoundedCornerShape(14.dp)).background(cs.primaryContainer),contentAlignment=Alignment.Center){
                            Icon(Icons.Default.Description,null,tint=cs.onPrimaryContainer)
                        }
                        Column(Modifier.weight(1f)){
                            Text(when{done->"${files.size} file inviati";ready&&files.size<selection.size->"${files.size} di ${selection.size} file pronti";ready->"${files.size} file pronti";else->"${selection.size} file selezionati"},fontWeight=FontWeight.Bold,style=MaterialTheme.typography.titleLarge)
                            if(ready)Text(quickSize(files.sumOf{it.size}),color=cs.onSurfaceVariant)
                            else Text("Foto, video e documenti originali",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                        }
                        if(!ownRunning)TextButton(onClick=reselect){Text("Cambia")}
                    }
                }
                when{
                    !valid->{
                        Text("Seleziona da 1 a ${WebPortal.MAX_FILES} file.",color=cs.error)
                        Button(onClick=reselect,modifier=Modifier.fillMaxWidth()){Text("Scegli file")}
                    }
                    replaceExisting->{
                        Text("È già aperta un’altra sessione Share. Avvia un nuovo invio per generare un QR privato diverso.")
                        Button(onClick={DirectHotspot.stop();ownsDirect=false;ownedLink="";appliedLink="";replaceExisting=false;tryWifi()},modifier=Modifier.fillMaxWidth()){Text("Nuovo invio")}
                    }
                    preparing||ownsDirect&&DirectHotspot.starting||!autoTried->{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp,hero=true){
                            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(14.dp)){
                                Text(if(preparing)"Preparo i file…" else "Preparo la connessione…",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }
                    ready->{
                        val joining=ownsDirect&&DirectHotspot.active&&joinWifi&&!WebPortal.browserReached
                        val path=WebHttp.directPath(files.map{it.id})
                        val payload=if(joining)DirectHotspot.wifiQr else if(pageQr||path==null)link+"#quick" else link+path
                        if(sending){
                            FluidEngine.Panel(Modifier.fillMaxWidth(),radius=28.dp,hero=true){
                                Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                                    Icon(Icons.Default.Upload,null,tint=cs.primary,modifier=Modifier.size(44.dp))
                                    Text("Invio in corso",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                                    if(progress?.active==true&&progress.total>0){
                                        Text("${(progress.fraction*100).toInt()}%",style=MaterialTheme.typography.displaySmall,fontWeight=FontWeight.Bold,color=cs.primary)
                                        LinearProgressIndicator(progress={progress.fraction},modifier=Modifier.fillMaxWidth())
                                        Text(quickSize(progress.sent)+" / "+quickSize(progress.total),color=cs.onSurfaceVariant)
                                        if(progress.elapsedMs>=1000&&progress.sent>0){
                                            val rate=(progress.sent.toDouble()*1000/progress.elapsedMs).toLong()
                                            if(rate>0)Text(quickSize(rate)+"/s",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                                        }
                                    }else LinearProgressIndicator(Modifier.fillMaxWidth())
                                    Text("Mantieni Share aperta fino al termine.",textAlign=TextAlign.Center,color=cs.onSurfaceVariant)
                                }
                            }
                            OutlinedButton(onClick={stopConfirm=true},modifier=Modifier.fillMaxWidth()){Text("Interrompi invio")}
                        }else if(done&&!showAgain){
                            FluidEngine.Panel(Modifier.fillMaxWidth(),radius=28.dp,hero=true){
                                Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(14.dp)){
                                    Icon(Icons.Default.CheckCircle,null,tint=cs.primary,modifier=Modifier.size(66.dp))
                                    Text("Invio completato",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                                    Text("${progress?.count ?: files.size} file · "+quickSize(progress?.total ?: files.sumOf{it.size}),fontWeight=FontWeight.SemiBold)
                                    Text("I dati sono stati inviati al browser. Controlla i download di Safari sull’iPhone.",color=cs.onSurfaceVariant,textAlign=TextAlign.Center)
                                    Button(onClick={DirectHotspot.stop();back()},modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){Text("Fatto")}
                                    OutlinedButton(onClick={morePicker.launch("*/*")},modifier=Modifier.fillMaxWidth()){Text("Invia altri file")}
                                    TextButton(onClick={showAgain=true}){Text("Mostra di nuovo il QR")}
                                }
                            }
                        }else{
                            FluidEngine.Panel(Modifier.fillMaxWidth(),radius=28.dp,hero=true){
                                Column(Modifier.fillMaxWidth().padding(18.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(10.dp)){
                                    Text(if(joining)"Collega l’iPhone" else if(pageQr)"Apri la pagina file" else "Scansiona e scarica",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,textAlign=TextAlign.Center)
                                    Text(if(joining)"Inquadra il QR e unisciti alla rete privata." else if(pageQr)"Inquadra il QR, poi tocca Scarica." else "Inquadra con Fotocamera e conferma il download in Safari.",color=cs.onSurfaceVariant,textAlign=TextAlign.Center)
                                    QuickQr(payload,if(joining)"QR Wi-Fi privato" else "QR download file")
                                    if(joining){
                                        Text(DirectHotspot.ssid,fontWeight=FontWeight.SemiBold)
                                        Button(onClick={joinWifi=false},modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text("iPhone connesso · Continua")}
                                        Text("Se compare «Nessuna connessione Internet», resta collegato.",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant,textAlign=TextAlign.Center)
                                    }else{
                                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                            if(WebPortal.browserReached)Icon(Icons.Default.CheckCircle,null,tint=cs.primary,modifier=Modifier.size(18.dp))
                                            else CircularProgressIndicator(Modifier.size(16.dp),strokeWidth=2.dp)
                                            Text(when{progress?.state=="error"->"Download interrotto · riprova";progress?.state=="partial"->"Trasferimento parziale";done->"Inviato · puoi scaricare di nuovo";WebPortal.browserReached->"iPhone collegato";else->"In attesa dell’iPhone"},style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
                                        }
                                        if(progress==null&&WebPortal.transferred.isNotBlank())Text(WebPortal.transferred,color=cs.primary,style=MaterialTheme.typography.bodySmall)
                                        Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically){
                                            TextButton(onClick={clipboard.setText(AnnotatedString(payload))}){Icon(Icons.Default.ContentCopy,null,modifier=Modifier.size(18.dp));Spacer(Modifier.width(6.dp));Text("Copia link")}
                                            TextButton(onClick={pageQr=!pageQr}){Text(if(pageQr)"QR diretto" else "QR con elenco")}
                                        }
                                        if(ownsDirect&&DirectHotspot.active&&!WebPortal.browserReached)TextButton(onClick={joinWifi=true}){Text("Mostra QR della rete")}
                                    }
                                }
                            }
                            if(files.size<selection.size)Text("${selection.size-files.size} file non disponibili: controlla la selezione.",style=MaterialTheme.typography.bodySmall,color=cs.error)
                            Text(if(files.size>1)"Un solo ZIP, qualità originale. Su iPhone estrailo dall’app File." else "Il file originale finisce nei download di Safari.",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                            TextButton(onClick={listOpen=!listOpen},modifier=Modifier.fillMaxWidth()){Text(if(listOpen)"Nascondi file" else "Mostra file selezionati")}
                            if(listOpen)FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                                Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                                    files.take(20).forEach{f->Text(f.name+" · "+quickSize(f.size),style=MaterialTheme.typography.bodySmall)}
                                    if(files.size>20)Text("+ altri ${files.size-20} file",color=cs.onSurfaceVariant)
                                }
                            }
                            if(done)Button(onClick={DirectHotspot.stop();back()},modifier=Modifier.fillMaxWidth()){Text("Fatto")}
                            else OutlinedButton(onClick={stopConfirm=true},modifier=Modifier.fillMaxWidth()){Text("Termina invio")}
                        }
                    }
                    ownLink->{
                        Text("Nessun file leggibile. Scegli di nuovo i file.",color=cs.error)
                        Button(onClick={DirectHotspot.stop();ownedLink="";ownsDirect=false;reselect()},modifier=Modifier.fillMaxWidth()){Text("Scegli altri file")}
                    }
                    ownsDirect&&DirectHotspot.active->{
                        Text("Rete privata pronta. Seleziona l’indirizzo della rete per continuare.")
                        DirectHotspot.candidates.forEach{address->OutlinedButton(onClick={DirectHotspot.select(ctx,address)},modifier=Modifier.fillMaxWidth()){Text(address)}}
                        TextButton(onClick={DirectHotspot.stop();ownsDirect=false}){Text("Annulla rete diretta")}
                    }
                    else->{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp,hero=true){
                            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Text("Collega i dispositivi",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                                Text("Se siete sullo stesso Wi-Fi privato, Share prepara subito il QR. Altrimenti crea una rete diretta.",color=cs.onSurfaceVariant)
                                if(wifiUnavailable)Text("Nessuna rete Wi-Fi utilizzabile rilevata.",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                                Button(onClick={
                                    if(ContextCompat.checkSelfPermission(ctx,wifiPermission)==PackageManager.PERMISSION_GRANTED)startDirect()else requestWifi.launch(wifiPermission)
                                },modifier=Modifier.fillMaxWidth().heightIn(min=50.dp)){Text("Crea rete diretta")}
                                OutlinedButton(onClick={tryWifi()},modifier=Modifier.fillMaxWidth()){Text("Riprova Wi-Fi")}
                                Text("La rete diretta è privata ma senza Internet e potrebbe disconnettere il Wi-Fi attuale.",style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                                TextButton(onClick={options=WebPortal.addresses();ip=options.singleOrNull()?:"";manual=true}){Text("Altra rete / hotspot")}
                            }
                        }
                    }
                }
                if(selectionError.isNotBlank())Text(selectionError,color=cs.error,style=MaterialTheme.typography.bodySmall)
                if(DirectHotspot.error.isNotBlank()&&ownsDirect)Text(DirectHotspot.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
                if(WebPortal.error.isNotBlank())Text(WebPortal.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
            }
        }
        if(ownRunning)Text("Rete privata fidata · QR riservato · HTTP locale",style=MaterialTheme.typography.labelSmall,color=cs.onSurfaceVariant,modifier=Modifier.padding(vertical=8.dp))
    }
    if(stopConfirm)AlertDialog(onDismissRequest={stopConfirm=false},title={Text("Terminare l’invio?")},text={Text("Il QR scadrà e gli eventuali download in corso verranno interrotti.")},confirmButton={Button(onClick={stopConfirm=false;DirectHotspot.stop();back()}){Text("Termina")}},dismissButton={TextButton(onClick={stopConfirm=false}){Text("Continua")}})
    if(manual)AlertDialog(onDismissRequest={manual=false},title={Text("Rete locale")},text={
        Column(Modifier.heightIn(max=280.dp).verticalScroll(rememberScrollState())){
            Text("L’iPhone deve essere collegato alla stessa rete privata.")
            if(options.isEmpty())Text("Nessun indirizzo IPv4 disponibile.",color=cs.error)
            options.forEach{address->Row(verticalAlignment=Alignment.CenterVertically){RadioButton(selected=ip==address,onClick={ip=address});Text(address)}}
        }
    },confirmButton={Button(enabled=ip.isNotEmpty(),onClick={manual=false;openWifi(ip)}){Text("Mostra QR")}},dismissButton={TextButton(onClick={manual=false}){Text("Annulla")}})
}

@Composable private fun QuickQr(payload:String,description:String){
    val qr=remember(payload){
        val matrix=QRCodeWriter().encode(payload,BarcodeFormat.QR_CODE,420,420)
        val pixels=IntArray(matrix.width*matrix.height){i->if(matrix[i%matrix.width,i/matrix.width])android.graphics.Color.BLACK else android.graphics.Color.WHITE}
        Bitmap.createBitmap(pixels,matrix.width,matrix.height,Bitmap.Config.ARGB_8888).asImageBitmap()
    }
    Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Color.White).padding(10.dp)){
        Image(qr,contentDescription=description,modifier=Modifier.size(228.dp))
    }
}

private fun quickSize(bytes:Long):String=when{
    bytes>=1073741824L->String.format(java.util.Locale.ITALY,"%.1f GB",bytes/1073741824.0)
    bytes>=1048576L->String.format(java.util.Locale.ITALY,"%.1f MB",bytes/1048576.0)
    bytes>=1024L->String.format(java.util.Locale.ITALY,"%.1f KB",bytes/1024.0)
    else->"$bytes B"
}
