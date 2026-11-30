package com.despertadorflash;

import org.junit.Test;
import static org.junit.Assert.*;

public class SoundAudioCapturePolicyTest {
 @Test public void blockUsesHalfSecondAt16kHz(){
  assertEquals(16000,SoundAudioCapturePolicy.SAMPLE_RATE_HZ);
  assertEquals(8000,SoundAudioCapturePolicy.BLOCK_SAMPLES);
  assertEquals(500,SoundAudioCapturePolicy.blockDurationMs());
 }
 @Test public void pcm16FallbackPreservesSignedScale(){
  float[] normalized=new float[5];
  SoundAudioCapturePolicy.normalizePcm16(new short[]{Short.MIN_VALUE,-16384,0,16384,Short.MAX_VALUE},normalized);
  assertArrayEquals(new float[]{-1f,-.5f,0f,.5f,32767f/32768f},normalized,0f);
 }
}
