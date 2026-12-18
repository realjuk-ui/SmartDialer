package kr.smartdialer.app.ai;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

/** Keeps the loopback callback alive while the system browser is in front. */
public final class AuthService extends Service {
    static void begin(Context c){c.startForegroundService(new Intent(c,AuthService.class));}
    static void end(Context c){try{c.startService(new Intent(c,AuthService.class).setAction("finish"));}catch(IllegalStateException ignored){}}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("chatgpt_auth","ChatGPT 로그인",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,71,new Intent(this,kr.smartdialer.app.FeaturesActivity.class).putExtra("section","summary"),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent cancel=PendingIntent.getService(this,72,new Intent(this,AuthService.class).setAction("cancel"),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        Notification notification=new Notification.Builder(this,"chatgpt_auth").setSmallIcon(android.R.drawable.sym_action_call).setContentTitle("Smart Dialer · ChatGPT 로그인").setContentText("브라우저에서 로그인을 마친 후 앱으로 돌아오세요.").setContentIntent(open).addAction(new Notification.Action.Builder(null,"로그인 취소",cancel).build()).setOngoing(true).build();
        if(Build.VERSION.SDK_INT>=34)startForeground(421,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);else startForeground(421,notification);
        if(intent!=null&&"cancel".equals(intent.getAction()))ChatGptAuth.cancelLogin();
        if(!ChatGptAuth.loginPending()||intent!=null&&"cancel".equals(intent.getAction())){stopForeground(STOP_FOREGROUND_REMOVE);stopSelfResult(id);}
        return START_NOT_STICKY;
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
