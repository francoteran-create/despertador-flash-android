import com.despertadorflash.GuidedExample;
import com.despertadorflash.GuidedSoundPolicy;
import com.despertadorflash.PersonalSoundFeatures;
import java.nio.*;
import java.nio.file.*;
import java.util.*;

public class GuidedBench {
 static GuidedExample read(ByteBuffer bytes){
  float[] pcm=new float[8000], embedding=new float[1024];
  for(int n=0;n<pcm.length;n++)pcm[n]=bytes.getFloat();
  for(int n=0;n<embedding.length;n++)embedding[n]=bytes.getFloat();
  float[] spectrum=PersonalSoundFeatures.INSTANCE.extract(pcm);
  return spectrum==null?null:new GuidedExample(spectrum,embedding);
 }
 public static void main(String[] args) throws Exception{
  ByteBuffer data=ByteBuffer.wrap(Files.readAllBytes(Path.of(args[0]))).order(ByteOrder.LITTLE_ENDIAN);
  GuidedExample[][] examples=new GuidedExample[12][3];
  for(var row:examples)for(int n=0;n<3;n++)row[n]=read(data);
  GuidedExample ambient=read(data);
  for(int mode=0;mode<3;mode++){
   int tp=0,fp=0,positive=0,negative=0;
   for(int held=0;held<12;held++){
    int target=held/4;
    List<GuidedExample> training=new ArrayList<>();
    for(int n=target*4;n<target*4+4;n++)if(n!=held)training.add(examples[n][0]);
    for(int sample=0;sample<12;sample++){
     if(sample!=held && sample/4==target)continue;
     var v=examples[sample][mode];
     boolean found=v!=null&&GuidedSoundPolicy.INSTANCE.validates(v,training,mode==2?ambient:null);
     if(sample==held){positive++;if(found)tp++;}
     else{negative++;if(found)fp++;}
    }
   }
   System.out.printf("Condición %d: %d/%d positivos, %d/%d falsos positivos%n",mode,tp,positive,fp,negative);
  }
 }
}
