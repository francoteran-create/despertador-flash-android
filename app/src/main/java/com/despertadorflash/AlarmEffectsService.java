package com.despertadorflash;
import android.app.*;
import android.content.*;
import android.media.AudioAttributes;
import android.os.*;

/** Keeps the selected alarm effects alive independently of activity launch. */
public final class AlarmEffectsService extends Service {
 static final String CHANNEL="aurora_alarm_effects_428";
 public static final String STOP="com.despertadorflash.STOP_ALARM";
 public static volatile int activeId=-1;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final AlarmTone tone=new AlarmTone();
 private TorchFlasher torch;
 private Vibrator vibrator;
 private PowerManager.WakeLock wake;
 private final Runnable timeout=()->stopSelf();
 private int ledAttempts;
 private final Runnable ledWatchdog=this::checkLed;
 private void checkLed(){
  if(activeId<0||torch==null)return;
  android.content.SharedPreferences p=getSharedPreferences("aurora",0);
  if(!torch.isRunning()){
   if(ledAttempts>=4){
    p.edit().putString("last_alarm_flash"+activeId,"LED detenido tras 4 intentos: "+torch.getLastError()).apply();
    return;
   }
   ledAttempts++;
   boolean started=torch.start();
   p.edit().putString("last_alarm_flash"+activeId,started?"Android aceptó encender LED (intento "+ledAttempts+"); comprobar luz física":"Intento "+ledAttempts+": "+torch.getLastError()).apply();
   if(!started)android.util.Log.w("Aurora","Flash de alarma: "+torch.getLastError());
  }
  handler.postDelayed(ledWatchdog,2000L);
 }
 @Override public IBinder onBind(Intent i){return null;}
 @Override public int onStartCommand(Intent i,int flags,int startId){
  if(i==null||STOP.equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
  int id=i.getIntExtra("id",-1);
  if(id<0||id>=5){stopSelf();return START_NOT_STICKY;}
  android.content.SharedPreferences p=getSharedPreferences("aurora",0);
  if(!p.getBoolean("on"+id,false)){
   if(activeId<0)stopSelf();
   return START_NOT_STICKY;
  }
  clearEffects();
  NotificationManager manager=getSystemService(NotificationManager.class);
  if(Build.VERSION.SDK_INT>=26){
   NotificationChannel ch=new NotificationChannel(CHANNEL,getString(R.string.brand_alarm_channel, getString(R.string.brand_name)),NotificationManager.IMPORTANCE_HIGH);
   ch.setSound(null,null);ch.enableVibration(false);ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
   manager.createNotificationChannel(ch);
  }
  Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("ring",true).putExtra("alarm_id",id);
  PendingIntent tap=PendingIntent.getActivity(this,1000+id,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  PendingIntent stop=PendingIntent.getService(this,6000,new Intent(this,AlarmEffectsService.class).setAction(STOP),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
  builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(getString(R.string.brand_alarm_title, getString(R.string.brand_name))).setContentText("Es hora de despertar").setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setPriority(Notification.PRIORITY_MAX).setOngoing(true).setContentIntent(tap).setFullScreenIntent(tap,true).addAction(android.R.drawable.ic_menu_close_clear_cancel,"DETENER",stop);
  activeId=id;
  try{startForeground(2500,builder.build());}catch(RuntimeException ex){activeId=-1;android.util.Log.e("Aurora","No se pudo iniciar servicio de alarma",ex);stopSelf();return START_NOT_STICKY;}
  OpeningAudio.stop();
  GestureTorch.yieldToAlarm();
  int duration=Math.max(5,Math.min(180,p.getInt("alarm_duration"+id,60)));
  try{PowerManager pm=getSystemService(PowerManager.class);wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"Aurora:Alarm");wake.acquire((duration+5)*1000L);}catch(RuntimeException ex){android.util.Log.w("Aurora","Wake lock no disponible",ex);}
  String vibrationStatus="Desactivada";
  if(p.getBoolean("alarm_vibration"+id,true)){
   vibrationStatus="Motor no disponible";
   try{vibrator=getSystemService(Vibrator.class);long[] pattern={0,900,300,900,300,900,300};
    if(vibrator!=null&&vibrator.hasVibrator()){
     AudioAttributes attrs=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build();
     if(Build.VERSION.SDK_INT>=26)vibrator.vibrate(VibrationEffect.createWaveform(pattern,0),attrs);else vibrator.vibrate(pattern,0,attrs);
     vibrationStatus="Orden de vibración enviada a Android";
    }
   }catch(RuntimeException ex){vibrationStatus=ex.getClass().getSimpleName()+": "+ex.getMessage();android.util.Log.w("Aurora","Vibración de alarma no disponible",ex);}
  }
  p.edit().putString("last_alarm_vibration"+id,vibrationStatus).apply();
  if(p.getBoolean("alarm_flash"+id,p.getBoolean("torch_alert",true))){
   torch=new TorchFlasher(this);
   ledAttempts=0;
   checkLed();
  }else p.edit().putString("last_alarm_flash"+id,"Desactivado por configuración").apply();
  String audioStatus="Desactivado";
  if(p.getBoolean("alarm_sound"+id,false)){
   boolean started=tone.play(p.getInt("alarm_tone"+id,0),p.getInt("alarm_volume"+id,75),true);
   android.media.AudioManager audio=getSystemService(android.media.AudioManager.class);
   audioStatus=started?"Reproducción iniciada por Android":"AudioTrack no inició (revisar volumen)";
   if(audio!=null&&audio.getStreamVolume(android.media.AudioManager.STREAM_ALARM)==0)audioStatus+=" · Volumen de alarma del sistema en cero";
  }
  p.edit().putString("last_alarm_audio"+id,audioStatus).apply();
  handler.postDelayed(timeout,duration*1000L);
  return START_NOT_STICKY;
 }
 private void clearEffects(){
  handler.removeCallbacks(timeout);handler.removeCallbacks(ledWatchdog);
  tone.stop();
  if(torch!=null){torch.stop();torch=null;}
  if(vibrator!=null){vibrator.cancel();vibrator=null;}
  if(wake!=null){if(wake.isHeld())wake.release();wake=null;}
 }
 @Override public void onDestroy(){clearEffects();activeId=-1;stopForeground(true);super.onDestroy();}
}
