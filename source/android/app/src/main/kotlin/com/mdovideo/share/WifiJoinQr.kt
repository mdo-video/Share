package com.mdovideo.share

internal object WifiJoinQr {
    private fun escape(s:String)=buildString{
        s.forEach{c->if(c in listOf('\\',';',',',':','"'))append('\\');append(c)}
    }
    fun encode(ssid:String,password:String)="WIFI:T:WPA;S:"+escape(ssid)+";P:"+escape(password)+";H:false;;"
}
