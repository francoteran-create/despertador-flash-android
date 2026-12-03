package com.despertadorflash;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Short and non-looping feedback for confirmed environmental events.
 * Notification channels own background vibration; this class adds
 * foreground haptic feedback and optional bounded camera torch pulses.
 * Flash defaults OFF, requires an explicit setting and CAMERA permission.
 */
public final class SoundEventFeedback {
 private final Context context;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final SoundFeedbackPolicy policy=new SoundFeedbackPolicy();
 private TorchFlasher torch;
 private Runnable endFlash;
 private java.util.function.LongConsumer vibrationObserver;
 private volatile boolean closed=false;

 public SoundEventFeedback(Context context){
  this.context=context.getApplicationContext();
 }

 public void vibrationObserver(java.util.function.LongConsumer observer){vibrationObserver=observer;}

 public void onConfirmed(String label,boolean vibrateInForeground){
  if(closed||label==null||!SoundAlertPreferences.isEnabled(context,label))return;
  boolean vibrate=vibrateInForeground&&context.getSharedPreferences("aurora",0).getBoolean("monitor_sound_vibration",true);
  boolean flash=context.getSharedPreferences("aurora",0).getBoolean("monitor_sound_flash",false);
  emit(label,SoundAlertPreferences.category(label),vibrate,flash,null);
 }

 public enum VibrationStatus { REQUESTED, DISABLED, UNAVAILABLE, BLOCKED, COOLDOWN }

 public void onPersonal(String label,boolean vibrate,boolean flash){
  onPersonal(label,vibrate,flash,null);
 }

 public void onPersonal(String label,boolean vibrate,boolean flash,java.util.function.Consumer<VibrationStatus> report){
  emit(label,SoundAlertPreferences.category(label),vibrate,flash,report);
 }

 private void emit(String label,String group,boolean vibrate,boolean flashEnabled,
                   java.util.function.Consumer<VibrationStatus> report){
  if(!vibrate && report!=null)report.accept(VibrationStatus.DISABLED);
  if(!vibrate&&!flashEnabled)return;
  handler.post(()->{
   if(closed)return;
   long now=SystemClock.elapsedRealtime();
   if(!policy.allowEvent(now)){
    if(vibrate && report!=null)report.accept(VibrationStatus.COOLDOWN);
    return;
   }
   if(vibrate){
    Vibrator vibrator=(Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);
    if(vibrator!=null&&vibrator.hasVibrator()){
     long[] pattern=SoundAlertPreferences.vibrationPattern(group);
     try{
      if(Build.VERSION.SDK_INT>=26)vibrator.vibrate(
       VibrationEffect.createWaveform(pattern,-1));
      else vibrator.vibrate(pattern,-1);
      if(vibrationObserver!=null)vibrationObserver.accept(SystemClock.elapsedRealtime());
      if(report!=null)report.accept(VibrationStatus.REQUESTED);
     }catch(SecurityException ignored){
      if(report!=null)report.accept(VibrationStatus.BLOCKED);
     }
    }else if(report!=null)report.accept(VibrationStatus.UNAVAILABLE);
   }
   if(!flashEnabled)return;
   if(Build.VERSION.SDK_INT<23){
    recordFlashStatus("Android no admite el control de linterna.");
    return;
   }
   if(context.checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){
    recordFlashStatus("No se encendió: falta autorizar Cámara.");
    return;
   }
   if(!policy.allowFlash(now))return;
   if(torch==null)torch=new TorchFlasher(context);
   if(endFlash!=null){handler.removeCallbacks(endFlash);endFlash=null;}
   if(torch.start()){
    recordFlashStatus("LED iniciado por sonido confirmado: "+label);
    endFlash=()->{
     if(torch!=null)torch.stop();
     endFlash=null;
    };
    handler.postDelayed(endFlash,SoundFeedbackPolicy.FLASH_DURATION_MS);
   }else{
    // A failed camera start is not a real flash. Permit a later event.
    policy.flashStartFailed(now);
    recordFlashStatus("LED no disponible: "+torch.getLastError());
   }
  });
 }

 private void recordFlashStatus(String message){
  // Operational status only: no audio, recorded phrase or location.
  context.getSharedPreferences("aurora",0).edit()
   .putString("monitor_sound_flash_last_status",message).apply();
 }

 public void stop(){
  closed=true;
  handler.post(()->{
   if(endFlash!=null){handler.removeCallbacks(endFlash);endFlash=null;}
   if(torch!=null)torch.stop();
  });
 }
}
