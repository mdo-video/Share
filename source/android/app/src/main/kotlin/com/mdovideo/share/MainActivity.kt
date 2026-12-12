package com.mdovideo.share

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.mdovideo.fluid.FluidEngine
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.Locale

private var sharedUris by mutableStateOf(emptyList<Uri>())
private val active=setOf("Preparazione","Connessione","Attesa conferma","In corso")

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        Engine.start(applicationContext)
        handleShare(intent)
        setContent{
            val dark=isSystemInDarkTheme()
            val cs=if(dark)darkColorScheme(
                primary=Color(0xFFAFC7FF),onPrimary=Color(0xFF142C56),primaryContainer=Color(0xFF283D66),onPrimaryContainer=Color(0xFFDCE7FF),
                background=Color(0xFF101722),surface=Color(0xFF1A2434),surfaceContainer=Color(0xFF1A2434),
                surfaceContainerLowest=Color(0xFF101722),surfaceContainerLow=Color(0xFF16202E),surfaceContainerHigh=Color(0xFF222F42),surfaceContainerHighest=Color(0xFF2C3B50),
                surfaceVariant=Color(0xFF253246),outline=Color(0xFF8293AE),
                onSurface=Color(0xFFEDF2FC),onBackground=Color(0xFFEDF2FC),onSurfaceVariant=Color(0xFFB4C0D4),outlineVariant=Color(0xFF37485F)
            )else lightColorScheme(
                primary=Color(0xFF365DA9),onPrimary=Color.White,primaryContainer=Color(0xFFDCE7FF),onPrimaryContainer=Color(0xFF122952),
                background=Color(0xFFF3F6FB),surface=Color.White,surfaceContainer=Color.White,
                surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFF0F4FA),surfaceContainerHigh=Color(0xFFE6EDF7),surfaceContainerHighest=Color(0xFFDCE6F3),
                surfaceVariant=Color(0xFFE6EDF7),outline=Color(0xFF71829A),
                onSurface=Color(0xFF182537),onBackground=Color(0xFF182537),onSurfaceVariant=Color(0xFF506179),outlineVariant=Color(0xFFD0DAE9)
            )
            SideEffect{
                val transparent=android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(statusBarStyle=if(dark)SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent,transparent),
                    navigationBarStyle=if(dark)SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent,transparent))
            }
            MaterialTheme(colorScheme=cs,shapes=Shapes(large=RoundedCornerShape(20.dp),extraLarge=RoundedCornerShape(28.dp))){
                Surface(Modifier.fillMaxSize(),color=cs.background,contentColor=cs.onBackground){ShareApp()}
            }
        }
    }
    override fun onStart(){super.onStart();Engine.updateForeground(true)}
    override fun onStop(){Engine.updateForeground(false);super.onStop()}
    override fun onDestroy(){if(isFinishing)DirectHotspot.stop();super.onDestroy()}
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);handleShare(intent)}
    @Suppress("DEPRECATION")
    private fun handleShare(i:Intent?){
        if(i==null)return
        val uris=when(i.action){
            Intent.ACTION_SEND->listOfNotNull(if(Build.VERSION.SDK_INT>=33)i.getParcelableExtra(Intent.EXTRA_STREAM,Uri::class.java)else i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))
            Intent.ACTION_SEND_MULTIPLE->(if(Build.VERSION.SDK_INT>=33)i.getParcelableArrayListExtra(Intent.EXTRA_STREAM,Uri::class.java)else i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM))?:emptyList()
            else->emptyList()
        }.filter{it.scheme=="content"}
        if(uris.isNotEmpty()){sharedUris=uris;return}
        if(i.action==Intent.ACTION_SEND){
            val text=i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if(!text.isNullOrBlank()){
                val dir=File(cacheDir,"shared").apply{mkdirs()}
                val f=File(dir,"Condivisione-"+UUID.randomUUID().toString().take(8)+".txt")
                f.writeText(text)
                sharedUris=listOf(FileProvider.getUriForFile(this,"$packageName.fileprovider",f))
            }
        }
    }
}

@Composable
private fun ShareApp(){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val scope=rememberCoroutineScope()
    var tab by rememberSaveable{mutableStateOf(0)}
    var webPage by rememberSaveable{mutableStateOf(false)}
    var receiveChoice by rememberSaveable{mutableStateOf(false)}
    var webDirection by rememberSaveable{mutableStateOf("both")}
    var target by remember{mutableStateOf<Peer?>(null)}
    var ipDialog by remember{mutableStateOf(false)}
    var editName by remember{mutableStateOf(false)}
    var ip by remember{mutableStateOf("")}
    var draft by remember{mutableStateOf("")}
    var update by remember{mutableStateOf<UpdateInfo?>(null)}
    var downloading by remember{mutableStateOf<Float?>(null)}
    var message by remember{mutableStateOf("")}
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){uris->
        if(uris.isNotEmpty()){
            val p=target
            if(p!=null){Engine.sendMany(p,uris);sharedUris=emptyList()}else sharedUris=uris
            tab=0
        }
        target=null
    }
    fun enableBackground(){
        try{ContextCompat.startForegroundService(ctx,Intent(ctx,ReceiveService::class.java))}
        catch(e:Exception){message="Impossibile attivare la ricezione in background."}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->
        if(granted)enableBackground()else message="Consenti le notifiche per ricevere richieste in background."
    }
    fun bg(v:Boolean){
        if(!v){ctx.stopService(Intent(ctx,ReceiveService::class.java));return}
        if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(ctx,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        else enableBackground()
    }
    LaunchedEffect(Unit){update=Updater.check(ctx)}
    LaunchedEffect(sharedUris){if(sharedUris.isNotEmpty())tab=0}
    if(webPage){
        WebShareScreen(sharedUris,{sharedUris=emptyList()},{webPage=false},webDirection)
    }else Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal=16.dp,vertical=8.dp)){
        update?.let{u->
            FluidEngine.Panel(Modifier.fillMaxWidth().padding(bottom=8.dp),radius=18.dp){
                Column(Modifier.fillMaxWidth().padding(12.dp)){
                    Row(verticalAlignment=Alignment.CenterVertically){
                        Column(Modifier.weight(1f)){Text("Aggiornamento disponibile",fontWeight=FontWeight.Bold);Text(u.versionName,color=cs.onSurfaceVariant)}
                        TextButton(enabled=downloading==null,onClick={scope.launch{
                            downloading=0f
                            try{Updater.install(ctx,Updater.download(ctx,u){downloading=it})}
                            catch(e:Exception){message="Download non riuscito"}
                            downloading=null
                        }}){Text("Aggiorna")}
                    }
                    downloading?.let{FluidEngine.Meter(it,Modifier.fillMaxWidth())}
                }
            }
        }
        if(message.isNotEmpty()){Text(message,color=cs.error,style=MaterialTheme.typography.bodySmall);TextButton(onClick={message=""}){Text("Chiudi")}}
        Box(Modifier.weight(1f).fillMaxWidth()){
            when(tab){
                0->LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    item{
                        Text("Share",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                        Text("Condividi con i dispositivi vicini",color=cs.onSurfaceVariant)
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            ShareActionTile("Invia","Foto, video e file",Icons.Default.Upload,Modifier.weight(1f)){target=null;picker.launch("*/*")}
                            ShareActionTile("Ricevi","Da un dispositivo",Icons.Default.Download,Modifier.weight(1f)){receiveChoice=true}
                        }
                    }
                    item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=24.dp,hero=true){
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                                    FluidEngine.Ring(if(Engine.visible)1f else 0f,Modifier.size(76.dp)){
                                        Icon(Icons.Default.Share,null,tint=cs.primary,modifier=Modifier.size(30.dp))
                                    }
                                    Column(Modifier.weight(1f)){
                                        Text(Engine.name,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                                        Text(if(Engine.visible)"Visibile sulla rete locale" else "Ricezione disattivata",color=cs.onSurfaceVariant)
                                        Text(Engine.addresses().joinToString(" · ").ifBlank{"Nessuna rete IPv4 rilevata"},style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                                    }
                                    Switch(checked=Engine.visible,onCheckedChange={Engine.setVisible(ctx,it);if(!it&&Engine.background)bg(false)})
                                }
                                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                    OutlinedButton(onClick={ipDialog=true},modifier=Modifier.weight(1f)){Text("Connetti via IP")}
                                    OutlinedButton(onClick={bg(!Engine.background)},modifier=Modifier.weight(1f)){Text(if(Engine.background)"Stop background" else "Ricevi in background")}
                                }
                            }
                        }
                    }
                    item{WebShareEntry{webDirection=if(sharedUris.isNotEmpty())"send" else "both";webPage=true}}
                    if(sharedUris.isNotEmpty())item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=18.dp){
                            Column(Modifier.fillMaxWidth().padding(vertical=6.dp)){
                                Row(Modifier.fillMaxWidth().padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically){
                                    Column(Modifier.weight(1f)){
                                        Text("${sharedUris.size} file pronti",fontWeight=FontWeight.Bold)
                                        Text("Scegli un destinatario",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick={sharedUris=emptyList()}){Text("Svuota")}
                                }
                                sharedUris.take(5).forEach{uri->key(uri){UriPreviewRow(uri){sharedUris=sharedUris.filterNot{it==uri}}}}
                                if(sharedUris.size>5)Text("+"+(sharedUris.size-5)+" altri file selezionati",modifier=Modifier.padding(12.dp),color=cs.onSurfaceVariant)
                            }
                        }
                    }
                    item{
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Text("Dispositivi vicini",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold,modifier=Modifier.weight(1f))
                            Text("${Engine.peers.size}",color=cs.primary)
                        }
                    }
                    if(Engine.peers.isEmpty())item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=18.dp){
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("Nessun dispositivo rilevato",fontWeight=FontWeight.SemiBold)
                                Text("Apri MDO Share aggiornato sull'altro dispositivo e attiva la visibilità. Usa la stessa rete Wi-Fi o un hotspot. Se non appare, prova l'IP.",color=cs.onSurfaceVariant)
                                TextButton(onClick={ipDialog=true}){Text("Collega manualmente")}
                            }
                        }
                    }
                    items(Engine.peers,key={it.id}){p->
                        FluidEngine.Panel(Modifier.fillMaxWidth().clickable{
                            if(sharedUris.isNotEmpty()){Engine.sendMany(p,sharedUris);sharedUris=emptyList()}
                            else{target=p;picker.launch("*/*")}
                        },radius=18.dp){
                            Row(Modifier.fillMaxWidth().padding(14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
                                Icon(if(p.type=="pc")Icons.Default.Computer else Icons.Default.PhoneAndroid,null,tint=cs.primary,modifier=Modifier.size(32.dp))
                                Column(Modifier.weight(1f)){Text(p.name,fontWeight=FontWeight.Bold);Text(p.ip+" · "+if(p.type=="pc")"Computer" else "Android",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)}
                                Icon(Icons.Default.Send,"Invia",tint=cs.primary)
                            }
                        }
                    }
                    if(Engine.error.isNotBlank())item{Text(Engine.error,color=cs.error,style=MaterialTheme.typography.bodySmall)}
                    item{Text("Trasferimenti recenti",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                    if(Engine.transfers.isEmpty())item{Text("Non hai ancora condiviso file.",color=cs.onSurfaceVariant)}
                    items(Engine.transfers.take(8),key={it.id}){TransferCard(it)}
                }
                1->LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    item{Text("Cronologia",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)}
                    if(Engine.transfers.isEmpty())item{Text("Nessun trasferimento",color=cs.onSurfaceVariant)}
                    items(Engine.transfers,key={it.id}){TransferCard(it)}
                }
                else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text("Impostazioni",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                        Column(Modifier.fillMaxWidth().padding(16.dp)){
                            Text("Identità dispositivo",fontWeight=FontWeight.Bold)
                            Text(Engine.name,color=cs.onSurfaceVariant)
                            TextButton(onClick={draft=Engine.name;editName=true}){Text("Modifica nome")}
                            HorizontalDivider()
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){Text("Ricezione in background");Text("Notifica permanente e richiesta di conferma",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)}
                                Switch(Engine.background,onCheckedChange={bg(it)})
                            }
                            TextButton(onClick={requestTile(ctx)}){Text("Aggiungi ai comandi rapidi")}
                        }
                    }
                    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
                            Text("Privacy e connessione",fontWeight=FontWeight.Bold)
                            Text("TLS sulla rete locale. Confronta il codice del destinatario sui due dispositivi prima di accettare. Nessun server cloud.",color=cs.onSurfaceVariant)
                            Text("I dispositivi possono essere rilevati solo sulla rete locale. Gli hotspot isolati e il firewall possono bloccare le connessioni.",color=cs.onSurfaceVariant)
                            TextButton(onClick={ipDialog=true}){Text("Connessione manuale")}
                        }
                    }
                    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                        Column(Modifier.fillMaxWidth().padding(16.dp)){
                            Text("Versione "+(ctx.packageManager.getPackageInfo(ctx.packageName,0).versionName ?: ""),fontWeight=FontWeight.Bold)
                            TextButton(onClick={scope.launch{message="Controllo in corso…";update=Updater.check(ctx);message=if(update==null)"Nessun aggiornamento rilevato" else "Aggiornamento disponibile"}}){Text("Controlla aggiornamenti")}
                        }
                    }
                }
            }
        }
        FluidEngine.Panel(Modifier.fillMaxWidth().padding(top=8.dp),radius=26.dp){
            Row(Modifier.fillMaxWidth().padding(4.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){
                val labels=listOf("Home","Cronologia","Impostazioni")
                val icons=listOf(Icons.Default.Home,Icons.Default.History,Icons.Default.Settings)
                labels.forEachIndexed{i,label->
                    Column(Modifier.weight(1f).clickable{tab=i}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        val tint=if(i==tab)cs.primary else cs.onSurfaceVariant
                        Box(Modifier.width(52.dp).height(30.dp).background(if(i==tab)cs.primaryContainer else Color.Transparent,RoundedCornerShape(16.dp)),contentAlignment=Alignment.Center){
                            Icon(icons[i],label,tint=tint,modifier=Modifier.size(22.dp))
                        }
                        Text(label,color=tint,style=MaterialTheme.typography.labelSmall,maxLines=1)
                    }
                }
            }
        }
    }
    WebIncomingDialog()
    if(receiveChoice)AlertDialog(onDismissRequest={receiveChoice=false},containerColor=cs.surfaceContainerHigh,title={Text("Ricevi file")},text={
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Da quale dispositivo vuoi ricevere?")
            Button(onClick={receiveChoice=false;webDirection="receive";webPage=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.PhoneIphone,null);Spacer(Modifier.width(8.dp));Text("Da iPhone")}
            OutlinedButton(onClick={receiveChoice=false;Engine.setVisible(ctx,true);message="Ricezione attiva. Apri Share sul mittente e seleziona questo dispositivo."},modifier=Modifier.fillMaxWidth()){Text("Da Android o PC")}
        }
    },confirmButton={TextButton(onClick={receiveChoice=false}){Text("Annulla")}})
    if(ipDialog)AlertDialog(onDismissRequest={ipDialog=false},title={Text("Collega dispositivo")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Inserisci l'indirizzo IPv4 mostrato sull'altro dispositivo. Deve avere Share aperto e visibile.")
            OutlinedTextField(ip,{ip=it},label={Text("Indirizzo IP")},placeholder={Text("192.168.1.25")},singleLine=true)
        }
    },confirmButton={Button(onClick={Engine.connect(ip);ipDialog=false}){Text("Connetti")}},dismissButton={TextButton(onClick={ipDialog=false}){Text("Annulla")}})
    if(editName)AlertDialog(onDismissRequest={editName=false},title={Text("Nome dispositivo")},text={OutlinedTextField(draft,{draft=it},singleLine=true)},confirmButton={Button(onClick={Engine.renameDevice(draft);editName=false}){Text("Salva")}},dismissButton={TextButton(onClick={editName=false}){Text("Annulla")}})
    Engine.incoming?.let{r->AlertDialog(onDismissRequest={r.decision.complete(false)},title={Text("File da "+r.peer)},text={
        Column(Modifier.heightIn(max=340.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
            Text("${r.files.size} file · "+fmt(r.size),fontWeight=FontWeight.Bold)
            Text("Codice destinatario: "+r.code,style=MaterialTheme.typography.titleLarge,color=cs.primary)
            Text("Verifica che il codice coincida con quello mostrato al mittente.",color=cs.onSurfaceVariant)
            r.files.forEach{Text(it.name+" · "+fmt(it.size),style=MaterialTheme.typography.bodySmall)}
        }
    },confirmButton={Button(onClick={r.decision.complete(true)}){Text("Accetta")}},dismissButton={TextButton(onClick={r.decision.complete(false)}){Text("Rifiuta")}})}
}

private fun fmt(b:Long):String=when{
    b>=1073741824L->String.format(Locale.ITALY,"%.1f GB",b/1073741824.0)
    b>=1048576L->String.format(Locale.ITALY,"%.1f MB",b/1048576.0)
    b>=1024L->String.format(Locale.ITALY,"%.1f KB",b/1024.0)
    else->"$b B"
}
@Composable private fun TransferCard(t:Transfer){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val p=if(t.state=="Completato")1f else if(t.size>0)(t.done.toDouble()/t.size).toFloat().coerceIn(0f,1f) else 0f
    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                FluidEngine.Ring(p,Modifier.size(52.dp)){
                    Icon(if(t.incoming)Icons.Default.Download else Icons.Default.Upload,null,tint=cs.primary,modifier=Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)){
                    Text(t.name,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text((if(t.incoming)"Da " else "A ")+t.peer+" · "+fmt(t.size),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    Text(t.state+(if(t.state=="In corso")" · "+(p*100).toInt()+"%" else ""),color=if(t.state=="Errore")cs.error else cs.primary,style=MaterialTheme.typography.labelMedium)
                }
                if(t.state in active)IconButton(onClick={Engine.cancel(t.id)}){Icon(Icons.Default.Close,"Annulla")}
            }
            if(t.state=="Attesa conferma")Text("Confronta il codice: "+t.code,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            if(t.state=="In corso")FluidEngine.Meter(p,Modifier.fillMaxWidth())
            if(t.error.isNotBlank())Text(t.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
            if(t.files.isNotEmpty()){
                t.files.forEach{raw->key(raw){UriPreviewRow(Uri.parse(raw),"Ricevuto")}}
            }
        }
    }
}

@Composable private fun ShareActionTile(title:String,subtitle:String,icon:androidx.compose.ui.graphics.vector.ImageVector,modifier:Modifier,onClick:()->Unit){
    val cs=MaterialTheme.colorScheme
    FluidEngine.Panel(modifier.clip(RoundedCornerShape(22.dp)).clickable(onClick=onClick),radius=22.dp,hero=true){
        Column(Modifier.fillMaxWidth().heightIn(min=112.dp).padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Box(Modifier.size(42.dp).background(cs.primaryContainer,RoundedCornerShape(14.dp)),contentAlignment=Alignment.Center){
                Icon(icon,null,tint=cs.onPrimaryContainer,modifier=Modifier.size(25.dp))
            }
            Text(title,style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
            Text(subtitle,style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
        }
    }
}
