package com.mdovideo.share

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.net.Inet4Address
import java.net.NetworkInterface

internal object DirectHotspot {
    private val handler=Handler(Looper.getMainLooper())
    private var reservation:WifiManager.LocalOnlyHotspotReservation?=null
    private var generation=0L
    var starting by mutableStateOf(false);private set
    var ssid by mutableStateOf("");private set
    var password by mutableStateOf("");private set
    var error by mutableStateOf("");private set
    var candidates by mutableStateOf(emptyList<String>());private set
    val active:Boolean get()=ssid.isNotEmpty()
    val wifiQr:String get()=WifiJoinQr.encode(ssid,password)

    private data class Address(val iface:String,val ip:String)
    private fun interfaces():List<Address> = try{
        NetworkInterface.getNetworkInterfaces().toList().filter{it.isUp && !it.isLoopback}
            .flatMap{iface->iface.inetAddresses.toList().filterIsInstance<Inet4Address>()
                .filter{it.isSiteLocalAddress}.map{Address(iface.name,it.hostAddress ?: "")}}
            .filter{it.ip.isNotBlank()}
    }catch(_:Exception){emptyList()}

    @Suppress("DEPRECATION")
    fun start(context:Context){
        if(starting||active)return
        val ctx=context.applicationContext
        val initial=interfaces().toSet()
        val g=++generation
        error="";starting=true;candidates=emptyList()
        try{
            val wifi=ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifi.startLocalOnlyHotspot(object:WifiManager.LocalOnlyHotspotCallback(){
                override fun onStarted(r:WifiManager.LocalOnlyHotspotReservation){
                    if(g!=generation){r.close();return}
                    reservation=r
                    try{
                        val pair=if(Build.VERSION.SDK_INT>=30){
                            val conf=r.softApConfiguration
                            (conf.ssid ?: "") to (conf.passphrase ?: "")
                        }else{
                            val conf=r.wifiConfiguration
                            (conf?.SSID ?: "") to (conf?.preSharedKey ?: "")
                        }
                        ssid=pair.first.removeSurrounding("\"")
                        password=pair.second.removeSurrounding("\"")
                        require(ssid.isNotBlank() && password.length>=8){"Rete temporanea non protetta o configurazione non disponibile."}
                        poll(ctx,g,initial,0)
                        handler.postDelayed({if(g==generation)stop("Sessione diretta scaduta.")},30*60*1000L)
                    }catch(e:Exception){stop(e.message ?: "Impossibile leggere la rete temporanea.")}
                }
                override fun onStopped(){
                    if(g==generation)stop("La rete temporanea è stata chiusa da Android.")
                }
                override fun onFailed(reason:Int){
                    if(g!=generation)return
                    val message=when(reason){
                        WifiManager.LocalOnlyHotspotCallback.ERROR_NO_CHANNEL->"Nessun canale Wi-Fi disponibile."
                        WifiManager.LocalOnlyHotspotCallback.ERROR_INCOMPATIBLE_MODE->"Disattiva l'hotspot di sistema o Wi-Fi Direct già attivi e riprova."
                        WifiManager.LocalOnlyHotspotCallback.ERROR_TETHERING_DISALLOWED->"Il dispositivo non consente questa rete temporanea."
                        else->"Android non ha avviato la rete temporanea (errore $reason)."
                    }
                    stop(message)
                }
            },handler)
            handler.postDelayed({if(g==generation&&starting&&reservation==null)stop("Avvio rete scaduto. Verifica Wi-Fi e permessi.")},20000)
        }catch(e:Exception){stop("Impossibile avviare la rete diretta: "+(e.message ?: "verifica i permessi"))}
    }

    private fun poll(ctx:Context,g:Long,initial:Set<Address>,attempt:Int){
        if(g!=generation||reservation==null)return
        val now=interfaces()
        val possible=now.filter{it !in initial && it.ip in WebPortal.addresses() &&
            (it.iface.startsWith("wlan")||it.iface.startsWith("ap")||it.iface.startsWith("swlan")||it.iface.startsWith("softap")||it.iface.startsWith("wifi")||it.iface.startsWith("br"))}
        val ips=possible.map{it.ip}.distinct()
        if(ips.size==1){
            starting=false
            WebPortal.openSession(ctx,ips[0])
            if(WebPortal.url.isEmpty())stop(WebPortal.error.ifBlank{"Impossibile aprire il portale."})
        }else if(attempt<24){
            handler.postDelayed({poll(ctx,g,initial,attempt+1)},500)
        }else{
            starting=false
            candidates=now.filter{it.ip in WebPortal.addresses() && (it !in initial || it.iface.startsWith("ap") || it.iface.startsWith("swlan") || it.iface.startsWith("softap"))}.map{it.ip}.distinct()
            if(candidates.isEmpty())stop("Non ho trovato l'indirizzo della rete diretta. Usa l'hotspot di sistema o riprova.")
            else error="Rete creata: seleziona il suo indirizzo IP per aprire il portale."
        }
    }

    fun select(context:Context,ip:String){
        if(!active||ip !in candidates)return
        WebPortal.openSession(context,ip)
        if(WebPortal.url.isNotEmpty()){candidates=emptyList();error=""}
        else error=WebPortal.error
    }
    fun stop(message:String=""){
        generation++
        starting=false;ssid="";password="";candidates=emptyList();error=message
        WebPortal.closeSession()
        val old=reservation;reservation=null
        try{old?.close()}catch(_:Exception){}
    }
}
