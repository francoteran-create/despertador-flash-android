package com.despertadorflash;
import android.content.*;
import android.os.*;
import android.app.*;
import android.graphics.Color;
public class AlarmReceiver extends BroadcastReceiver {
 static final String CHANNEL="aurora_alarm";
 public void onReceive(Context c,Intent i){
  int id=i.getIntExtra("id",-1);
  if(id<0||id>=5)return;
  // A PendingIntent that slipped through after disabling/deleting an alarm must not ring.
  if(!c.getSharedPreferences("aurora",0).getBoolean("on"+id,false))return;
  OpeningAudio.stop();
  boolean snooze=i.getBooleanExtra("snooze",false);
  if(snooze)c.getSharedPreferences("aurora",0).edit().remove("snooze_until"+id).apply();
  else MainActivity.schedule(c,id);
  c.getSharedPreferences("aurora",0).edit().putLong("last_alarm_delivery"+id,System.currentTimeMillis()).apply();
  try{
   Intent effects=new Intent(c,AlarmEffectsService.class).putExtra("id",id);
   if(Build.VERSION.SDK_INT>=26)c.startForegroundService(effects);else c.startService(effects);
   return;
  }catch(RuntimeException ex){android.util.Log.w("Aurora","Servicio de alarma no disponible; usando notificación de respaldo",ex);}
  Intent open=new Intent(c,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP).putExtra("ring",true).putExtra("alarm_id",id);
  PendingIntent tap=PendingIntent.getActivity(c,1000+id,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  NotificationManager manager=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
  if(Build.VERSION.SDK_INT>=26){
   NotificationChannel ch=new NotificationChannel(CHANNEL,c.getString(R.string.brand_alarm_channel, c.getString(R.string.brand_name)),NotificationManager.IMPORTANCE_HIGH);
   ch.setDescription("Alarmas visuales y vibratorias");ch.enableVibration(true);ch.enableLights(true);ch.setLightColor(Color.CYAN);ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
   manager.createNotificationChannel(ch);
  }
  Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(c,CHANNEL):new Notification.Builder(c);
  builder.setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(c.getString(R.string.brand_alarm_title, c.getString(R.string.brand_name))).setContentText("Es hora de despertar").setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC).setPriority(Notification.PRIORITY_MAX).setAutoCancel(true).setContentIntent(tap).setFullScreenIntent(tap,true).setVibrate(new long[]{0,900,200,900,200,900});
  try{manager.notify(2000+id,builder.build());}catch(SecurityException e){android.util.Log.w("Aurora","Notification permission missing",e);}
  Vibrator v=(Vibrator)c.getSystemService(Context.VIBRATOR_SERVICE);
  if(c.getSharedPreferences("aurora",0).getBoolean("alarm_vibration"+id,true)&&v!=null&&v.hasVibrator()){long[] pat={0,900,200,900,200,900,200,900};if(Build.VERSION.SDK_INT>=26)v.vibrate(VibrationEffect.createWaveform(pat,-1));else v.vibrate(pat,-1);}
 }
}