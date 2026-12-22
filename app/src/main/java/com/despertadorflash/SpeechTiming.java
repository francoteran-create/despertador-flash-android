package com.despertadorflash;

import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecordingConfiguration;
import java.util.Locale;

/** Observations from the provider. RMS is its relative scale, not calibrated microphone dB. */
final class SpeechTiming {
 private String engine="Sin iniciar";
 private String input="No informada por Android";
 private long requestAt, readyAt, voiceEndedAt;
 private long readyMs=-1, partialMs=-1, finalMs=-1;
 private int rmsSamples;
 private float minimum, maximum;
 private boolean sawPartial;

 void reset(){
  engine="Sin iniciar";input="No informada por Android";
  readyMs=partialMs=finalMs=-1;
  rmsSamples=0;
 }
 void engine(boolean local){engine=local?"Reconocedor local de Android":"Proveedor de voz de Android";}
 void request(long now){
  requestAt=now;readyAt=-1;voiceEndedAt=-1;sawPartial=false;
 }
 void ready(long now){readyAt=now;readyMs=now-requestAt;}
 void partial(long now){
  if(!sawPartial){
   partialMs=now-(readyAt>=0?readyAt:requestAt);
   sawPartial=true;
  }
 }
 void voiceEnded(long now){voiceEndedAt=now;}
 void finalResult(long now){if(voiceEndedAt>=0)finalMs=now-voiceEndedAt;}
 void rms(float rms){
  if(!Float.isFinite(rms))return;
  if(rmsSamples++==0){minimum=rms;maximum=rms;}
  else{minimum=Math.min(minimum,rms);maximum=Math.max(maximum,rms);}
 }
 void route(AudioManager audio){
  if(audio==null)return;
  try{
   java.util.List<AudioRecordingConfiguration> routes=audio.getActiveRecordingConfigurations();
   if(routes.size()!=1)return;
   AudioDeviceInfo device=routes.get(0).getAudioDevice();
   if(device==null)return;
   switch(device.getType()){
    case AudioDeviceInfo.TYPE_BUILTIN_MIC:input="Micrófono del teléfono";break;
    case AudioDeviceInfo.TYPE_WIRED_HEADSET:input="Auriculares con cable";break;
    case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:input="Bluetooth (SCO)";break;
    case AudioDeviceInfo.TYPE_USB_DEVICE:case AudioDeviceInfo.TYPE_USB_HEADSET:input="Micrófono USB";break;
    default:input="Dispositivo Android de tipo "+device.getType();
   }
  }catch(RuntimeException ignored){/* Algunos proveedores no comparten la ruta. */}
 }

 String report(){
  return "Motor de transcripción: "+engine+"\nEntrada observada con una sola captura activa: "+input
   +"\nSolicitud a micrófono listo: "+duration(readyMs)
   +"\nMicrófono listo al primer parcial: "+duration(partialMs)
   +"\nFin de voz al resultado final: "+duration(finalMs)
   +"\nRMS relativo del proveedor: "+(rmsSamples==0?"sin datos":String.format(Locale.ROOT,"%.1f a %.1f (%d lecturas)",minimum,maximum,rmsSamples));
 }
 private String duration(long ms){return ms<0?"sin datos":ms+" ms";}
}
