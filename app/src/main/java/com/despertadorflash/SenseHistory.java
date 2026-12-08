package com.despertadorflash;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Detected labels / transcribed phrases are written incrementally to private
 * text files, so an interrupted session is still readable. Raw audio is never saved.
 */
public final class SenseHistory {
 private static final String FOLDER="aurora_sense";
 private final File folder;
 private final String historyTitle;
 private final ArrayList<String> events=new ArrayList<>();
 private boolean active=false;
 private long started;
 private String kind;
 private SessionJournal journal;
 private boolean diskHealthy=true;
 private boolean batched;
 private int written;
 public SenseHistory(Context context){
  folder=new File(context.getFilesDir(),FOLDER);
  historyTitle=context.getString(R.string.brand_history_title, context.getString(R.string.brand_name));
  if(!folder.exists())folder.mkdirs();
 }
 private static String stamp(long time,String format){
  return new SimpleDateFormat(format,new Locale("es","AR")).format(new Date(time));
 }
 private String uniqueName(String suffix){
  String prefix=stamp(started,"yyyy-MM-dd_HH-mm-ss-SSS");
  String filename=prefix+"_"+suffix+".txt";
  for(int i=1;new File(folder,filename).exists();i++){
   filename=prefix+"_"+i+"_"+suffix+".txt";
  }
  return filename;
 }
 public String readForDisplay(File file) throws IOException{
  String record=read(file);
  String priorHeading="AURORA SENSE | ";
  return record.startsWith(priorHeading)?historyTitle+" | "+record.substring(priorHeading.length()):record;
 }
 public synchronized void begin(String type){begin(type,false);}
 public synchronized void begin(String type,boolean groupedWrites){
  batched=groupedWrites;written=0;
  started=System.currentTimeMillis();
  kind=type.equals("sonidos")?"sonidos":"conversacion";
  events.clear();journal=null;diskHealthy=true;active=true;
 }
 public synchronized void event(String observation){
  if(!active||observation==null||events.size()>=2000)return;
  String clean=observation.replace('\r',' ').replace('\n',' ').trim();
  if(clean.isEmpty())return;
  String dated="["+stamp(System.currentTimeMillis(),"HH:mm:ss")+"] "+clean;
  events.add(dated);
  if(!batched)checkpoint();
 }
 public synchronized void checkpoint(){
  if(!active||!diskHealthy||written>=events.size())return;
  try{
   if(journal==null){
    String suffix=kind.equals("sonidos")?"SONIDOS":"CONVERSACION";
    String name=uniqueName(suffix);
    String header=historyTitle+" | "+(kind.equals("sonidos")?"Reconocimiento de sonidos":"Transcripción de conversación")+
      "\nFecha: "+stamp(started,"dd/MM/yyyy")+"\nInicio: "+stamp(started,"HH:mm")+
      "\nResultados estimados por IA. No se guardó audio.";
    journal=new SessionJournal(folder,name,header);
   }
   journal.appendBatch(events.subList(written,events.size()));
   written=events.size();
  }catch(IOException error){
   diskHealthy=false;
   android.util.Log.w("Aurora","No se pudo guardar el bloque del historial",error);
  }
 }
 public synchronized File finish() throws IOException{
  if(!active)return null;
  checkpoint();
  active=false;
  if(events.isEmpty()){events.clear();return null;}
  if(diskHealthy&&journal!=null){
   try{
    File completed=journal.finish("Finalización: "+stamp(System.currentTimeMillis(),"HH:mm"));
    events.clear();journal=null;return completed;
   }catch(IOException error){
    diskHealthy=false;
    android.util.Log.w("Aurora","Error cerrando el historial incremental",error);
   }
  }
  // Fallback to original full write if the incremental writer could not persist.
  if(!folder.exists()&&!folder.mkdirs())throw new IOException("No se pudo crear carpeta de registros");
  String suffix=kind.equals("sonidos")?"SONIDOS":"CONVERSACION";
  File output=journal!=null?journal.file():new File(folder,uniqueName(suffix));
  android.util.AtomicFile recovered=new android.util.AtomicFile(output);
  FileOutputStream stream=recovered.startWrite();
  try{
   StringBuilder text=new StringBuilder();
   text.append(historyTitle).append(" | ").append(kind.equals("sonidos")?"Reconocimiento de sonidos":"Transcripción de conversación").append("\n");
   text.append("Fecha: ").append(stamp(started,"dd/MM/yyyy")).append("\n");
   text.append("Inicio: ").append(stamp(started,"HH:mm")).append("\n");
   text.append("Finalización: ").append(stamp(System.currentTimeMillis(),"HH:mm")).append("\n");
   text.append("Resultados estimados por IA. No se guardó audio.\n\n");
   for(int i=0;i<events.size();i++)text.append(i+1).append(". ").append(events.get(i)).append("\n");
   text.append("\nTotal de eventos: ").append(events.size()).append("\nESTADO: SESIÓN FINALIZADA\n");
   stream.write(text.toString().getBytes(StandardCharsets.UTF_8));
   recovered.finishWrite(stream);
   events.clear();journal=null;
  }catch(IOException failure){
   recovered.failWrite(stream);
   throw failure;
  }
  return output;
 }
 public synchronized boolean hasActive(){return active;}
 public File[] list(){
  File[] files=folder.listFiles((dir,name)->name.endsWith(".txt"));
  if(files==null)return new File[0];
  Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
  return files;
 }
 /** Only a TXT file belonging to this private history directory may be deleted. */
 public synchronized void delete(File file) throws IOException {
  if(file==null||!file.getName().endsWith(".txt")||!file.getCanonicalFile().getParentFile().equals(folder.getCanonicalFile()))
   throw new IOException("Registro no válido para borrar");
  if(!file.isFile()||!file.delete())throw new IOException("No se pudo borrar este registro");
 }
 public static String read(File file) throws IOException{
  if(file==null||!file.isFile()||file.length()>4_000_000)throw new IOException("Archivo no disponible o demasiado grande");
  ByteArrayOutputStream output=new ByteArrayOutputStream();
  try(FileInputStream input=new FileInputStream(file)){
   byte[] buffer=new byte[8192];int n;
   while((n=input.read(buffer))!=-1)output.write(buffer,0,n);
  }
  return output.toString("UTF-8");
 }
 public static String readableName(File file){
  String label=file.getName().replace(".txt","").replace("_SONIDOS"," · Sonidos").replace("_CONVERSACION"," · Conversación");
  return label.replaceFirst("^(\\d{4})-(\\d{2})-(\\d{2})_(\\d{2})-(\\d{2})-(\\d{2})-\\d{3}","$3/$2/$1 · $4:$5:$6");
 }
}
