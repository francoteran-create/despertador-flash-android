package com.despertadorflash;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRecordingConfiguration;
import android.media.MediaRecorder;
import android.media.MicrophoneInfo;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.os.Build;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Owns the input, optional audio effects and any temporary communication route. */
final class SoundRecordingRoute implements AutoCloseable {
 enum Source {
  VOICE_RECOGNITION(MediaRecorder.AudioSource.VOICE_RECOGNITION),
  MIC(MediaRecorder.AudioSource.MIC),
  UNPROCESSED(MediaRecorder.AudioSource.UNPROCESSED),
  VOICE_COMMUNICATION(MediaRecorder.AudioSource.VOICE_COMMUNICATION);

  final int androidSource;
  Source(int androidSource){this.androidSource=androidSource;}
 }
 enum Effect { DEFAULT, ENABLED, DISABLED }

 private final Context context;
 private final AudioManager audio;
 private final Source source;
 private final boolean speaker;
 private final int originalMode;
 private AudioRecord recorder;
 private AudioEffect gain, suppressor;
 private boolean ownsMode, ownsSpeaker, originalSpeaker, preferredRejected, closed;
 private int gainStatus, noiseStatus;

 private SoundRecordingRoute(Context context,Source source,boolean speaker){
  this.context=context;
  audio=context.getSystemService(AudioManager.class);
  if(audio==null)throw new IllegalStateException(context.getString(R.string.capture_route_unknown));
  this.source=source;
  this.speaker=speaker;
  originalMode=audio.getMode();
 }

 @SuppressLint("MissingPermission") // Both activities check RECORD_AUDIO before dispatching capture.
 static SoundRecordingRoute open(Context context,Source source,boolean speaker,AudioDeviceInfo preferred,Effect gain,Effect noise){
  return openAtRate(context,source,speaker,preferred,gain,noise,SoundAudioCapturePolicy.SAMPLE_RATE_HZ,false);
 }

 @SuppressLint("MissingPermission")
 static SoundRecordingRoute openMusicInput(Context context,Source source,boolean speaker,int rate){
  return openAtRate(context,source,speaker,null,Effect.DEFAULT,Effect.DEFAULT,rate,true);
 }

 @SuppressLint("MissingPermission")
 private static SoundRecordingRoute openAtRate(Context context,Source source,boolean speaker,AudioDeviceInfo preferred,
                                               Effect gain,Effect noise,int rate,boolean pcm16Only){
  SoundRecordingRoute route=new SoundRecordingRoute(context,source,speaker);
  try{
   if(speaker)route.enableCommunicationSpeaker();
   if(!pcm16Only)route.recorder=buildRecorder(source,AudioFormat.ENCODING_PCM_FLOAT,Float.BYTES,rate);
   if(route.recorder==null)route.recorder=buildRecorder(source,AudioFormat.ENCODING_PCM_16BIT,Short.BYTES,rate);
   if(route.recorder==null)
    throw new IllegalStateException(context.getString(R.string.capture_record_unavailable,source.name()));
   if(preferred!=null)route.preferredRejected=!route.recorder.setPreferredDevice(preferred);
   route.configureEffects(gain,noise);
   return route;
  }catch(RuntimeException failure){
   route.close();
   throw failure;
  }
 }

 @SuppressLint("MissingPermission")
 private static AudioRecord buildRecorder(Source source,int encoding,int bytes,int rate){
  int channels=AudioFormat.CHANNEL_IN_MONO;
  int minimum=AudioRecord.getMinBufferSize(rate,channels,encoding);
  if(minimum<=0)return null;
  AudioFormat format=new AudioFormat.Builder().setSampleRate(rate).setEncoding(encoding).setChannelMask(channels).build();
  AudioRecord record;
  try{
   record=new AudioRecord.Builder().setAudioSource(source.androidSource).setAudioFormat(format)
    .setBufferSizeInBytes(Math.max(minimum,rate*bytes*2)).build();
  }catch(UnsupportedOperationException|IllegalArgumentException failure){return null;}
  if(record.getState()==AudioRecord.STATE_INITIALIZED)return record;
  record.release();
  return null;
 }

 @SuppressWarnings("deprecation")
 private void enableCommunicationSpeaker(){
  // Do not take over a call or another communication route.
  if(originalMode!=AudioManager.MODE_NORMAL)
   throw new IllegalStateException(context.getString(R.string.capture_mode_busy));
  if(Build.VERSION.SDK_INT<31)originalSpeaker=audio.isSpeakerphoneOn();
  audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
  ownsMode=audio.getMode()==AudioManager.MODE_IN_COMMUNICATION;
  if(!ownsMode)throw new IllegalStateException(context.getString(R.string.capture_mode_busy));
  if(Build.VERSION.SDK_INT>=31){
   for(AudioDeviceInfo device:audio.getAvailableCommunicationDevices()){
    if(device.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){
     ownsSpeaker=audio.setCommunicationDevice(device);
     break;
    }
   }
  }else{
   if(!originalSpeaker)audio.setSpeakerphoneOn(true);
   ownsSpeaker=!originalSpeaker&&audio.isSpeakerphoneOn();
   if(originalSpeaker)return;
  }
  if(!ownsSpeaker)throw new IllegalStateException(context.getString(R.string.capture_speaker_unavailable));
 }

 private void configureEffects(Effect gainChoice,Effect noiseChoice){
  if(gainChoice!=Effect.DEFAULT){
   try{if(AutomaticGainControl.isAvailable())gain=AutomaticGainControl.create(recorder.getAudioSessionId());}
   catch(RuntimeException ignored){}
   gainStatus=applyEffect(gain,gainChoice);
  }
  if(noiseChoice!=Effect.DEFAULT){
   try{if(NoiseSuppressor.isAvailable())suppressor=NoiseSuppressor.create(recorder.getAudioSessionId());}
   catch(RuntimeException ignored){}
   noiseStatus=applyEffect(suppressor,noiseChoice);
  }
 }

 private static int applyEffect(AudioEffect effect,Effect choice){
  if(effect==null)return R.string.capture_effect_unsupported;
  try{
   boolean enabled=choice==Effect.ENABLED;
   if(!effect.hasControl()||effect.setEnabled(enabled)!=AudioEffect.SUCCESS||effect.getEnabled()!=enabled)
    return R.string.capture_effect_denied;
   return enabled?R.string.capture_effect_enabled:R.string.capture_effect_disabled;
  }catch(RuntimeException failure){return R.string.capture_effect_denied;}
 }

 AudioRecord recorder(){return recorder;}

 @SuppressWarnings("deprecation")
 String report(){
  String unknown=context.getString(R.string.capture_route_unknown);
  List<String> lines=new ArrayList<>();
  try{
   AudioRecordingConfiguration configuration=Build.VERSION.SDK_INT>=29?recorder.getActiveRecordingConfiguration():null;
   int effectiveSource=configuration==null?-1:configuration.getAudioSource();
   String activeSource=effectiveSource==MediaRecorder.AudioSource.DEFAULT?"DEFAULT":unknown;
   for(Source candidate:Source.values()){
    if(candidate.androidSource==effectiveSource){activeSource=candidate.name();break;}
   }
   if(effectiveSource>=0&&activeSource.equals(unknown))activeSource=Integer.toString(effectiveSource);
   lines.add(context.getString(R.string.capture_sources_report,source.name(),activeSource));
   AudioDeviceInfo routed=recorder.getRoutedDevice();
   List<String> microphones=new ArrayList<>();
   if(Build.VERSION.SDK_INT>=28){
    try{for(MicrophoneInfo mic:recorder.getActiveMicrophones())microphones.add(mic.getDescription());}
    catch(IOException|RuntimeException ignored){}
   }
   lines.add(context.getString(R.string.capture_route_report,deviceName(context,routed),
    microphones.isEmpty()?unknown:String.join(", ",microphones)));
   if(preferredRejected)lines.add(context.getString(R.string.capture_preferred_denied));
   if(speaker){
    String output=unknown;
    if(Build.VERSION.SDK_INT>=31)output=deviceName(context,audio.getCommunicationDevice());
    else if(audio.isSpeakerphoneOn())output=context.getString(R.string.capture_speaker_route);
    lines.add(context.getString(R.string.capture_speaker_report,output));
   }
   if(configuration!=null&&configuration.isClientSilenced())lines.add(context.getString(R.string.capture_silenced));
   if(source==Source.UNPROCESSED&&!"true".equalsIgnoreCase(audio.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED)))
    lines.add(context.getString(R.string.capture_unprocessed_unverified));
   List<AudioEffect.Descriptor> effects=configuration==null?java.util.Collections.emptyList():configuration.getEffects();
   lines.add(context.getString(R.string.capture_effect_report,effectReport(effects,AudioEffect.EFFECT_TYPE_AGC,gainStatus,gain),
    effectReport(effects,AudioEffect.EFFECT_TYPE_NS,noiseStatus,suppressor)));
  }catch(RuntimeException failure){
   lines.add(unknown);
  }
  return String.join("\n",lines);
 }

 private String effectReport(List<AudioEffect.Descriptor> descriptors,UUID type,int override,AudioEffect handle){
  if(override==R.string.capture_effect_enabled||override==R.string.capture_effect_disabled){
   try{return context.getString(handle.getEnabled()?R.string.capture_effect_enabled:R.string.capture_effect_disabled);}
   catch(RuntimeException failure){return context.getString(R.string.capture_effect_unspecified);}
  }
  if(override!=0)return context.getString(override);
  for(AudioEffect.Descriptor descriptor:descriptors){
   if(type.equals(descriptor.type))return context.getString(R.string.capture_effect_present);
  }
  return context.getString(R.string.capture_effect_unspecified);
 }

 static String deviceName(Context context,AudioDeviceInfo input){
  return input==null?context.getString(R.string.capture_route_unknown):
   context.getString(R.string.capture_preferred_label,input.getProductName().toString(),input.getId());
 }

 @Override @SuppressWarnings("deprecation")
 public void close(){
  if(closed)return;
  closed=true;
  if(recorder!=null){
   try{recorder.stop();}catch(RuntimeException ignored){}
  }
  try{if(gain!=null)gain.release();}catch(RuntimeException ignored){}
  try{if(suppressor!=null)suppressor.release();}catch(RuntimeException ignored){}
  try{if(recorder!=null)recorder.release();}catch(RuntimeException ignored){}
  if(ownsSpeaker){
   try{
    if(Build.VERSION.SDK_INT>=31)audio.clearCommunicationDevice();
    else if(audio.getMode()==AudioManager.MODE_IN_COMMUNICATION&&audio.isSpeakerphoneOn())audio.setSpeakerphoneOn(originalSpeaker);
   }catch(RuntimeException ignored){}
  }
  if(ownsMode){
   try{if(audio.getMode()==AudioManager.MODE_IN_COMMUNICATION)audio.setMode(originalMode);}
   catch(RuntimeException ignored){}
  }
 }
}
