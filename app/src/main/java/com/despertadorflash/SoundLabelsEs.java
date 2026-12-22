package com.despertadorflash;

import java.util.Locale;

/** Conservative Spanish labels for YAMNet AudioSet classes.
 * An unidentified class is omitted rather than shown in English.
 */
public final class SoundLabelsEs {
 private SoundLabelsEs(){}
 public static String name(String raw){
  if(raw==null)return null;
  String s=raw.toLowerCase(Locale.ROOT);
  if(has(s,"doorbell","ding-dong"))return "POSIBLE TIMBRE DE PUERTA";
  if(has(s,"knock"))return "POSIBLES GOLPES O IMPACTOS";
  if(has(s,"door slam"))return "POSIBLE PORTAZO";
  if((s.contains("door")&&!has(s,"indoor","outdoor"))||s.contains("drawer"))return "POSIBLE PUERTA O CAJÓN";
  if(has(s,"tap","thump","bang","thud","pounding","hammer","slam"))return "POSIBLES GOLPES O IMPACTOS";
  if(has(s,"conversation"))return "POSIBLE CONVERSACIÓN";
  if(has(s,"speech","narration","whisper","babbling"))return "POSIBLE VOZ HUMANA";
  if(has(s,"shout","scream","yell"))return "POSIBLES GRITOS";
  if(has(s,"laughter","giggle","chuckle"))return "POSIBLES RISAS";
  if(has(s,"baby","crying","sobbing"))return "POSIBLE LLANTO";
  if(has(s,"bark"))return "POSIBLE PERRO LADRANDO";
  if(has(s,"dog"))return "POSIBLE PERRO";
  if(has(s,"howl"))return "POSIBLE AULLIDO";
  if(has(s,"whimper"))return "POSIBLE GEMIDO";
  if(word(s,"cat")||has(s,"meow","purr"))return "POSIBLE GATO";
  if(has(s,"bird","chirp","tweet","crow","rooster"))return "POSIBLES AVES";
  if(has(s,"siren"))return "POSIBLE SIRENA";
  if(has(s,"smoke detector","fire alarm"))return "POSIBLE ALARMA DE INCENDIO";
  if(has(s,"alarm","buzzer","beep","electronic beep"))return "POSIBLE ALARMA O PITIDO";
  if(has(s,"telephone","ringtone")||word(s,"phone"))return "POSIBLE TELÉFONO";
  if(has(s,"bell","chime"))return "POSIBLE CAMPANA";
  if(has(s,"footstep","walking","stomp","shuffle"))return "POSIBLES PASOS";
  if(has(s,"glass","shatter","crash"))return "POSIBLE ROTURA O IMPACTO";
  if(has(s,"explosion","firecracker","gunshot"))return "POSIBLE ESTALLIDO";
  if(has(s,"thunder"))return "POSIBLE TRUENO";
  if(has(s,"rain","water","splash","drip","pour","liquid"))return "POSIBLE AGUA";
  if(has(s,"wind"))return "POSIBLE VIENTO";
  if(has(s,"motorcycle"))return "POSIBLE MOTO";
  if(has(s,"aircraft","airplane","helicopter"))return "POSIBLE AERONAVE";
  if(has(s,"train","rail"))return "POSIBLE TREN";
  if(has(s,"french horn","brass instrument","musical horn"))return "POSIBLE MÚSICA";
  if(has(s,"horn","honk"))return "POSIBLE BOCINA";
  if(has(s,"traffic","engine","vehicle","truck","bus","idling")||word(s,"car"))return "POSIBLE VEHÍCULO";
  if(has(s,"music","singing","guitar","piano","violin","drum","instrument"))return "POSIBLE MÚSICA";
  if(has(s,"applause","clap"))return "POSIBLES APLAUSOS";
  if(has(s,"vacuum","blender","drill","machine","motor","printer","mechanism"))return "POSIBLE MÁQUINA";
  if(has(s,"typing","keyboard","typewriter"))return "POSIBLE TECLADO";
  if(has(s,"clock","tick"))return "POSIBLE RELOJ";
  if(has(s,"cough"))return "POSIBLE TOS";
  if(has(s,"sneeze"))return "POSIBLE ESTORNUDO";
  if(has(s,"breathing","snoring"))return "POSIBLE RESPIRACIÓN O RONQUIDO";
  if(has(s,"fire","crackle"))return "POSIBLE CREPITACIÓN";
  return null;
 }
 /** Narrow known substring collisions using the raw AudioSet category names. */
 public static String auditedName(String raw){
  if(raw==null)return null;
  switch(raw.trim().toLowerCase(Locale.ROOT)){
   // Match actual AudioSet names before the older substring rules.
   case "train":case "train whistle":case "train horn":case "railroad car, train wagon":
   case "train wheels squealing":case "subway, metro, underground":return "POSIBLE TREN";
   case "bellow":return "POSIBLES GRITOS";
   case "belly laugh":case "snicker":return "POSIBLES RISAS";
   case "crowd":case "chirp tone":return null;
   case "busy signal":case "dial tone":return "POSIBLE TELÉFONO";
   case "wind noise (microphone)":return "POSIBLE VIENTO";
   case "marimba, xylophone":case "vibraphone":case "saxophone":return "POSIBLE MÚSICA";
   case "microwave oven":case "jackhammer":return "POSIBLE MÁQUINA";
   case "machine gun":case "artillery fire":case "fireworks":return "POSIBLE ESTALLIDO";
   case "power windows, electric windows":case "motorboat, speedboat":return "POSIBLE VEHÍCULO";
   case "wind instrument, woodwind instrument":case "keyboard (musical)":
   case "tubular bells":return "POSIBLE MÚSICA";
   case "chainsaw":return "POSIBLE MÁQUINA";
   case "ocean":case "waves, surf":case "bathtub (filling or washing)":return "POSIBLE AGUA";
   case "slap, smack":case "whack, thwack":case "thunk":return "POSIBLES GOLPES O IMPACTOS";
   case "tapping (guitar technique)":return "POSIBLE MÚSICA";
   case "baby laughter":return "POSIBLES RISAS";
   case "microphone":return null;
   case "engine knocking":case "boat, water vehicle":return "POSIBLE VEHÍCULO";
   case "water tap, faucet":case "sink (filling or washing)":
   case "trickle, dribble":case "stream":return "POSIBLE AGUA";
   case "glass":case "breaking":case "crack":return null;
   case "shatter":return "POSIBLE ROTURA O IMPACTO";
   case "bow-wow":case "yip":return "POSIBLE PERRO LADRANDO";
   default:return name(raw);
  }
 }
 private static boolean has(String x,String... words){for(String w:words)if(x.contains(w))return true;return false;}
 /** Respect whole-word boundaries for short English classifier labels. */
 private static boolean word(String text,String token){
  int index=-1;
  while((index=text.indexOf(token,index+1))>=0){
   int end=index+token.length();
   boolean before=index==0||!Character.isLetter(text.charAt(index-1));
   boolean after=end==text.length()||!Character.isLetter(text.charAt(end));
   if(before&&after)return true;
  }
  return false;
 }
}
