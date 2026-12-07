package com.despertadorflash;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.os.Build;

/** Updates the labels of existing channels while preserving their IDs and settings. */
final class BrandNotificationChannels {
 private BrandNotificationChannels(){}

 static void renameExisting(Context context){
  if(Build.VERSION.SDK_INT<26)return;
  NotificationManager manager=context.getSystemService(NotificationManager.class);
  if(manager==null)return;
  String brand=context.getString(R.string.brand_name);
  update(manager,AlarmReceiver.CHANNEL,context.getString(R.string.brand_alarm_channel,brand));
  update(manager,AlarmEffectsService.CHANNEL,context.getString(R.string.brand_alarm_channel,brand));
  update(manager,TimerReceiver.CHANNEL,context.getString(R.string.brand_timer_channel,brand));
  update(manager,AuroraPhoneAlerts.CHANNEL,context.getString(R.string.brand_phone_alert_channel,brand));
  update(manager,AuroraWatchAlert.CHANNEL,context.getString(R.string.brand_watch_channel,brand));
  update(manager,AuroraSoundMonitorService.CHANNEL,context.getString(R.string.brand_listening_channel,brand));
  update(manager,AuroraSoundMonitorService.EVENTS,context.getString(R.string.brand_detections_channel,brand));
  for(int i=0;i<SoundAlertPreferences.KEYS.length;i++){
   update(manager,SoundAlertPreferences.channel(SoundAlertPreferences.KEYS[i]),
    context.getString(R.string.brand_notification_title,brand,SoundAlertPreferences.LABELS[i]));
  }
 }

 private static void update(NotificationManager manager,String id,String name){
  NotificationChannel existing=manager.getNotificationChannel(id);
  if(existing==null||name.equals(existing.getName() == null ? null : existing.getName().toString()))return;
  existing.setName(name);
  manager.createNotificationChannel(existing);
 }
}
