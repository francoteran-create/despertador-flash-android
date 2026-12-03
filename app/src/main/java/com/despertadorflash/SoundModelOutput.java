package com.despertadorflash;

import com.google.mediapipe.tasks.components.containers.Category;
import com.google.mediapipe.tasks.components.containers.ClassificationResult;
import com.google.mediapipe.tasks.components.containers.Classifications;
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifier.AudioClassifierOptions;
import com.google.mediapipe.tasks.audio.audioclassifier.AudioClassifierResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read every score and output window before applying AURORA's interpretation. */
final class SoundModelOutput {
 static final int MODEL_CLASSES=521;
 static final int WINDOW_SAMPLES=15600;
 static final int OVERLAP_HOP_SAMPLES=7680;
 private SoundModelOutput(){}

 static AudioClassifierOptions.Builder allScores(AudioClassifierOptions.Builder builder){
  return builder.setMaxResults(MODEL_CLASSES).setScoreThreshold(0f);
 }

 static final class Frame {
  final long timestampMs;
  final Map<String,Float> scores;
  final float[] embedding;
  Frame(long timestampMs,Map<String,Float> scores){this(timestampMs,scores,null);}
  Frame(long timestampMs,Map<String,Float> scores,float[] embedding){
   this.timestampMs=timestampMs;this.scores=scores;this.embedding=embedding;
  }
  long elapsedTime(long elapsedNow,long uptimeNow){
   return timestampMs<0?elapsedNow:Math.max(0L,Math.min(elapsedNow,timestampMs+elapsedNow-uptimeNow));
  }
 }

 static List<Frame> frames(AudioClassifierResult result){
  List<Frame> output=new ArrayList<>();
  for(ClassificationResult window:result.classificationResults()){
   Map<String,Float> raw=new LinkedHashMap<>();
   for(Classifications head:window.classifications()){
    for(Category item:head.categories())raw.merge(item.categoryName(),item.score(),Math::max);
   }
   if(!raw.isEmpty())output.add(new Frame(window.timestampMs().orElse(-1L),raw));
  }
  output.sort(Comparator.comparingLong(frame->frame.timestampMs));
  return output;
 }

}
