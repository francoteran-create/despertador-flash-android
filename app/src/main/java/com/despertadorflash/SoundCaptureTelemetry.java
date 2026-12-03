package com.despertadorflash;

/**
 * In-memory microphone/IA diagnostics. No raw audio, labels, transcript,
 * profile or identifying personal data are recorded here.
 */
public final class SoundCaptureTelemetry {
 private long startedAt=-1L,lastCallbackAt=-1L,samples=0L,results=0L,recoveries=0L;
 private long firstPcm=-1,firstVisual=-1,visualDispatch=-1,recognitionWindow=-1,vibrationRequest=-1,dropped=0,lastDetection=-1;
 private double lastInferenceMs=-1;
 private String lastFailure="ninguno";

 public synchronized void begin(long elapsedMs){
  startedAt=elapsedMs;lastCallbackAt=-1L;samples=0L;results=0L;
  recoveries=0L;lastInferenceMs=-1;firstPcm=-1;firstVisual=-1;visualDispatch=-1;
  recognitionWindow=-1;vibrationRequest=-1;dropped=0;lastDetection=-1;lastFailure="ninguno";
 }
 public synchronized void samplesRead(int count){
  if(count>0)samples+=count;
 }
 public synchronized void captured(int count,long at,long lost){
  samplesRead(count);
  if(firstPcm<0)firstPcm=Math.max(0,at-startedAt);
  dropped=Math.max(dropped,lost);
 }
 public synchronized void spectrumPresented(long at,long readAt){
  if(firstVisual<0)firstVisual=Math.max(0,at-startedAt);
  visualDispatch=Math.max(0,at-readAt);
 }
 public synchronized void windowRecognized(long age){recognitionWindow=age;}
 public synchronized void eventConfirmed(long at){lastDetection=at;}
 public synchronized void vibrationRequested(long at){
  if(lastDetection>=0&&at>=lastDetection)vibrationRequest=at-lastDetection;
 }
 private static String time(long value){return value<0?"sin medición":Long.toString(value);}
 public synchronized void classified(long elapsedMs){
  if(elapsedMs>=0L){results++;lastCallbackAt=elapsedMs;}
 }
 public synchronized void classified(long elapsedMs,double inferenceMs){
  classified(elapsedMs);
  lastInferenceMs=inferenceMs;
 }
 public synchronized void recovering(String reason){
  recoveries++;
  lastFailure=safeReason(reason);
 }
 public synchronized void failed(String reason){
  lastFailure=safeReason(reason);
 }
 public synchronized long callbackAge(long now){
  return lastCallbackAt<0L||now<lastCallbackAt?-1L:now-lastCallbackAt;
 }
 public synchronized long getResults(){return results;}
 public synchronized long getSamples(){return samples;}
 public synchronized long getRecoveries(){return recoveries;}
 public synchronized String getLastFailure(){return lastFailure;}
 public synchronized String report(long now){
  return "Muestras recibidas: "+samples+
   "\nRespuestas del modelo: "+results+
   "\nEdad ultima respuesta (ms): "+(lastCallbackAt<0?"sin respuesta":String.valueOf(callbackAge(now)))+
   "\nInferencia local (ms): "+(lastInferenceMs<0?"sin medición":String.format(java.util.Locale.ROOT,"%.2f",lastInferenceMs))+
   "\nInicio → primer bloque / barra (ms): "+time(firstPcm)+" / "+time(firstVisual)+
   "\nLectura → dibujo de la barra (ms): "+time(visualDispatch)+
   "\nInicio de ventana → hipótesis (ms): "+time(recognitionWindow)+
   "\nConfirmación → solicitud de vibración (ms): "+time(vibrationRequest)+
   "\nFragmentos omitidos por atraso: "+dropped+
   "\nRecuperaciones del micrófono/modelo: "+recoveries+
   "\nÚltimo fallo: "+lastFailure;
 }
 private static String safeReason(String raw){
  if(raw==null||raw.isEmpty())return "fallo sin detalle";
  // Restrict to a short technical explanation to avoid accidentally exposing
  // strings that contain user-provided text from framework exceptions.
  String clean=raw.replace('\n',' ').replace('\r',' ').trim();
  return clean.length()>180?clean.substring(0,180):clean;
 }
}
