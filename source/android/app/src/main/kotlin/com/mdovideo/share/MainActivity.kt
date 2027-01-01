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
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import androidx.compose.material.icons.outlined.*
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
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
private var quickRequestedUris by mutableStateOf(emptyList<Uri>())
private val active=setOf("Preparazione","Connessione","Attesa conferma","In corso")

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        Engine.start(applicationContext)
        // The quick screen restores its batch/QR on configuration changes; do not replay the alias intent.
        if(savedInstanceState==null || (sharedUris.isEmpty() && intent?.component?.className!="$packageName.QuickSendAlias"))handleShare(intent)
        setContent{
            val appearance=getSharedPreferences("share_appearance",android.content.Context.MODE_PRIVATE)
            var themeMode by remember{mutableStateOf(appearance.getString("theme","auto")?.takeIf{it in listOf("auto","light","dark")} ?: "auto")}
            val systemDark=isSystemInDarkTheme()
            val dark=when(themeMode){"dark"->true;"light"->false;else->systemDark}
            val cs=if(dark)darkColorScheme(
                primary=Color(0xFF79E5BC),onPrimary=Color(0xFF093C2C),primaryContainer=Color(0xFF214D3D),onPrimaryContainer=Color(0xFFBDF5DC),
                background=Color(0xFF0C201A),surface=Color(0xFF19332A),surfaceContainer=Color(0xFF19332A),
                surfaceContainerLowest=Color(0xFF0C201A),surfaceContainerLow=Color(0xFF142C24),surfaceContainerHigh=Color(0xFF224036),surfaceContainerHighest=Color(0xFF2C4E40),
                surfaceVariant=Color(0xFF263E35),outline=Color(0xFF829D90),
                onSurface=Color(0xFFF0F7F2),onBackground=Color(0xFFF0F7F2),onSurfaceVariant=Color(0xFFB1C9BD),outlineVariant=Color(0xFF365447)
            )else lightColorScheme(
                primary=Color(0xFF246B50),onPrimary=Color.White,primaryContainer=Color(0xFFD5EDDF),onPrimaryContainer=Color(0xFF174936),
                background=Color(0xFFF3F7F4),surface=Color.White,surfaceContainer=Color.White,
                surfaceContainerLowest=Color.White,surfaceContainerLow=Color(0xFFEDF3EF),surfaceContainerHigh=Color(0xFFE3EEE7),surfaceContainerHighest=Color(0xFFD6E8DD),
                surfaceVariant=Color(0xFFE3EEE7),outline=Color(0xFF71887A),
                onSurface=Color(0xFF18372A),onBackground=Color(0xFF18372A),onSurfaceVariant=Color(0xFF506B5C),outlineVariant=Color(0xFFC9DCD0)
            )
            SideEffect{
                val transparent=android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(statusBarStyle=if(dark)SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent,transparent),
                    navigationBarStyle=if(dark)SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent,transparent))
            }
            MaterialTheme(colorScheme=cs,typography=shareTypography(),shapes=Shapes(large=RoundedCornerShape(20.dp),extraLarge=RoundedCornerShape(28.dp))){
                Surface(Modifier.fillMaxSize(),color=cs.background,contentColor=cs.onBackground){ShareApp(themeMode){mode->themeMode=mode;appearance.edit().putString("theme",mode).apply()}}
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
        if(uris.isNotEmpty()){
            sharedUris=uris
            if(i.component?.className=="$packageName.QuickSendAlias")quickRequestedUris=uris
            return
        }
        if(i.action==Intent.ACTION_SEND){
            val text=i.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
            if(!text.isNullOrBlank()){
                val dir=File(cacheDir,"shared").apply{mkdirs()}
                val f=File(dir,"Condivisione-"+UUID.randomUUID().toString().take(8)+".txt")
                f.writeText(text)
                sharedUris=listOf(FileProvider.getUriForFile(this,"$packageName.fileprovider",f))
                if(i.component?.className=="$packageName.QuickSendAlias")quickRequestedUris=sharedUris
            }
        }
    }
}

@Composable
private fun ShareApp(themeMode:String,changeTheme:(String)->Unit){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val scope=rememberCoroutineScope()
    var tab by rememberSaveable{mutableStateOf(0)}
    var webPage by rememberSaveable{mutableStateOf(false)}
    var receiveChoice by rememberSaveable{mutableStateOf(false)}
    var webDirection by rememberSaveable{mutableStateOf("both")}
    var quickUris by rememberSaveable{mutableStateOf(arrayListOf<Uri>())}
    var quickGeneration by rememberSaveable{mutableStateOf(0)}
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
    fun startQuick(uris:List<Uri>){
        if(uris.isEmpty())return
        quickUris=ArrayList(uris);quickGeneration++;tab=0;webDirection="quick";webPage=true
    }
    val quickPicker=rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()){uris->
        if(uris.isNotEmpty()){sharedUris=uris;startQuick(uris)}
    }
    LaunchedEffect(quickRequestedUris){
        if(quickRequestedUris.isNotEmpty()){startQuick(quickRequestedUris);quickRequestedUris=emptyList()}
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
        if(webDirection=="quick")key(quickGeneration){
            QuickSendScreen(quickUris,{if(sharedUris==quickUris)sharedUris=emptyList();quickUris=arrayListOf();webPage=false},{quickPicker.launch("*/*")})
        }else WebShareScreen(sharedUris,{sharedUris=emptyList()},{webPage=false},webDirection)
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
                        Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=8.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)){
                            Image(painterResource(R.drawable.share_brand_logo),"Logo Share",Modifier.size(64.dp).clip(RoundedCornerShape(19.dp)))
                            Column(Modifier.weight(1f)){
                                Text("Share",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                                Text("Condividi con i dispositivi vicini",style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
                            }
                        }
                    }
                    item{WebShareEntry(sharedUris.size){if(sharedUris.isNotEmpty())startQuick(sharedUris)else quickPicker.launch("*/*")}}
                    item{
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)){
                            ShareActionTile("Invia","Android e PC",Icons.Outlined.Upload,Modifier.weight(1f),true){target=null;picker.launch("*/*")}
                            ShareActionTile("Ricevi","Da un dispositivo",Icons.Outlined.Download,Modifier.weight(1f),false){receiveChoice=true}
                        }
                    }
                    item{TextButton(onClick={webDirection="both";webPage=true},modifier=Modifier.fillMaxWidth()){Text("Altre opzioni QR Code")}}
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
                            Text("${Engine.peers.size}",style=MaterialTheme.typography.labelLarge,color=cs.primary)
                        }
                    }
                    if(Engine.peers.isEmpty())item{
                        FluidEngine.Panel(Modifier.fillMaxWidth(),radius=18.dp){
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                                Text("Nessun dispositivo rilevato",fontWeight=FontWeight.SemiBold)
                                Text("Apri Share su un altro dispositivo della rete.",style=MaterialTheme.typography.bodyMedium,color=cs.onSurfaceVariant)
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
                                Box(Modifier.size(45.dp).background(cs.primaryContainer,RoundedCornerShape(13.dp)),contentAlignment=Alignment.Center){
                                    Icon(if(p.type=="pc")Icons.Outlined.Computer else Icons.Outlined.PhoneAndroid,null,tint=cs.primary,modifier=Modifier.size(25.dp))
                                }
                                Column(Modifier.weight(1f)){Text(p.name,fontWeight=FontWeight.SemiBold,style=MaterialTheme.typography.titleMedium);Text(if(p.type=="pc")"Computer" else "Android",color=cs.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)}
                                Icon(Icons.Outlined.ChevronRight,"Invia",tint=cs.onSurfaceVariant)
                            }
                        }
                    }
                    if(Engine.error.isNotBlank())item{Text(Engine.error,color=cs.error,style=MaterialTheme.typography.bodySmall)}
                    if(Engine.transfers.isNotEmpty())item{Text("Trasferimenti recenti",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                    item{Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
                        Box(Modifier.size(8.dp).background(if(Engine.visible)cs.primary else cs.outline,RoundedCornerShape(4.dp)))
                        Spacer(Modifier.width(8.dp));Text(if(Engine.visible)"Visibile sulla rete locale" else "Ricezione disattivata",style=MaterialTheme.typography.labelMedium,color=cs.onSurfaceVariant,modifier=Modifier.weight(1f));TextButton(onClick={tab=2}){Text("Gestisci")}
                    }}
                    items(Engine.transfers.take(8),key={it.id}){TransferCard(it)}
                }
                1->LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(10.dp)){
                    item{Text("Cronologia",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)}
                    if(Engine.transfers.isEmpty())item{Text("Nessun trasferimento",color=cs.onSurfaceVariant)}
                    items(Engine.transfers,key={it.id}){TransferCard(it)}
                }
                else->Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    Text("Impostazioni",style=MaterialTheme.typography.headlineLarge,fontWeight=FontWeight.Bold)
                    ShareAppearance(themeMode,changeTheme)
                    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
                        Column(Modifier.fillMaxWidth().padding(16.dp)){
                            Text("Identità dispositivo",fontWeight=FontWeight.Bold)
                            Text(Engine.name,color=cs.onSurfaceVariant)
                            TextButton(onClick={draft=Engine.name;editName=true}){Text("Modifica nome")}
                            HorizontalDivider()
                            Row(verticalAlignment=Alignment.CenterVertically){
                                Column(Modifier.weight(1f)){
                                    Text("Visibilità sulla rete")
                                    Text(Engine.addresses().joinToString(" · ").ifBlank{"Nessuna rete IPv4 rilevata"},style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                                }
                                Switch(Engine.visible,onCheckedChange={Engine.setVisible(ctx,it);if(!it&&Engine.background)bg(false)})
                            }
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
                val icons=listOf(Icons.Outlined.Home,Icons.Outlined.History,Icons.Outlined.Settings)
                labels.forEachIndexed{i,label->
                    Column(Modifier.weight(1f).clickable{tab=i}.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally){
                        val tint=if(i==tab)cs.primary else cs.onSurfaceVariant
                        Box(Modifier.width(66.dp).height(32.dp).background(if(i==tab)cs.primaryContainer else Color.Transparent,RoundedCornerShape(16.dp)),contentAlignment=Alignment.Center){
                            Icon(icons[i],label,tint=tint,modifier=Modifier.size(22.dp))
                        }
                        Text(label,color=tint,style=MaterialTheme.typography.labelSmall,fontWeight=if(i==tab)FontWeight.SemiBold else FontWeight.Normal,maxLines=1)
                    }
                }
            }
        }
    }
    WebIncomingDialog()
    if(receiveChoice)AlertDialog(onDismissRequest={receiveChoice=false},containerColor=cs.surfaceContainerHigh,title={Text("Ricevi file")},text={
        Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Text("Da quale dispositivo vuoi ricevere?")
            Button(onClick={receiveChoice=false;webDirection="receive";webPage=true},modifier=Modifier.fillMaxWidth()){Icon(Icons.Default.PhoneIphone,null);Spacer(Modifier.width(8.dp));Text("Da browser (QR Code)")}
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
@OptIn(ExperimentalFoundationApi::class)
@Composable private fun TransferCard(t:Transfer){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    var menu by remember(t.id){mutableStateOf(false)}
    var selected by remember(t.id){mutableStateOf<PreviewFile?>(null)}
    var preview by remember(t.id){mutableStateOf<PreviewFile?>(null)}
    var details by remember(t.id){mutableStateOf(false)}
    var remove by remember(t.id){mutableStateOf(false)}
    val finished=t.state !in active
    val single by produceState<PreviewFile?>(null,t.files,menu){
        value=if(menu&&t.files.size==1)withContext(Dispatchers.IO){describeFile(ctx,Uri.parse(t.files.first()))}else null
    }
    fun showMenu(file:PreviewFile?=null){selected=file;menu=true}
    val p=if(t.state=="Completato")1f else if(t.size>0)(t.done.toDouble()/t.size).toFloat().coerceIn(0f,1f) else 0f
    FluidEngine.Panel(Modifier.fillMaxWidth(),radius=20.dp){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).then(if(finished)Modifier.combinedClickable(onClick={showMenu()},onLongClick={showMenu()},onLongClickLabel="Operazioni trasferimento") else Modifier),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
                FluidEngine.Ring(p,Modifier.size(52.dp)){
                    Icon(if(t.incoming)Icons.Default.Download else Icons.Default.Upload,null,tint=cs.primary,modifier=Modifier.size(20.dp))
                }
                Column(Modifier.weight(1f)){
                    Text(t.name,fontWeight=FontWeight.Bold,maxLines=2,overflow=TextOverflow.Ellipsis)
                    Text((if(t.incoming)"Da " else "A ")+t.peer+" · "+fmt(t.size),style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
                    Text(t.state+(if(t.state=="In corso")" · "+(p*100).toInt()+"%" else ""),color=if(t.state=="Errore")cs.error else cs.primary,style=MaterialTheme.typography.labelMedium)
                }
                if(t.state in active)IconButton(onClick={Engine.cancel(t.id)}){Icon(Icons.Default.Close,"Annulla")}
                else IconButton(onClick={showMenu()}){Icon(Icons.Default.MoreVert,"Operazioni trasferimento")}
            }
            if(t.state=="Attesa conferma")Text("Confronta il codice: "+t.code,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.Bold)
            if(t.state=="In corso")FluidEngine.Meter(p,Modifier.fillMaxWidth())
            if(t.error.isNotBlank())Text(t.error,color=cs.error,style=MaterialTheme.typography.bodySmall)
            if(t.files.isNotEmpty()){
                t.files.forEach{raw->key(raw){if(finished)HistoryFileRow(Uri.parse(raw),onPreview={preview=it},onMenu={showMenu(it)}) else UriPreviewRow(Uri.parse(raw),"Ricevuto")}}
            }
        }
    }
    if(menu&&finished){
        val file=selected ?: single
        val uris=selected?.let{listOf(it.uri)} ?: t.files.map(Uri::parse)
        AlertDialog(onDismissRequest={menu=false},title={Text(selected?.name ?: t.name,maxLines=2,overflow=TextOverflow.Ellipsis)},text={
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())){
                if(file!=null){
                    HistoryAction(Icons.Default.Visibility,"Anteprima"){menu=false;preview=file}
                    HistoryAction(Icons.Default.OpenInNew,"Apri con…"){menu=false;openFile(ctx,file)}
                }
                if(uris.isNotEmpty())HistoryAction(Icons.Default.Share,"Condividi nuovamente"){menu=false;shareHistoryFiles(ctx,uris)}
                HistoryAction(Icons.Default.ContentCopy,"Copia nome"){
                    menu=false;(ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Nome file",selected?.name ?: t.name));Toast.makeText(ctx,"Nome copiato",Toast.LENGTH_SHORT).show()
                }
                HistoryAction(Icons.Default.Info,"Dettagli trasferimento"){menu=false;details=true}
                HorizontalDivider(Modifier.padding(vertical=4.dp))
                HistoryAction(Icons.Default.DeleteOutline,"Rimuovi dalla cronologia",danger=true){menu=false;remove=true}
            }
        },confirmButton={TextButton(onClick={menu=false}){Text("Chiudi")}})
    }
    preview?.let{file->FilePreviewDialog(file){preview=null}}
    if(details)AlertDialog(onDismissRequest={details=false},title={Text("Dettagli trasferimento")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text(t.name,fontWeight=FontWeight.Bold)
            Text((if(t.incoming)"Ricevuto da " else "Inviato a ")+t.peer)
            Text("Dimensione: "+fmt(t.size));Text("File: "+t.count);Text("Stato: "+t.state)
            if(t.error.isNotBlank())Text(t.error,color=cs.error)
        }
    },confirmButton={TextButton(onClick={details=false}){Text("Chiudi")}})
    if(remove)AlertDialog(onDismissRequest={remove=false},title={Text("Rimuovere il trasferimento?")},text={Text("La voce e le anteprime saranno rimosse dalla cronologia. I file ricevuti resteranno sul dispositivo.")},confirmButton={TextButton(onClick={remove=false;Engine.removeHistory(t.id)}){Text("Rimuovi",color=cs.error)}},dismissButton={TextButton(onClick={remove=false}){Text("Annulla")}})
}

@Composable private fun HistoryAction(icon:androidx.compose.ui.graphics.vector.ImageVector,label:String,danger:Boolean=false,action:()->Unit){
    val color=if(danger)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
    TextButton(onClick=action,modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)){
            Icon(icon,null,tint=color,modifier=Modifier.size(22.dp));Text(label,color=color,modifier=Modifier.weight(1f))
        }
    }
}

private fun shareHistoryFiles(ctx:android.content.Context,uris:List<Uri>){
    if(uris.isEmpty())return
    try{
        val mime=uris.map{ctx.contentResolver.getType(it) ?: "application/octet-stream"}.distinct().singleOrNull() ?: "*/*"
        val intent=Intent(if(uris.size==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).setType(mime)
        if(uris.size==1)intent.putExtra(Intent.EXTRA_STREAM,uris.first()) else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM,ArrayList(uris))
        intent.clipData=ClipData.newUri(ctx.contentResolver,"File Share",uris.first()).also{clip->uris.drop(1).forEach{clip.addItem(ClipData.Item(it))}}
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(intent,"Condividi file"))
    }catch(_:Exception){Toast.makeText(ctx,"File non disponibile per la condivisione",Toast.LENGTH_SHORT).show()}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun HistoryFileRow(uri:Uri,onPreview:(PreviewFile)->Unit,onMenu:(PreviewFile)->Unit){
    val ctx=LocalContext.current
    val cs=MaterialTheme.colorScheme
    val file by produceState(PreviewFile(uri,"File"),uri){value=withContext(Dispatchers.IO){describeFile(ctx,uri)}}
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).combinedClickable(onClick={onPreview(file)},onLongClick={onMenu(file)},onLongClickLabel="Operazioni file").padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        FileThumbnail(file)
        Column(Modifier.weight(1f)){
            Text(file.name,fontWeight=FontWeight.SemiBold,maxLines=2,overflow=TextOverflow.Ellipsis)
            Text((if(file.size>=0)fmt(file.size)+" · " else "")+"Ricevuto",style=MaterialTheme.typography.labelSmall,color=cs.onSurfaceVariant)
        }
        Icon(Icons.Default.Visibility,"Anteprima",tint=cs.primary,modifier=Modifier.size(19.dp))
    }
}

@Composable private fun ShareActionTile(title:String,subtitle:String,icon:androidx.compose.ui.graphics.vector.ImageVector,modifier:Modifier,send:Boolean,onClick:()->Unit){
    val cs=MaterialTheme.colorScheme
    val dark=cs.background.luminance()<.4f
    val shape=RoundedCornerShape(24.dp)
    val upper=if(dark){if(send)Color(0xFF176846) else Color(0xFF235456)}else if(send)Color(0xFFD9F0E2) else Color(0xFFDCEFED)
    val lower=if(dark){if(send)Color(0xFF163C2C) else Color(0xFF183B3D)}else if(send)Color(0xFFC2E5D0) else Color(0xFFC9E4DF)
    Box(modifier.clip(shape).background(Brush.linearGradient(listOf(upper,lower)))
        .border(1.dp,Brush.linearGradient(listOf(lerp(upper,cs.primary,.38f),lower)),shape)
        .clickable(onClick=onClick)){
        Column(Modifier.fillMaxWidth().heightIn(min=146.dp).padding(horizontal=16.dp,vertical=18.dp),verticalArrangement=Arrangement.Center){
            Icon(icon,null,tint=if(dark)Color(0xFF97EBD2) else cs.primary,modifier=Modifier.size(37.dp))
            Spacer(Modifier.height(13.dp))
            Text(title,style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold,color=cs.onSurface)
            Text(subtitle,style=MaterialTheme.typography.bodySmall,color=cs.onSurfaceVariant)
        }
    }
}
