package com.mdovideo.share

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.IBinder
import android.os.Build
import androidx.core.app.NotificationCompat

class ReceiveService:Service(){
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action=="stop"){stopSelf();return START_NOT_STICKY}
        Engine.start(applicationContext)
        Engine.setVisible(applicationContext,true)
        Engine.updateBackground(true)
        channels(this)
        val stop=PendingIntent.getService(this,12,Intent(this,ReceiveService::class.java).setAction("stop"),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        startForeground(47475,NotificationCompat.Builder(this,"share_receive")
            .setSmallIcon(R.drawable.ic_tile).setContentTitle("MDO Share · Ricezione attiva")
            .setContentText("Apri per accettare o inviare file").setContentIntent(open(this))
            .setOngoing(true).setOnlyAlertOnce(true).addAction(0,"Disattiva",stop).build())
        return START_NOT_STICKY
    }
    override fun onDestroy(){Engine.updateBackground(false);clearIncoming(this);super.onDestroy()}
    companion object{
        fun open(c:Context)=PendingIntent.getActivity(c,11,Intent(c,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun channels(c:Context){
            val m=c.getSystemService(NotificationManager::class.java)
            m.createNotificationChannel(NotificationChannel("share_receive","Ricezione MDO Share",NotificationManager.IMPORTANCE_LOW))
            m.createNotificationChannel(NotificationChannel("share_offer","Richieste di trasferimento",NotificationManager.IMPORTANCE_HIGH))
        }
        fun notifyIncoming(c:Context,from:String,name:String){
            if(Engine.foreground)return
            try{channels(c);c.getSystemService(NotificationManager::class.java).notify(47476,NotificationCompat.Builder(c,"share_offer")
                .setSmallIcon(R.drawable.ic_tile).setContentTitle("File da "+from).setContentText(name+" · Tocca per accettare")
                .setContentIntent(open(c)).setAutoCancel(true).setPriority(NotificationCompat.PRIORITY_HIGH).build())}catch(_:Exception){}
        }
        fun clearIncoming(c:Context){c.getSystemService(NotificationManager::class.java).cancel(47476)}
    }
}
