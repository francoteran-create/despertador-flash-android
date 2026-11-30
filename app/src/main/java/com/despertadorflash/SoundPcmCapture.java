package com.despertadorflash;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.os.SystemClock;
import com.google.mediapipe.tasks.components.containers.AudioData;

/** Feeds MediaPipe exactly one contiguous, non-overlapping block per read. */
final class SoundPcmCapture {
 private final AudioData block;
 private final float[] pcm=new float[SoundAudioCapturePolicy.BLOCK_SAMPLES];
 private final short[] pcm16;
 private long nextTimestamp=-1L;
 private long timestamp;
 private long samples;

 SoundPcmCapture(AudioRecord recorder){
  int encoding=recorder.getAudioFormat();
  if((encoding!=AudioFormat.ENCODING_PCM_FLOAT&&encoding!=AudioFormat.ENCODING_PCM_16BIT)||recorder.getChannelCount()!=1||
     recorder.getSampleRate()!=SoundAudioCapturePolicy.SAMPLE_RATE_HZ)
   throw new IllegalStateException("Se esperaba PCM mono a 16 kHz");
  pcm16=encoding==AudioFormat.ENCODING_PCM_16BIT?new short[pcm.length]:null;
  block=AudioData.create(recorder.getFormat(),pcm.length);
 }

 int read(AudioRecord recorder){
  int offset=0;
  while(offset<pcm.length){
   int count=pcm16==null?recorder.read(pcm,offset,pcm.length-offset,AudioRecord.READ_BLOCKING):
    recorder.read(pcm16,offset,pcm.length-offset,AudioRecord.READ_BLOCKING);
   if(count<0)throw new IllegalStateException("Error de lectura del micrófono: "+count);
   if(count==0){
    if(offset!=0)throw new IllegalStateException("Bloque de micrófono incompleto");
    return 0;
   }
   offset+=count;
  }
  if(pcm16!=null)SoundAudioCapturePolicy.normalizePcm16(pcm16,pcm);
  block.load(pcm);
  int duration=SoundAudioCapturePolicy.blockDurationMs();
  timestamp=nextTimestamp<0?Math.max(0L,SystemClock.uptimeMillis()-duration):nextTimestamp;
  nextTimestamp=timestamp+duration;
  samples+=offset;
  return offset;
 }
 long timestamp(){return timestamp;}
 long samples(){return samples;}
 float[] pcm(){return pcm;}
 AudioData block(){return block;}
}
