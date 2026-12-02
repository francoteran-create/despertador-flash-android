import com.despertadorflash.PersonalSoundFeatures;
import com.despertadorflash.SoundLabWav;
import java.nio.file.*;
import java.util.*;

public class PersonalBench {
 record Clip(String label, float[] audio){}
 static float[] strongest(float[] audio){
  float[] chosen=null;
  double best=0;
  for(int i=0;i+8000<=audio.length;i+=8000){
   float[] window=Arrays.copyOfRange(audio,i,i+8000);
   float[] x=PersonalSoundFeatures.INSTANCE.extract(window);
   double energy=0; for(float f:window) energy+=f*f;
   if(x!=null&&energy>best){best=energy;chosen=x;}
  }
  return chosen;
 }
 public static void main(String[] a) throws Exception {
  Path root=Path.of(a[0]); List<Clip> clips=new ArrayList<>();
  for(String row:Files.readAllLines(root.resolve("clips.tsv")).subList(1,13)){
   String[] part=row.split("\t");
   try(var input=Files.newInputStream(root.resolve(part[0]))){
    clips.add(new Clip(part[1],SoundLabWav.INSTANCE.decode(input)));
   }
  }
  for(int examples : new int[]{1,2}){
   Map<String,List<float[]>> library=new HashMap<>();
   List<Clip> held=new ArrayList<>();
   for(var c:clips){
    var samples=library.computeIfAbsent(c.label(),key->new ArrayList<>());
    if(samples.size()<examples) samples.add(Objects.requireNonNull(strongest(c.audio()))); else held.add(c);
   }
   for(int condition=0;condition<3;condition++){
    int tp=0,fp=0,fn=0;
    List<Long> times=new ArrayList<>();
    var random=new Random(450);
    for(var c:held){
     float[] audio=c.audio().clone();
     if(condition>0) for(int i=0;i<audio.length;i++) audio[i]=audio[i]*.25118864f+(condition==2?(random.nextFloat()-.5f)*.012f:0);
     String previous=null;
     Set<String> emitted=new HashSet<>();
     for(int i=0;i+8000<=audio.length;i+=8000){
      long start=System.nanoTime();
      float[] x=PersonalSoundFeatures.INSTANCE.extract(Arrays.copyOfRange(audio,i,i+8000));
      var ranked=x==null?null:PersonalSoundFeatures.INSTANCE.rank(x,library);
      String result=ranked==null?null:ranked.getFirst();
      times.add(System.nanoTime()-start);
      if(result!=null&&(result.equals(previous)||ranked.getSecond()>=.985)) emitted.add(result);
      previous=result;
     }
     if(emitted.remove(c.label()))tp++;else fn++;
     fp+=emitted.size();
    }
    Collections.sort(times);
    System.out.printf(Locale.ROOT,"muestras=%d condición=%d clips=%d TP=%d FP=%d FN=%d ms/bloque-mediana=%.3f%n",
      examples,condition,held.size(),tp,fp,fn,times.get(times.size()/2)/1e6);
   }
  }
  for(int condition=0;condition<3;condition++){
   int detected=0, tested=0, falseMatches=0;
   var random=new Random(451);
   List<Long> times=new ArrayList<>();
   for(int i=0;i<clips.size();i++){
    Clip c=clips.get(i);
    Map<String,List<float[]>> library=Map.of("objetivo",List.of(Objects.requireNonNull(strongest(c.audio()))));
    for(int j=0;j<clips.size();j++){
     if(i!=j&&c.label().equals(clips.get(j).label()))continue;
     float[] audio=clips.get(j).audio().clone();
     if(condition>0) for(int k=0;k<audio.length;k++) audio[k]=audio[k]*.25118864f+(condition==2?(random.nextFloat()-.5f)*.012f:0);
     boolean match=false;
     String previous=null;
     for(int k=0;k+8000<=audio.length;k+=8000){
      long start=System.nanoTime();
      float[] x=PersonalSoundFeatures.INSTANCE.extract(Arrays.copyOfRange(audio,k,k+8000));
      var ranked=x==null?null:PersonalSoundFeatures.INSTANCE.rank(x,library);
      times.add(System.nanoTime()-start);
      if(ranked!=null&&(previous!=null||ranked.getSecond()>=.985)){match=true;break;}
      previous=ranked==null?null:ranked.getFirst();
     }
     if(i==j){ if(match)detected++; }
     else {tested++;if(match)falseMatches++;}
    }
   }
   Collections.sort(times);
   System.out.printf(Locale.ROOT,"misma grabación condición=%d TP=%d/12 falsos=%d/%d ms/bloque-mediana=%.3f%n",
     condition,detected,falseMatches,tested,times.get(times.size()/2)/1e6);
  }

 }
}
