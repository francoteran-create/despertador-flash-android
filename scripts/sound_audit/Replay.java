package com.despertadorflash;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.LinkedHashMap;
import java.util.Map;

/** Replay the Android interpreter and gate on file-inference scores without Android. */
public final class Replay {
 public static void main(String[] args) throws Exception {
  Map<String,Long> before=new LinkedHashMap<>(),after=new LinkedHashMap<>();
  SoundEventGate legacy=new SoundEventGate(false),revised=new SoundEventGate(true);
  try(BufferedReader reader=new BufferedReader(new InputStreamReader(System.in))){
   String input;
   while((input=reader.readLine())!=null){
    if(input.isEmpty()){
     System.out.println(serialize(before)+"\t"+serialize(after));
     before.clear();after.clear();legacy.reset();revised.reset();
     continue;
    }
    String[] values=input.split("\t");
    long time=Long.parseLong(values[0]);
    Map<String,Float> raw=new LinkedHashMap<>();
    for(int index=1;index<values.length;index+=2)raw.put(values[index],Float.parseFloat(values[index+1]));
    record(before,legacy,SoundEvidence.fromRawScores(SoundEvidence.legacyScores(raw)),time);
    record(after,revised,SoundEvidence.fromRawScores(raw,true),time);
   }
  }
 }
 private static void record(Map<String,Long> results,SoundEventGate gate,Map<String,Float> events,long time){
  events.forEach((label,score)->{if(gate.accept(label,Math.round(score*100f),1,time))results.putIfAbsent(label,time);});
 }
 private static String serialize(Map<String,Long> results){
  return results.entrySet().stream().map(e->e.getKey()+"@"+e.getValue()).collect(java.util.stream.Collectors.joining("|"));
 }
}
