package com.despertadorflash;

import android.Manifest;
import androidx.activity.ComponentActivity;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.WindowManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioRecord;
import android.os.*;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.io.File;
import java.io.IOException;
import java.util.Locale;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;
import com.google.mlkit.nl.translate.TranslateLanguage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Real microphone analysis. No fake observations and no background capture. */
public final class SenseActivity extends ComponentActivity {
 private static final int MIC_REQUEST=33;
 public static final String EXTRA_MODE="aurora_sense_mode";
 public static final String EXTRA_START_FROM_GESTURE="aurora_start_from_gesture";
 public static final int MODE_NONE=0, MODE_SPEECH=1, MODE_SOUND=2;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final ExecutorService work=Executors.newSingleThreadExecutor();
 private final java.util.concurrent.ScheduledExecutorService historyWorker=Executors.newSingleThreadScheduledExecutor();
 private java.util.concurrent.ScheduledFuture<?> historyCheckpoint;
 private final SoundEventGate foregroundSoundGate=new SoundEventGate(true);
 private SoundEventFeedback soundFeedback;
 private volatile int soundSession=0;
 private int historyGeneration=0;
 private SpeechRecognizer recognizer;
 private boolean speechInFlight;
 private final SpeechTiming speechTiming=new SpeechTiming();
 private final SpeechRetryController speechRetries=new SpeechRetryController();
 private int speechSession=0;
 private Runnable speechRetryTask;
 private final SpeechStallWatchdog speechWatchdog=new SpeechStallWatchdog();
 private Runnable speechWatchdogTask;
 private int speechWatchdogRestarts=0;
 private void scheduleSpeechRetry(long delay){
  if(mode!=MODE_SPEECH)return;
  final int token=speechSession;
  if(speechRetryTask!=null)main.removeCallbacks(speechRetryTask);
  speechRetryTask=()->{
   speechRetryTask=null;
   if(mode==MODE_SPEECH&&speechSession==token&&!speechInFlight)startSpeech();
  };
  main.postDelayed(speechRetryTask,delay);
 }
 private void cancelSpeechRetry(){
  speechSession++;
  if(speechRetryTask!=null){main.removeCallbacks(speechRetryTask);speechRetryTask=null;}
 }

 private void cancelSpeechWatchdog(){
  if(speechWatchdogTask!=null){main.removeCallbacks(speechWatchdogTask);speechWatchdogTask=null;}
  speechWatchdog.reset();
 }
 /**
  * Recover a recognizer that stops emitting callbacks without onError.
  * Already finalized phrases and the current session journal stay intact.
  */
 private void beginSpeechWatchdog(final SpeechRecognizer current){
  cancelSpeechWatchdog();
  speechWatchdog.started(SystemClock.elapsedRealtime());
  speechWatchdogTask=new Runnable(){
   @Override public void run(){
    if(mode!=MODE_SPEECH||recognizer!=current||!speechInFlight)return;
    if(speechWatchdog.timedOut(SystemClock.elapsedRealtime())){
     String reason=speechWatchdog.timeoutReason();
     speechWatchdogRestarts++;
     if(audioHealth!=null)audioHealth.setText(
      "Servicio de voz sin respuesta · reinicio "+speechWatchdogRestarts+" · sin audio guardado");
     keepUnconfirmedPartial();
     releaseSpeech();
     long delay=speechRetries.onTemporaryFailure();
     state.setText("VOZ EN RECONEXIÓN · SIN CAPTURA");
     detail.setText(reason+". Se conservan las frases anteriores. Reintento en "+
      ((delay+999)/1000)+" s. Durante este intervalo no hay transcripción.");
     scheduleSpeechRetry(delay);
     return;
    }
    main.postDelayed(this,1500L);
   }
  };
  main.postDelayed(speechWatchdogTask,1500L);
 }

 private volatile boolean soundRunning=false;
 private volatile boolean soundReconnecting=false;
 private volatile AudioRecord audioRecord;
 private boolean experimentalSpeaker;
 private volatile String soundRouteReport="";
 private int mode=MODE_NONE, requestedMode=MODE_NONE, screenMode=MODE_SPEECH;
 private LinearLayout root;
 private ScrollView pageScroll;
 private SoundStage soundStage;
 private ConversationStage conversationStage;
 private final java.util.Map<String,java.util.List<View>> stagePanels=new java.util.LinkedHashMap<>();
 private final java.util.Map<String,Long> stageAccepted=new java.util.HashMap<>();
 private volatile boolean soundScreenVisible;
 private volatile boolean stageMotionEnabled=true;
 private volatile boolean legacySpectrum;
 private boolean stageHistoryOpen;
 private final android.database.ContentObserver stageMotionSettings=new android.database.ContentObserver(new Handler(Looper.getMainLooper())){
  @Override public void onChange(boolean selfChange){readStageMotionSetting();}
 };
 private FrameLayout screenFrame,wideOverlay;
 private TextView wideOriginal,wideTranslation,wideLabel,wideIntensity;
 private ScrollView wideTranslationPanel;
 private boolean manualTranslationRequested=false;
 private AuroraSpectrumView wideSpectrum;
 private volatile boolean wideMode=false;
 private final SoundCaptureTelemetry captureStats=new SoundCaptureTelemetry();
 private volatile int lastSpeechError=-1;
 private volatile int speechFinalResults=0,speechPartialResults=0;
 private TextView audioHealth;
 private TextView state, result, detail;
 private AuroraVisualEngineView visual;
 private AuroraCloudMascotView cloudMascot;
 private Button speechButton, soundsButton, translateButton;
 private TextView translationResult, translationStatus, translationOriginal;

 private Spinner translationTargetPicker;
 private String activeTranslationPair="";
 private boolean translationModelReady=false,translationModelDownloading=false;
 private final TranslationWorkQueue translationQueue=new TranslationWorkQueue();
 private long newestTranslationId=-1L;
 private volatile String lastTranslationFailure="ninguno";
 private final LiveTranscript transcript=new LiveTranscript();
 private int speechTurn;
 private SpeechCheckDialog speechCheck;
 private int recoveredDrafts;
 private int translationTarget=-1, translationGeneration=0;
 private Spinner languagePicker;
 private int languageSelection=0;
 private Translator translator;
 private String lastTranscript="";

 private SenseHistory history;
 private LinearLayout eventsView;
 private LinearLayout feedbackPanel;
 private TextView feedbackStats;
 private TextView soundCount;
 private ScrollView eventsScroll;
 private Button openSaved;
 private File lastSaved;
 private File pendingExport;
 private String lastSoundLabel="";
 private long lastSoundTime=0;
 private String candidateSound=""; private int candidateHits=0; private long candidateSince=0;
 private int minConfidence=30;
 private int eventCount=0;
 private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density+.5f);}
 private GradientDrawable bg(int a,int b){return AuroraDesign.surface(this,a,b,0xff427997,24);}
 private TextView text(String content,int size,int color){TextView t=new TextView(this);t.setText(content);t.setTextSize(size);t.setTextColor(color);t.setPadding(dp(12),dp(12),dp(12),dp(12));return t;}
 private Button button(String content){Button b=new Button(this);b.setText(content);AuroraDesign.neonAction(b);return b;}
 @Override public void onCreate(Bundle saved){
  super.onCreate(saved);history=new SenseHistory(this);
  boolean backgroundWasActive=getSharedPreferences("aurora",0).getBoolean(AuroraSoundMonitorService.KEY_ACTIVE,false);
  // One microphone owner at a time. Entering live Sense stops the background monitor.
  if(getSharedPreferences("aurora",0).getBoolean(AuroraSoundMonitorService.KEY_ACTIVE,false)){
   try{startService(new Intent(this,AuroraSoundMonitorService.class).setAction(AuroraSoundMonitorService.STOP));}
   catch(Exception ignored){}
   Toast.makeText(this,"Escucha continua detenida para usar el micrófono aquí",Toast.LENGTH_LONG).show();
  }
  screenMode=getIntent().getIntExtra(EXTRA_MODE,MODE_SPEECH)==MODE_SOUND?MODE_SOUND:MODE_SPEECH;
  if(screenMode==MODE_SPEECH)setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
  draw();
  if(screenMode==MODE_SOUND){
   attachSoundStage();
   if(saved==null&&getIntent().getBooleanExtra(EXTRA_START_FROM_GESTURE,false)){
    getIntent().removeExtra(EXTRA_START_FROM_GESTURE);
    main.postDelayed(()->{
     if(mode==MODE_NONE&&!isFinishing()&&getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
      toggle(MODE_SOUND);
    },backgroundWasActive?550L:180L);
   }
  }else{
   attachConversationStage();
   // Let Android release the previous microphone owner before acquiring it here.
   final int launchSession=speechSession;
   main.postDelayed(()->{
    if(launchSession==speechSession&&mode==MODE_NONE&&requestedMode==MODE_NONE&&speechCheck==null&&
       !isFinishing()&&getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
     toggle(screenMode);
   },backgroundWasActive?550L:0L);
  }
 }
 private void draw(){
  ScrollView scroll=new ScrollView(this);
  pageScroll=scroll;
  root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
  root.setPadding(dp(17),dp(14),dp(17),dp(25));
  root.setBackgroundColor(Color.TRANSPARENT);scroll.addView(root);
  screenFrame=AuroraDesign.menuFrame(this,scroll);
  setContentView(screenFrame);
  LinearLayout top=new LinearLayout(this);top.setGravity(Gravity.CENTER_VERTICAL);root.addView(top);
  Button back=button("‹");back.setContentDescription(getString(R.string.brand_back, getString(R.string.brand_name)));
  top.addView(back,new LinearLayout.LayoutParams(dp(56),dp(54)));back.setOnClickListener(v->finish());
  TextView heading=text(screenMode==MODE_SOUND?"SONIDOS":"CONVERSACIÓN",23,Color.WHITE);
  heading.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));heading.setGravity(Gravity.CENTER);
  top.addView(heading,new LinearLayout.LayoutParams(0,dp(62),1f));
  Button other=button(screenMode==MODE_SOUND?"◉  VOZ":"◖))  SONIDOS");
  top.addView(other,new LinearLayout.LayoutParams(dp(112),dp(54)));
  other.setOnClickListener(v->{
   stopAll(true);
   Intent destination=new Intent(this,SenseActivity.class);
   destination.putExtra(EXTRA_MODE,screenMode==MODE_SOUND?MODE_SPEECH:MODE_SOUND);
   startActivity(destination);finish();
  });
  root.addView(AuroraDesign.overline(this,getString(R.string.brand_sense_eyebrow, getString(R.string.brand_name))));
  TextView intro=text(screenMode==MODE_SOUND?"Escuchá lo que sucede a tu alrededor.":"Transcribí la conversación y traducí cuando lo necesites.",15,0xffcbddee);
  intro.setGravity(Gravity.CENTER);root.addView(intro);
  if(screenMode==MODE_SOUND){
   cloudMascot=new AuroraCloudMascotView(this);
   root.addView(cloudMascot,new LinearLayout.LayoutParams(-1,-2));
  }
  visual=new AuroraVisualEngineView(this,screenMode==MODE_SOUND?AuroraVisualEngineView.SOUND:AuroraVisualEngineView.SPEECH);
  LinearLayout.LayoutParams vis=new LinearLayout.LayoutParams(-1,-2);vis.bottomMargin=dp(6);root.addView(visual,vis);
  // Old decorative renderer is kept in code; portrait instead displays
  // the new lightweight black/white mascot for both modes.
  visual.setVisibility(View.GONE);
  state=text("MICRÓFONO APAGADO",16,0xff8fe8df);state.setGravity(Gravity.CENTER);
  state.setBackground(bg(0xff0c303f,0xff14264b));root.addView(state);
  Button settings=button("⚙  CONFIGURACIÓN");root.addView(settings);
  LinearLayout options=new LinearLayout(this);options.setOrientation(LinearLayout.VERTICAL);
  options.setVisibility(View.GONE);root.addView(options);
  settings.setOnClickListener(v->{boolean open=options.getVisibility()!=View.VISIBLE;options.setVisibility(open?View.VISIBLE:View.GONE);settings.setText(open?"⚙  CERRAR CONFIGURACIÓN":"⚙  CONFIGURACIÓN");});
  if(screenMode==MODE_SOUND){
   Button testNotification=button("PROBAR NOTIFICACIÓN EN TELÉFONO · SIN MICRÓFONO");
   options.addView(testNotification,new LinearLayout.LayoutParams(-1,dp(58)));
   testNotification.setOnClickListener(v->{
    String report=AuroraPhoneAlerts.post(this,"POSIBLE TIMBRE DE PUERTA",true);
    new android.app.AlertDialog.Builder(this).setTitle("PRUEBA DE NOTIFICACIONES")
     .setMessage(report+"\n\n"+AuroraPhoneAlerts.report(this))
     .setPositiveButton("VER AJUSTES DE ANDROID",(d,w)->{
      android.content.Intent go=android.os.Build.VERSION.SDK_INT>=26?
       new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra("android.provider.extra.APP_PACKAGE",getPackageName()):
       new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        android.net.Uri.parse("package:"+getPackageName()));
      startActivity(go);
     }).setNegativeButton("CERRAR",null).show();
   });
  }
  String initial="";
  lastTranscript="";
  if(screenMode==MODE_SOUND){
   options.addView(AuroraDesign.overline(this,"SENSIBILIDAD DE ESCUCHA"));
   LinearLayout sensitivityRow=new LinearLayout(this);sensitivityRow.setOrientation(LinearLayout.HORIZONTAL);
   options.addView(sensitivityRow,new LinearLayout.LayoutParams(-1,dp(65)));
   String[] titles={"ALTA","EQUILIBRADA","PRECISA"};
   final Button[] choices=new Button[3];
   int selectedSensitivity=Math.max(0,Math.min(2,getPreferences(MODE_PRIVATE).getInt("sense_sensitivity",1)));
   minConfidence=selectedSensitivity==0?22:selectedSensitivity==2?45:30;
   for(int i=0;i<choices.length;i++){
    final int selected=i;
    Button choice=button(titles[i]);choice.setTextSize(12);choices[i]=choice;
    int from=i==selectedSensitivity?0xff126979:0xff182b42;
    int to=i==selectedSensitivity?0xff255b79:0xff242849;
    AuroraDesign.action(choice,from,to,i==selectedSensitivity?0xff89fbeb:0xff426783);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(63),1f);
    if(i>0)lp.leftMargin=dp(6);
    sensitivityRow.addView(choice,lp);
    choice.setOnClickListener(v->{
     minConfidence=selected==0?22:selected==2?45:30;
     getPreferences(MODE_PRIVATE).edit().putInt("sense_sensitivity",selected).apply();
     for(int k=0;k<choices.length;k++){
      AuroraDesign.action(choices[k],k==selected?0xff126979:0xff182b42,
       k==selected?0xff255b79:0xff242849,k==selected?0xff89fbeb:0xff426783);
      choices[k].setSelected(k==selected);
     }
     Toast.makeText(this,"Sensibilidad: "+titles[selected].toLowerCase(Locale.ROOT),Toast.LENGTH_SHORT).show();
    });
   }
   TextView sensitivityHint=text("Alta: más detecciones · Precisa: menos avisos falsos",13,0xffa8cadd);
   options.addView(sensitivityHint);
  }else{
   options.addView(AuroraDesign.overline(this,"IDIOMA DE LA CONVERSACIÓN"));
   languageSelection=AuroraLanguageCatalog.validIndex(
    getPreferences(MODE_PRIVATE).getInt("sense_language",0));
   Spinner sourcePicker=new Spinner(this);
   ArrayAdapter<String> sourceAdapter=new ArrayAdapter<>(this,
    android.R.layout.simple_spinner_item,AuroraLanguageCatalog.LABELS);
   sourceAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
   sourcePicker.setAdapter(sourceAdapter);
   sourcePicker.setSelection(languageSelection);
   sourcePicker.setContentDescription("Elegir idioma hablado");
   options.addView(sourcePicker,new LinearLayout.LayoutParams(-1,dp(58)));
   sourcePicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
    @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
    @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
     int chosen=AuroraLanguageCatalog.validIndex(position);
     if(languageSelection==chosen)return;
     boolean restart=mode==MODE_SPEECH;
     if(restart)stopAll(true); // Close the journal in the original language before clearing the text.
     languageSelection=chosen;
     if(translationTarget==chosen){
      translationTarget=AuroraLanguageCatalog.defaultDestination(chosen);
      getPreferences(MODE_PRIVATE).edit().putInt("translation_target",translationTarget).apply();
      if(translationTargetPicker!=null)translationTargetPicker.setSelection(translationTarget);
     }
     getPreferences(MODE_PRIVATE).edit().putInt("sense_language",chosen).apply();
     invalidateTranslation();
     manualTranslationRequested=false;
     lastTranscript="";transcript.clear();
     if(result!=null)result.setText("Esperando nueva conversación…");
     if(translationResult!=null)translationResult.setText("Traducción disponible cuando la solicites.");
     if(translationOriginal!=null)translationOriginal.setText(selectedLanguageName(languageSelection)+" → "+selectedLanguageName(translationTarget));
     if(restart)toggle(MODE_SPEECH);
    }
   });
  }
  if(screenMode==MODE_SPEECH){
   options.addView(AuroraDesign.overline(this,"IDIOMA PARA TRADUCIR CUANDO LO PIDAS"));
   int preferred=getPreferences(MODE_PRIVATE).getInt("translation_target",-1);
   translationTarget=preferred>=0&&preferred<AuroraLanguageCatalog.count()&&preferred!=languageSelection?
    preferred:AuroraLanguageCatalog.defaultDestination(languageSelection);
   translationTargetPicker=new Spinner(this);
   ArrayAdapter<String> targetAdapter=new ArrayAdapter<>(this,
    android.R.layout.simple_spinner_item,AuroraLanguageCatalog.LABELS);
   targetAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
   translationTargetPicker.setAdapter(targetAdapter);
   translationTargetPicker.setSelection(translationTarget);
   translationTargetPicker.setContentDescription("Elegir idioma de traducción");
   options.addView(translationTargetPicker,new LinearLayout.LayoutParams(-1,dp(58)));
   translationTargetPicker.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
    @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
    @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){
     int chosen=AuroraLanguageCatalog.validIndex(position);
     if(chosen==translationTarget)return;
     if(chosen==languageSelection){
      Toast.makeText(SenseActivity.this,"Elegí un idioma distinto del original",Toast.LENGTH_SHORT).show();
      translationTargetPicker.setSelection(translationTarget);
      return;
     }
     translationTarget=chosen;
     getPreferences(MODE_PRIVATE).edit().putInt("translation_target",chosen).apply();
     invalidateTranslation();
     manualTranslationRequested=false;
     if(translationOriginal!=null)translationOriginal.setText(selectedLanguageName(languageSelection)+" → "+selectedLanguageName(translationTarget));
     if(translationResult!=null)translationResult.setText("Traducción disponible cuando la solicites.");
     if(translationStatus!=null)translationMessage("Destino elegido. Para traducir, tocá TRADUCIR ÚLTIMA FRASE.");
     syncWideText();
    }
   });
  }
  LinearLayout controls=new LinearLayout(this);controls.setOrientation(LinearLayout.HORIZONTAL);
  LinearLayout.LayoutParams controlsParams=new LinearLayout.LayoutParams(-1,-2);controlsParams.topMargin=dp(12);
  root.addView(controls,controlsParams);
  if(screenMode==MODE_SPEECH){
   speechButton=button("🎙  ESCUCHAR");controls.addView(speechButton,new LinearLayout.LayoutParams(0,dp(68),1f));
   speechButton.setOnClickListener(v->toggle(MODE_SPEECH));
  }else{
   soundsButton=button("◖))  ESCUCHAR");controls.addView(soundsButton,new LinearLayout.LayoutParams(0,dp(68),1f));
   soundsButton.setOnClickListener(v->toggle(MODE_SOUND));
  }
  Button stop=button("■  DETENER");AuroraDesign.action(stop,0xff66334d,0xff4a253c,0xffa76e89);
  LinearLayout.LayoutParams stopParams=new LinearLayout.LayoutParams(0,dp(68),1f);stopParams.leftMargin=dp(9);
  controls.addView(stop,stopParams);stop.setOnClickListener(v->stopAll(true));
  LinearLayout rotateRow=new LinearLayout(this);
  rotateRow.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
  root.addView(rotateRow,new LinearLayout.LayoutParams(-1,dp(56)));
  RotatePhoneIconView rotate=new RotatePhoneIconView(this);
  rotateRow.addView(rotate,new LinearLayout.LayoutParams(dp(56),dp(56)));
  rotate.setOnClickListener(v->enterWideMode());
  root.addView(AuroraDesign.overline(this,screenMode==MODE_SOUND?"SONIDO ACTUAL":"LO QUE SE DIJO · ORIGINAL"));
  result=text(screenMode==MODE_SOUND?"Buscando sonidos…":initial.isEmpty()?"Esperando conversación…":initial,25,Color.WHITE);
  result.setGravity(Gravity.CENTER);result.setTypeface(Typeface.create("sans-serif-medium",Typeface.BOLD));
  result.setMinHeight(dp(126));result.setBackground(bg(0xff143447,0xff201e45));
  root.addView(result);
  if(screenMode==MODE_SPEECH){
   root.addView(AuroraDesign.overline(this,"TRADUCCIÓN A PEDIDO"));
   translationOriginal=text(selectedLanguageName(languageSelection)+" → "+selectedLanguageName(translationTarget),14,0xffb8e8fa);
   root.addView(translationOriginal);
   translationResult=text("Traducción disponible cuando la solicites.",26,Color.WHITE);
   translationResult.setMinHeight(dp(114));
   translationResult.setTextIsSelectable(true);
   translationResult.setGravity(Gravity.CENTER_VERTICAL);
   translationResult.setBackground(bg(0xff0d434e,0xff1a3658));
   root.addView(translationResult,new LinearLayout.LayoutParams(-1,-2));
   translationStatus=text("La transcripción es en vivo. Solo se traduce cuando toques el botón; la primera descarga puede necesitar Internet.",14,0xffbee9eb);
   root.addView(translationStatus);
   translateButton=button("TRADUCIR ÚLTIMA FRASE");
   root.addView(translateButton,new LinearLayout.LayoutParams(-1,dp(54)));
   translateButton.setOnClickListener(v->translateLast());
  }
  detail=text("El micrófono funciona únicamente mientras la escucha está activa.",14,0xffcad9f0);
  root.addView(detail);
  audioHealth=text("DIAGNÓSTICO: todavía sin respuestas del detector.",12,0xffb8ddec);
  Button diagnostic=button("COPIAR DIAGNÓSTICO (SIN AUDIO)");
  diagnostic.setOnClickListener(v->copySoundDiagnostic());
  int historyStart=root.getChildCount();
  if(screenMode==MODE_SOUND&&getSharedPreferences("aurora",0).getBoolean("sense_feedback_mode",false)){
   TextView note=text("MODO PRUEBA: marcá ACERTÓ o NO COINCIDE para las últimas detecciones. "
    +getString(R.string.brand_event_missed_tip, getString(R.string.brand_name)),13,0xffb0dfee);
   root.addView(note);
   Button missed=button("REGISTRAR SONIDO NO DETECTADO");
   root.addView(missed,new LinearLayout.LayoutParams(-1,dp(62)));
   missed.setOnClickListener(v->{
    String[] categories=SoundValidationMetrics.LABELS;
    new android.app.AlertDialog.Builder(this)
     .setTitle(getString(R.string.brand_event_missed_prompt, getString(R.string.brand_name)))
     .setItems(categories,(d,which)->{
      if(mode!=MODE_SOUND){
       Toast.makeText(this,"Iniciá la escucha para registrar una omisión",Toast.LENGTH_SHORT).show();
       return;
      }
      String kind=SoundValidationMetrics.KEYS[which];
      if(SoundValidationStore.record(this,kind,false,true)){
       refreshFeedbackSummary();
       Toast.makeText(this,"Omisión registrada en el resumen local",Toast.LENGTH_SHORT).show();
      }else{
       Toast.makeText(this,"No se pudo guardar la omisión",Toast.LENGTH_LONG).show();
      }
      // No audio recording or sound TXT is created.
     })
     .setNegativeButton("Cancelar",null).show();
   });
  }
  if(screenMode==MODE_SOUND&&getSharedPreferences("aurora",0).getBoolean("sense_feedback_mode",false)){
   feedbackStats=text("Validaciones manuales: sin datos",13,0xffb7eeea);
   root.addView(feedbackStats);
   feedbackPanel=new LinearLayout(this);
   feedbackPanel.setOrientation(LinearLayout.VERTICAL);
   root.addView(feedbackPanel);
   refreshFeedbackSummary();
  }
  root.addView(AuroraDesign.overline(this,screenMode==MODE_SOUND?"ÚLTIMOS 30 SONIDOS":"HISTORIAL DE ESTA CONVERSACIÓN"));
  if(screenMode==MODE_SOUND){
   LinearLayout topHistory=new LinearLayout(this);topHistory.setGravity(Gravity.CENTER_VERTICAL);
   soundCount=text("0/30 eventos",13,0xffb8ddec);
   topHistory.addView(soundCount,new LinearLayout.LayoutParams(0,-2,1f));
   Button clearSounds=button("BORRAR LISTA");clearSounds.setTextSize(11);
   topHistory.addView(clearSounds,new LinearLayout.LayoutParams(dp(138),dp(48)));
   clearSounds.setOnClickListener(v->new android.app.AlertDialog.Builder(this)
    .setTitle("Borrar los últimos sonidos")
    .setMessage("Solo se borran los últimos eventos detectados. Las conversaciones guardadas no se modifican.")
    .setNegativeButton("CANCELAR",null)
    .setPositiveButton("BORRAR",(dialog,which)->{
     RecentSoundEvents.clear(this);
     showRecentSounds();
    }).show());
   root.addView(topHistory);
  }
  eventsScroll=new ScrollView(this);eventsScroll.setFillViewport(false);
  eventsScroll.setBackground(bg(0xff122b3c,0xff171b35));
  eventsView=new LinearLayout(this);eventsView.setOrientation(LinearLayout.VERTICAL);
  eventsView.setPadding(dp(8),dp(7),dp(8),dp(8));
  eventsScroll.addView(eventsView);
  root.addView(eventsScroll,new LinearLayout.LayoutParams(-1,dp(screenMode==MODE_SOUND?300:205)));
  TextView empty=text(screenMode==MODE_SOUND?"Los últimos 30 sonidos detectados aparecen aquí.":"Las frases de la conversación aparecen aquí.",15,0xffa3b8d2);
  eventsView.addView(empty);
  File[] files=ConversationRecordFilter.conversations(history.list());lastSaved=files.length>0?files[0]:null;
  if(screenMode==MODE_SOUND)showRecentSounds();
  if(screenMode==MODE_SOUND){
   java.util.List<View> historyItems=new java.util.ArrayList<>();
   for(int index=historyStart;index<root.getChildCount();index++)historyItems.add(root.getChildAt(index));
   stagePanels.put("history",historyItems);
   stagePanels.put("sensitivity",java.util.Collections.singletonList(options));
   stagePanels.put("diagnostic",java.util.Arrays.asList(audioHealth,diagnostic,detail));
  }
  openSaved=button("ABRIR ÚLTIMO ARCHIVO");
  root.addView(openSaved);openSaved.setOnClickListener(v->showFile(lastSaved));
  openSaved.setVisibility(screenMode==MODE_SPEECH&&lastSaved!=null?View.VISIBLE:View.GONE);
  Button assistant=button(getString(R.string.brand_assist_photo, getString(R.string.brand_name)));
  root.addView(assistant);
  assistant.setOnClickListener(v->startActivity(new Intent(this,AuroraAssistActivity.class)));
  Button folder=button("📁  CARPETA DE REGISTROS");
  root.addView(folder);folder.setOnClickListener(v->startActivity(new Intent(this,RecordsActivity.class)));
  folder.setVisibility(screenMode==MODE_SPEECH?View.VISIBLE:View.GONE);
  root.addView(AuroraDesign.overline(this,"HERRAMIENTAS OPCIONALES"));
  root.addView(audioHealth);
  root.addView(diagnostic);
  if(screenMode==MODE_SPEECH){
   Button testTranslation=button("PROBAR TRADUCTOR CON TEXTO ESCRITO");
   root.addView(testTranslation);
   testTranslation.setOnClickListener(v->showManualTranslationTest());
   stagePanels.put("languages",java.util.Collections.singletonList(options));
   stagePanels.put("translation",java.util.Arrays.asList(translationOriginal,translationStatus,translateButton));
   stagePanels.put("history",java.util.Arrays.asList(eventsScroll,openSaved));
   stagePanels.put("diagnostic",java.util.Arrays.asList(detail,diagnostic,testTranslation));
  }
  TextView safety=text(getString(R.string.brand_sense_safety, getString(R.string.brand_name)),13,0xffc3d6eb);
  root.addView(safety);
  updateModeVisibility();
  buildWideView();
  TextWatcher mirror=new TextWatcher(){
   public void beforeTextChanged(CharSequence v,int start,int count,int after){}
   public void onTextChanged(CharSequence v,int start,int before,int count){syncWideText();}
   public void afterTextChanged(Editable value){}
  };
  result.addTextChangedListener(mirror);
  state.addTextChangedListener(mirror);
  if(translationResult!=null)translationResult.addTextChangedListener(mirror);
  if(translationStatus!=null)translationStatus.addTextChangedListener(mirror);
  syncWideText();
 }
 private void attachConversationStage(){
  conversationStage=new ConversationStage(this);
  pageScroll.setVisibility(View.GONE);
  screenFrame.addView(conversationStage.getView(),new FrameLayout.LayoutParams(-1,-1));
  updateConversationIdentity();
  updateConversationStage();
 }
 private void updateConversationIdentity(){
  if(conversationStage==null)return;
  conversationStage.identity(NeonIdentity.menuPortrait(this,dp(50)),NeonIdentity.displayName(this));
 }
 private void updateConversationStage(){
  if(conversationStage!=null)conversationStage.update(result.getText().toString(),
   state.getText().toString(),translationResult.getText().toString(),mode==MODE_SPEECH,manualTranslationRequested,
   translationStatus.getText().toString());
 }
 void performConversationAction(String action){
  switch(action){
   case "start": if(mode!=MODE_SPEECH&&requestedMode==MODE_NONE)toggle(MODE_SPEECH);break;
   case "stop": stopAll(true);break;
   case "back": if(wideMode)leaveWideMode();else finish();break;
   case "profile":startActivity(new Intent(this,ProfileActivity.class));break;
   case "records":startActivity(new Intent(this,RecordsActivity.class));break;
   case "assist":startActivity(new Intent(this,AuroraAssistActivity.class));break;
   case "sounds":
    stopAll(true);
    startActivity(new Intent(this,SenseActivity.class).putExtra(EXTRA_MODE,MODE_SOUND));
    finish();
    break;
   case "rotate": if(wideMode)leaveWideMode();else enterWideMode();break;
   case "languages":showStagePanel(action,"Idiomas");break;
   case "translation":showStagePanel(action,"Traducción a pedido");break;
   case "history":showStagePanel(action,"Historial de esta conversación");break;
   case "diagnostic":showStagePanel(action,"Diagnóstico y pruebas");break;
   case "speechCheck":
    if(speechCheck==null){
     Intent test=speechRequest().putExtra(RecognizerIntent.EXTRA_LANGUAGE,"es-AR");
     speechCheck=new SpeechCheckDialog(this,test,()->stopAll(true),()->speechCheck=null);
     speechCheck.show();
    }
    break;
  }
 }
 private void attachSoundStage(){
  soundStage=new SoundStage(this);
  pageScroll.setVisibility(View.GONE);
  screenFrame.addView(soundStage.getView(),new FrameLayout.LayoutParams(-1,-1));
  TextWatcher statusWatcher=new TextWatcher(){
   public void beforeTextChanged(CharSequence text,int start,int count,int after){}
   public void onTextChanged(CharSequence text,int start,int before,int count){updateStageStatus();}
   public void afterTextChanged(Editable value){}
  };
  state.addTextChangedListener(statusWatcher);
  detail.addTextChangedListener(statusWatcher);
  updateStageStatus();
 }
 private void updateStageStatus(){
  if(soundStage!=null)soundStage.status(mode==MODE_SOUND,state.getText().toString(),detail.getText().toString());
 }
 private void readStageMotionSetting(){
  stageMotionEnabled=android.provider.Settings.Global.getFloat(getContentResolver(),
   android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f;
  if(!stageMotionEnabled&&soundStage!=null)soundStage.clearSpectrum();
  if(legacySpectrum&&wideSpectrum!=null)wideSpectrum.setListening(stageMotionEnabled&&soundRunning);
 }
 @Override protected void onStart(){
  super.onStart();
  if(soundStage!=null){
   readStageMotionSetting();
   getContentResolver().registerContentObserver(android.provider.Settings.Global.getUriFor(
    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE),false,stageMotionSettings);
  }
 }
 @Override protected void onResume(){
  super.onResume();
  soundScreenVisible=true;
  updateConversationIdentity();
  if(legacySpectrum&&wideSpectrum!=null)wideSpectrum.setListening(stageMotionEnabled&&soundRunning);
 }
 @Override protected void onPause(){
  if(speechCheck!=null)speechCheck.close();
  soundScreenVisible=false;
  if(soundStage!=null)soundStage.clearSpectrum();
  if(legacySpectrum&&wideSpectrum!=null)wideSpectrum.setListening(false);
  super.onPause();
 }
 void performSoundAction(String action){
  switch(action){
   case "start":
    if(mode!=MODE_SOUND&&requestedMode==MODE_NONE)toggle(MODE_SOUND);
    break;
   case "stop": stopAll(true);break;
   case "back": if(wideMode)leaveWideMode();else finish();break;
   case "rotate": if(wideMode)leaveWideMode();else enterWideMode();break;
   case "spectrum":
    if(wideMode)leaveWideMode();
    legacySpectrum=true;
    enterWideMode();
    break;
   case "alerts":openStagePreferences("AVISOS POR TIPO DE SONIDO");break;
   case "vibration":case "flash":openStagePreferences("AVISOS AL DETECTAR SONIDOS");break;
   case "preferences":openStagePreferences("");break;
   case "records":startActivity(new Intent(this,RecordsActivity.class));break;
   case "assist":startActivity(new Intent(this,AuroraAssistActivity.class));break;
   case "voice":
    stopAll(true);
    startActivity(new Intent(this,SenseActivity.class).putExtra(EXTRA_MODE,MODE_SPEECH));
    finish();
    break;
   case "history":showStagePanel(action,"Historial de sonidos");break;
   case "sensitivity":showStagePanel(action,"Sensibilidad");break;
   case "diagnostic":showStagePanel(action,"Diagnóstico");break;
   case "speaker":toggleExperimentalSpeaker();break;
   case "input":chooseSoundInput();break;
   case "personal":stopAll(true);startActivity(new Intent(this,PersonalSoundsActivity.class));break;
   case "lab":stopAll(true);startActivity(new Intent(this,SoundLabActivity.class));break;
  }
 }
 private void openStagePreferences(String section){
  startActivity(new Intent(this,MainActivity.class).putExtra(MainActivity.EXTRA_SETTINGS_SECTION,section));
 }
 private void showStagePanel(String name,String title){
  java.util.List<View> children=stagePanels.get(name);
  if(children==null)return;
  ScrollView scroll=new ScrollView(this);
  LinearLayout list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);
  list.setPadding(dp(12),dp(5),dp(12),dp(10));
  for(View child:children){
   if(child.getParent() instanceof android.view.ViewGroup)((android.view.ViewGroup)child.getParent()).removeView(child);
   list.addView(child);
   if(child!=openSaved)child.setVisibility(View.VISIBLE);
  }
  scroll.addView(list);
  android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle(title)
   .setView(scroll).setPositiveButton("Cerrar",null).create();
  if("history".equals(name)&&screenMode==MODE_SOUND){
   stageHistoryOpen=true;
   showRecentSounds();
   dialog.setOnDismissListener(d->stageHistoryOpen=false);
  }
  if("translation".equals(name)){
   translateButton.setOnClickListener(v->{translateLast();if(manualTranslationRequested)dialog.dismiss();});
  }
  dialog.show();
 }
 /** Visualización en la misma Activity y sin abrir otro micrófono.
  * Android no recrea esta pantalla al cambiar orientación (ver Manifest).
  */
 private void buildWideView(){
  wideOverlay=new FrameLayout(this);
  wideOverlay.setBackgroundColor(Color.BLACK);
  wideOverlay.setVisibility(View.GONE);
  screenFrame.addView(wideOverlay,new FrameLayout.LayoutParams(-1,-1));
  LinearLayout content=new LinearLayout(this);
  content.setOrientation(LinearLayout.VERTICAL);
  content.setBackgroundColor(Color.BLACK);
  content.setPadding(dp(9),dp(9),dp(9),dp(9));
  wideOverlay.addView(content,new FrameLayout.LayoutParams(-1,-1));
  if(screenMode==MODE_SPEECH){
   ScrollView spoken=new ScrollView(this);
   spoken.setFillViewport(true);spoken.setBackgroundColor(Color.BLACK);
   content.addView(spoken,new LinearLayout.LayoutParams(-1,0,1.4f));
   wideOriginal=text("Esperando conversación…",40,Color.WHITE);
   wideOriginal.setTextIsSelectable(true);
   wideOriginal.setGravity(Gravity.CENTER);
   wideOriginal.setPadding(dp(32),dp(8),dp(32),dp(8));
   spoken.addView(wideOriginal);
   wideTranslationPanel=new ScrollView(this);
   wideTranslationPanel.setFillViewport(true);
   wideTranslationPanel.setBackgroundColor(Color.BLACK);
   content.addView(wideTranslationPanel,new LinearLayout.LayoutParams(-1,0,1f));
   wideTranslation=text("Traducción disponible cuando la solicites.",30,Color.WHITE);
   wideTranslation.setTextIsSelectable(true);
   wideTranslation.setGravity(Gravity.CENTER);
   wideTranslation.setPadding(dp(25),dp(7),dp(25),dp(7));
   wideTranslationPanel.addView(wideTranslation);
   wideTranslationPanel.setVisibility(View.GONE);
  }else{
   wideSpectrum=new AuroraSpectrumView(this);
   wideSpectrum.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
   content.addView(wideSpectrum,new LinearLayout.LayoutParams(-1,0,1f));
   wideLabel=text("Escuchando sonidos…",27,Color.WHITE);
   wideLabel.setGravity(Gravity.CENTER);wideLabel.setMaxLines(3);
   content.addView(wideLabel,new LinearLayout.LayoutParams(-1,dp(98)));
   content.addView(text(SoundStageKt.SOUND_APPROXIMATION_WARNING,12,0xffd0cdcf));
  }
  // Single small back control; stopping/saving remains on the main screen.
  TextView back=text("‹",30,Color.WHITE);
  back.setGravity(Gravity.CENTER);
  back.setPadding(0,0,0,0);
  back.setBackgroundColor(Color.TRANSPARENT);
  back.setContentDescription("Volver a vertical sin detener la escucha");
  back.setClickable(true);back.setFocusable(true);
  FrameLayout.LayoutParams backPosition=new FrameLayout.LayoutParams(
   dp(48),dp(48),Gravity.TOP|Gravity.START);
  backPosition.topMargin=dp(2);backPosition.leftMargin=dp(2);
  wideOverlay.addView(back,backPosition);
  back.setOnClickListener(v->leaveWideMode());
 }
 private void syncWideText(){
  updateConversationStage();
  if(screenMode==MODE_SPEECH){
   if(wideOriginal!=null&&result!=null)wideOriginal.setText(result.getText());
   if(wideTranslation!=null&&translationResult!=null)wideTranslation.setText(translationResult.getText());
   if(wideTranslationPanel!=null)
    wideTranslationPanel.setVisibility(manualTranslationRequested?View.VISIBLE:View.GONE);
  }else if(wideLabel!=null&&result!=null)wideLabel.setText(result.getText());
 }
 private void enterWideMode(){
  if(wideOverlay==null||wideMode)return;
  wideMode=true;
  if(conversationStage!=null||soundStage!=null&&!legacySpectrum){
   setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
   return;
  }
  wideOverlay.setVisibility(View.VISIBLE);
  wideOverlay.bringToFront();
  if(wideSpectrum!=null)wideSpectrum.setListening(stageMotionEnabled&&soundRunning&&mode==MODE_SOUND);
  syncWideText();
  getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  getWindow().getDecorView().setSystemUiVisibility(
   View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
   View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
  setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
 }
 private void leaveWideMode(){
  if(!wideMode)return;
  wideMode=false;
  if(conversationStage!=null||soundStage!=null&&!legacySpectrum){
   setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
   return;
  }
  if(wideSpectrum!=null)wideSpectrum.setListening(false);
  if(wideOverlay!=null)wideOverlay.setVisibility(View.GONE);
  getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  getWindow().getDecorView().setSystemUiVisibility(0);
  setRequestedOrientation(soundStage==null?ActivityInfo.SCREEN_ORIENTATION_PORTRAIT:ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
  legacySpectrum=false;
 }
 @Override public void onConfigurationChanged(Configuration config){
  super.onConfigurationChanged(config);
  if(wideOverlay!=null)wideOverlay.requestLayout();
 }
 @Override public void onBackPressed(){
  if(wideMode){leaveWideMode();return;}
  super.onBackPressed();
 }
 private void showRecentSounds(){
  if(screenMode!=MODE_SOUND||eventsView==null||(soundStage!=null&&!stageHistoryOpen))return;
  eventsView.removeAllViews();
  java.util.List<SoundTimeline.Entry> recent=RecentSoundEvents.snapshot(this);
  if(soundCount!=null)soundCount.setText(recent.size()+"/30 eventos detectados");
  if(recent.isEmpty()){
   eventsView.addView(text("Todavía no hay sonidos confirmados. La lista se completa al detectar eventos.",15,0xffa3b8d2));
  }else{
   java.text.SimpleDateFormat format=new java.text.SimpleDateFormat("dd/MM HH:mm:ss",Locale.getDefault());
   for(SoundTimeline.Entry entry:recent){
    LinearLayout item=new LinearLayout(this);item.setOrientation(LinearLayout.VERTICAL);
    item.setPadding(dp(7),dp(4),dp(7),dp(5));item.setBackground(bg(0xff162f44,0xff202943));
    TextView clock=text(format.format(new java.util.Date(entry.timestamp)),12,0xffb0d5e7);
    clock.setPadding(dp(5),0,dp(5),0);
    TextView label=text(entry.label,16,0xfff3faff);
    label.setPadding(dp(5),0,dp(5),dp(4));
    item.addView(clock);item.addView(label);
    LinearLayout.LayoutParams margin=new LinearLayout.LayoutParams(-1,-2);
    margin.bottomMargin=dp(5);
    eventsView.addView(item,margin);
   }
  }
  eventCount=recent.size();
  if(eventsScroll!=null)eventsScroll.post(()->eventsScroll.scrollTo(0,0));
 }
 private void addTimeline(String content){
  if(screenMode==MODE_SOUND||eventsView==null)return;
  if(eventCount==0)eventsView.removeAllViews();
  // Keep UI responsive after long monitoring sessions. The saved journal
  // still retains the complete session up to its separate storage limit.
  while(eventsView.getChildCount()>=(screenMode==MODE_SOUND?RecentSoundEvents.LIMIT:90))eventsView.removeViewAt(0);
  TextView item=text(content,17,0xffe7f6ff);
  item.setBackground(bg(eventCount%2==0?0xff183d52:0xff252e56,0xff12253b));
  LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);params.setMargins(0,dp(3),0,dp(3));
  eventsView.addView(item,params);eventCount++;
  eventsScroll.post(()->eventsScroll.fullScroll(View.FOCUS_DOWN));
 }
 /**
  * Optional tester feedback for one detected event. Simultaneous sounds
  * get independent controls. No audio is recorded or retained.
  */
 private void recordSoundEvent(String label,int score){
  RecentSoundEvents.add(this,label,score);
  if(cloudMascot!=null)cloudMascot.showConfirmedEvent(label);
  showRecentSounds();
  captureStats.eventConfirmed(SystemClock.elapsedRealtime());
  if(soundFeedback!=null)soundFeedback.onConfirmed(label,true);
  AuroraPhoneAlerts.post(this,label,false);
  if(!getSharedPreferences("aurora",0).getBoolean("sense_feedback_mode",false)||feedbackPanel==null)return;
  // Preserve up to five unanswered prompts, not just the latest event.
  while(feedbackPanel.getChildCount()>=10)feedbackPanel.removeViewAt(0);
  feedbackPanel.addView(text("¿Coincidió este sonido? "+label+" · IA "+score+"/100",14,0xffe5f8ff));
  LinearLayout feedback=new LinearLayout(this);
  feedback.setOrientation(LinearLayout.HORIZONTAL);
  Button yes=button("ACERTÓ");
  Button no=button("NO COINCIDE");
  yes.setTextSize(12);no.setTextSize(12);
  LinearLayout.LayoutParams a=new LinearLayout.LayoutParams(0,dp(54),1f);
  LinearLayout.LayoutParams b=new LinearLayout.LayoutParams(0,dp(54),1f);
  b.leftMargin=dp(7);
  feedback.addView(yes,a);feedback.addView(no,b);
  feedbackPanel.addView(feedback);
  yes.setContentDescription("Confirmar detección correcta: "+label);
  no.setContentDescription("Marcar detección incorrecta: "+label);
  yes.setOnClickListener(v->saveSoundFeedback(label,score,true,yes,no));
  no.setOnClickListener(v->saveSoundFeedback(label,score,false,yes,no));
 }
 private void refreshFeedbackSummary(){
  if(feedbackStats==null)return;
  SoundValidationMetrics m=SoundValidationStore.read(this);
  feedbackStats.setText("PRUEBAS MANUALES · ACIERTOS "+m.totalYes()+
   " · INCORRECTOS "+m.totalNo()+" · OMITIDOS "+m.totalMissed());
 }
 private void saveSoundFeedback(String label,int score,boolean correct,Button yes,Button no){
  if(mode!=MODE_SOUND){
   Toast.makeText(this,"Iniciá la escucha para evaluar este sonido",Toast.LENGTH_SHORT).show();
   return;
  }
  yes.setEnabled(false);no.setEnabled(false);
  String verdict=correct?"ACERTÓ":"NO COINCIDE";
  // This is user feedback, not an independently measured accuracy metric.
  String entry="VALIDACIÓN MANUAL · "+verdict+" · "+label+" · puntaje IA "+score+"/100";
  boolean saved=SoundValidationStore.record(this,
   SoundValidationMetrics.kindForSound(label),correct,false);
  if(!saved){
   yes.setEnabled(true);no.setEnabled(true);
   Toast.makeText(this,"No se pudo guardar la evaluación",Toast.LENGTH_LONG).show();
   return;
  }
  refreshFeedbackSummary();
  Toast.makeText(this,verdict+" · guardado en estadísticas privadas",Toast.LENGTH_SHORT).show();
 }
 private void beginHistory(String type){
  eventCount=0;eventsView.removeAllViews();lastSoundLabel="";lastSoundTime=0;
  candidateSound="";candidateHits=0;candidateSince=0;
  historyGeneration++;
  if(screenMode==MODE_SOUND){
   history=null;
   showRecentSounds();
   detail.setText("Últimos 30 sonidos en la app. No se generan archivos de sonidos.");
   return;
  }
  invalidateTranslation(); // New session must not inherit pending translations.
  if(screenMode==MODE_SPEECH){
   manualTranslationRequested=false;
   speechFinalResults=0;speechPartialResults=0;recoveredDrafts=0;
   speechWatchdogRestarts=0;lastSpeechError=-1;
   speechTiming.reset();
   lastTranscript="";transcript.clear();
   if(result!=null)result.setText("Escuchando… Esperando la primera frase.");
   if(translationResult!=null)translationResult.setText("Esperando una frase para traducir…");
   if(translationOriginal!=null)
    translationOriginal.setText(selectedLanguageName(languageSelection)+" → "+selectedLanguageName(translationTarget));
   translationMessage("Transcribiendo solamente. Tocá TRADUCIR ÚLTIMA FRASE cuando quieras.");
  }
  history=new SenseHistory(this);
  history.begin(type,true);
  final SenseHistory sessionHistory=history;
  historyCheckpoint=historyWorker.scheduleWithFixedDelay(sessionHistory::checkpoint,900,900,
   java.util.concurrent.TimeUnit.MILLISECONDS);
  TextView placeholder=text("Escuchando… Las detecciones se agregarán aquí.",15,0xffa3b8d2);
  eventsView.addView(placeholder);
  detail.setText("Se guardan las frases originales y las traducciones que alcancen a completarse. No se graba audio.");
 }
 private void recordEvent(String observation){
  addTimeline(observation);
  if(screenMode==MODE_SOUND)return;
  final SenseHistory captured=history;
  if(captured!=null)historyWorker.execute(()->captured.event(observation));
 }
 private void finishHistory(){
  final SenseHistory closing=history;
  if(closing==null)return;
  history=null;
  if(historyCheckpoint!=null){historyCheckpoint.cancel(false);historyCheckpoint=null;}
  final int generation=historyGeneration;
  final String latest=lastTranscript;
  historyWorker.execute(()->{
   if(!latest.isEmpty())getSharedPreferences("aurora",0).edit().putString("sense_last_transcript",latest).apply();
   try{
    File saved=closing.finish();
    if(saved==null)return;
    String copyError=null;
    try{
     SavedFolderManager copies=new SavedFolderManager(this);
     // Saving in AURORA's private history is already successful.
     // External copying is OPTIONAL; no selected folder is not an error.
     if(copies.selectedFolder()!=null)copies.copyOne(saved);
    }catch(IOException error){copyError=error.getMessage();}
    final String warning=copyError;
    main.post(()->{
     if(isFinishing()||isDestroyed()||generation!=historyGeneration)return;
     lastSaved=saved;
     if(warning!=null&&detail!=null)detail.setText("Registro guardado, pero no se copió a la carpeta elegida: "+warning);
     if(openSaved!=null){openSaved.setVisibility(View.VISIBLE);openSaved.setText("ABRIR ARCHIVO GUARDADO · "+SenseHistory.readableName(saved));}
    });
   }catch(IOException error){
    main.post(()->{
     if(!isFinishing()&&!isDestroyed()&&generation==historyGeneration&&detail!=null)
      detail.setText("No se pudo guardar el registro: "+error.getMessage());
    });
   }
  });
 }
 private void showFile(File selected){
  if(selected==null){Toast.makeText(this,"Todavía no hay archivos guardados",Toast.LENGTH_SHORT).show();return;}
  try{
   ScrollView scroll=new ScrollView(this);
   TextView content=text(history.readForDisplay(selected),16,0xffeaf7ff);content.setTextIsSelectable(true);
   content.setBackgroundColor(0xff101b30);scroll.addView(content);
   new android.app.AlertDialog.Builder(this).setTitle(SenseHistory.readableName(selected)).setView(scroll).setNeutralButton("EXPORTAR", (d,w)->exportFile(selected)).setPositiveButton("CERRAR",null).show();
  }catch(IOException e){new android.app.AlertDialog.Builder(this).setMessage("No se pudo abrir el archivo: "+e.getMessage()).setPositiveButton("OK",null).show();}
 }
 private void exportFile(File selected){
  if(selected==null)return;
  pendingExport=selected;
  Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
  intent.addCategory(Intent.CATEGORY_OPENABLE);
  intent.setType("text/plain");
  intent.putExtra(Intent.EXTRA_TITLE,selected.getName());
  try{startActivityForResult(intent,71);}
  catch(Exception e){Toast.makeText(this,"No se puede abrir el selector de archivos",Toast.LENGTH_LONG).show();}
 }
 @Override protected void onActivityResult(int requestCode,int resultCode,Intent data){
  super.onActivityResult(requestCode,resultCode,data);
  if(requestCode!=71)return;
  if(resultCode!=RESULT_OK||data==null||data.getData()==null||pendingExport==null){pendingExport=null;return;}
  try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData())){
   if(out==null)throw new IOException("No se pudo abrir el destino");
   out.write(SenseHistory.read(pendingExport).getBytes(java.nio.charset.StandardCharsets.UTF_8));
   out.flush();
   Toast.makeText(this,"Historial exportado correctamente",Toast.LENGTH_LONG).show();
  }catch(Exception e){Toast.makeText(this,"Error al exportar: "+e.getMessage(),Toast.LENGTH_LONG).show();}
  pendingExport=null;
 }
 private void showHistory(){
  File[] files=ConversationRecordFilter.conversations(history.list());if(files.length==0){Toast.makeText(this,"No hay escuchas guardadas todavía",Toast.LENGTH_SHORT).show();return;}
  String[] labels=new String[files.length];for(int i=0;i<files.length;i++)labels[i]=SenseHistory.readableName(files[i]);
  new android.app.AlertDialog.Builder(this).setTitle(getString(R.string.brand_saved_listening, getString(R.string.brand_name))).setItems(labels,(d,which)->showFile(files[which])).setNegativeButton("CERRAR",null).show();
 }
 private void copySoundDiagnostic(){
  StringBuilder report=new StringBuilder();
  report.append(getString(R.string.brand_sense_report, getString(R.string.brand_name)));
  report.append("Aplicación: ").append(getPackageName()).append("\n");
  try{report.append("Versión: ").append(getPackageManager().getPackageInfo(getPackageName(),0).versionName).append("\n");}
  catch(Exception ignored){report.append("Versión: no disponible\n");}
  report.append("Sistema: ").append(android.os.Build.MANUFACTURER).append(" ")
   .append(android.os.Build.MODEL).append(" · Android SDK ")
   .append(android.os.Build.VERSION.SDK_INT).append("\n");
  report.append("Módulo: ").append(screenMode==MODE_SOUND?"SONIDOS":"CONVERSACIÓN").append("\n");
  report.append("Modo activo: ").append(mode).append("\n");
  report.append("Micrófono autorizado: ")
   .append(checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED).append("\n");
  android.net.ConnectivityManager network=
   (android.net.ConnectivityManager)getSystemService(CONNECTIVITY_SERVICE);
  android.net.NetworkCapabilities capabilities=network==null?null:
   network.getNetworkCapabilities(network.getActiveNetwork());
  report.append("Conexión validada: ").append(capabilities!=null&&
   capabilities.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)).append("\n");
  report.append("Motor de voz Android disponible: ")
   .append(SpeechRecognizer.isRecognitionAvailable(this)).append("\n");
  if(screenMode==MODE_SPEECH){
   report.append("Idioma solicitado: ").append(recognizedLanguage()).append("\n");
   report.append("Frases sin confirmación final: ").append(recoveredDrafts).append("\n");
  }
  report.append(speechTiming.report()).append("\n");
  report.append("Frases completas recibidas: ").append(speechFinalResults).append("\n");
  report.append("Frases parciales recibidas: ").append(speechPartialResults).append("\n");
  report.append("Reinicios de voz por falta de respuesta: ").append(speechWatchdogRestarts).append("\n");
  report.append("Último código error de voz: ").append(lastSpeechError).append("\n");
  report.append("Último fallo de traducción: ").append(lastTranslationFailure).append("\n");
  if(lastSpeechError>0)report.append("Detalle de voz: ")
   .append(SpeechRetryController.explanation(lastSpeechError)).append("\n");
  report.append(captureStats.report(SystemClock.elapsedRealtime())).append("\n");
  if(!soundRouteReport.isEmpty()){
   report.append(getString(mode==MODE_SOUND?R.string.capture_current_diagnostic:R.string.capture_last_diagnostic)).append("\n");
   report.append(soundRouteReport).append("\n");
  }
  report.append("AVISO: el informe no contiene sonidos grabados, etiquetas ni frases.");
  android.content.ClipboardManager clipboard=
   (android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
  if(clipboard!=null){
   clipboard.setPrimaryClip(android.content.ClipData.newPlainText(getString(R.string.brand_sense_clipboard, getString(R.string.brand_name)),report.toString()));
   Toast.makeText(this,"Diagnóstico copiado, pegalo en el chat para revisar el error.",Toast.LENGTH_LONG).show();
  }
 }
 private void toggle(int next){
  if(next!=screenMode||speechCheck!=null)return;
  if(mode==next){stopAll(true);return;}
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
   requestedMode=next;requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},MIC_REQUEST);return;
  }
  stopAll(false);mode=next;if(visual!=null){visual.setListening(true);visual.setDetected(false);}if(cloudMascot!=null)cloudMascot.setListening(true);beginHistory(next==MODE_SOUND?"sonidos":"conversacion");updateModeVisibility();
  if(next==MODE_SPEECH)startSpeech();else startSounds();
 }
 @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
  super.onRequestPermissionsResult(code,permissions,grants);
  if(code==MIC_REQUEST){int next=requestedMode;requestedMode=MODE_NONE;
   if(grants.length>0&&grants[0]==PackageManager.PERMISSION_GRANTED&&next!=MODE_NONE)toggle(next);
   else {state.setText("PERMISO DE MICRÓFONO DENEGADO");detail.setText(getString(R.string.brand_sense_permissions, getString(R.string.brand_name)));}
  }
 }
 private void updateModeVisibility(){
  boolean isSpeech=screenMode==MODE_SPEECH;
  if(languagePicker!=null)languagePicker.setVisibility(isSpeech?View.VISIBLE:View.GONE);
  if(translateButton!=null)translateButton.setVisibility(isSpeech?View.VISIBLE:View.GONE);
 }
 private String recognizedLanguage(){
  return AuroraLanguageCatalog.speechTag(languageSelection);
 }
 private void keepUnconfirmedPartial(){
  String entry=transcript.interrupt();
  if(entry.isEmpty())return;
  recoveredDrafts++;
  recordEvent(entry);
  result.setText(transcript.display());
 }
 private static ArrayList<String> recognitionResults(Bundle data){
  return data==null?null:data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
 }
 private String targetLanguage(int selected){
  return AuroraLanguageCatalog.translationTag(selected);
 }
 private void translationMessage(String message){
  if(translationStatus!=null)translationStatus.setText(message);
 }
 private String selectedLanguageName(int choice){
  return AuroraLanguageCatalog.name(choice);
 }
 private void invalidateTranslation(){
  translationGeneration++;
  translationQueue.clear();
  newestTranslationId=-1L;
  if(translator!=null){translator.close();translator=null;}
  activeTranslationPair="";
  translationModelReady=false;translationModelDownloading=false;
 }
 private void showManualTranslationTest(){
  EditText written=new EditText(this);
  written.setInputType(android.text.InputType.TYPE_CLASS_TEXT|
   android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
  written.setTextSize(18);written.setTextColor(Color.WHITE);
  written.setHintTextColor(0xffbedbea);
  written.setHint("Escribí una frase en "+selectedLanguageName(languageSelection));
  written.setMinLines(2);
  written.setPadding(dp(18),dp(15),dp(18),dp(15));
  new android.app.AlertDialog.Builder(this)
   .setTitle("PRUEBA MANUAL DEL TRADUCTOR")
   .setMessage("Este ensayo no usa el micrófono ni se agrega a la conversación guardada.")
   .setView(written)
   .setNegativeButton("CERRAR",null)
   .setPositiveButton("TRADUCIR",(dialog,which)->{
    String phrase=written.getText().toString().trim();
    if(phrase.isEmpty()){Toast.makeText(this,"Escribí una frase primero",Toast.LENGTH_SHORT).show();return;}
    translatePhrase(phrase,false);
    if(pageScroll!=null&&translationResult!=null)
     pageScroll.post(()->pageScroll.smoothScrollTo(0,Math.max(0,translationResult.getTop()-dp(60))));
   }).show();
 }
 private void translateLast(){
  String phrase=transcript.latest();
  if(phrase.isEmpty()){
   translationMessage("Todavía no reconocí ninguna frase. También podés probar un texto escrito en herramientas.");
   return;
  }
  manualTranslationRequested=true;
  syncWideText();
  translatePhrase(phrase,true);
 }
 /**
  * Translate only after pressing TRADUCIR. Cache ML Kit
  * for each source/target pair, and ignore superseded async callbacks.
  */
 private void translatePhrase(String phrase,boolean automatic){
  if(translationResult==null||phrase==null)return;
  final String clean=phrase.trim();
  if(clean.isEmpty())return;
  final String source=targetLanguage(languageSelection);
  final String destination=targetLanguage(translationTarget);
  if(source.equals(destination)){
   translationResult.setText("Elegí dos idiomas diferentes.");
   translationMessage("El idioma de la conversación y el destino no pueden coincidir.");
   return;
  }
  final String pair=source+"→"+destination;
  if(!pair.equals(activeTranslationPair)||translator==null){
   invalidateTranslation();
   TranslatorOptions options=new TranslatorOptions.Builder()
    .setSourceLanguage(source).setTargetLanguage(destination).build();
   try{translator=Translation.getClient(options);}
   catch(Exception error){
    lastTranslationFailure="INICIALIZACIÓN "+error.getClass().getSimpleName();
    translationResult.setText("No pude iniciar el traductor.");
    translationMessage("Error al preparar ML Kit. El texto original seguirá guardándose.");
    return;
   }
   activeTranslationPair=pair;
  }
  TranslationWorkQueue.Item item=translationQueue.offer(
   clean,selectedLanguageName(translationTarget),automatic);
  if(item==null){
   translationResult.setText("Hay demasiadas frases esperando traducción.");
   translationMessage("La cola está llena. El texto original se conserva. Detené o probá más tarde.");
   lastTranslationFailure="COLA COMPLETA";
   if(automatic)recordEvent("TRADUCCIÓN NO REALIZADA · cola llena · original conservado");
   return;
  }
  newestTranslationId=item.id;
  translationOriginal.setText((automatic?(transcript.provisional()?"FRASE PARCIAL":"ÚLTIMA FRASE RECONOCIDA"):"PRUEBA ESCRITA")+
   " · "+selectedLanguageName(languageSelection)+" → "+selectedLanguageName(translationTarget));
  translationResult.setText(translationModelReady?"Esperando turno de traducción…":"Preparando el idioma…");
  translationMessage("Traducción solicitada. Trabajos pendientes: "+translationQueue.size()+".");
  pumpTranslationQueue();
 }
 private void pumpTranslationQueue(){
  if(translator==null||isFinishing()||isDestroyed())return;
  TranslationWorkQueue.Item task=translationQueue.start();
  if(task==null)return;
  final Translator client=translator;
  final int generation=translationGeneration;
  if(translationModelReady){
   runQueuedTranslation(generation,task,client);
   return;
  }
  translationModelDownloading=true;
  if(displayTranslation(task)){
   translationResult.setText("Descargando o preparando idioma…");
   translationMessage("La primera traducción puede necesitar Internet. Las frases se mantienen en orden.");
  }
  client.downloadModelIfNeeded()
   .addOnSuccessListener(value->{
    if(!isCurrentTranslation(generation,task,client))return;
    translationModelDownloading=false;
    translationModelReady=true;
    runQueuedTranslation(generation,task,client);
   })
   .addOnFailureListener(error->{
    if(!isCurrentTranslation(generation,task,client))return;
    translationModelDownloading=false;
    lastTranslationFailure="DESCARGA "+error.getClass().getSimpleName();
    translationQueue.clear();
    if(displayTranslation(task)){
     translationResult.setText("No pude preparar el idioma de traducción.");
     translationMessage("Revisá Internet y tocá REINTENTAR. Las frases originales están guardadas.");
    }
   });
 }
 private boolean isCurrentTranslation(int generation,TranslationWorkQueue.Item task,Translator client){
  return generation==translationGeneration&&task!=null&&
   translationQueue.isActive(task.id)&&client!=null&&translator==client&&
   !isFinishing()&&!isDestroyed();
 }
 private boolean displayTranslation(TranslationWorkQueue.Item task){
  return task.id==newestTranslationId&&(!task.fromMicrophone||
   (manualTranslationRequested&&task.phrase.equals(transcript.latest())));
 }
 private void runQueuedTranslation(int generation,TranslationWorkQueue.Item task,Translator client){
  if(!isCurrentTranslation(generation,task,client))return;
  if(displayTranslation(task)){
   translationResult.setText("Traduciendo…");
   translationMessage("Procesando la traducción solicitada.");
  }
  // A stalled remote task must not block the remaining queue indefinitely.
  main.postDelayed(()->{
   if(!isCurrentTranslation(generation,task,client))return;
   lastTranslationFailure="TIEMPO DE TRADUCCIÓN AGOTADO";
   if(task.fromMicrophone)recordEvent("TRADUCCIÓN NO REALIZADA ("+
    task.language+") · se agotó el tiempo · original: "+shortOriginal(task.phrase));
   if(displayTranslation(task)){
    translationResult.setText("La traducción está demorando demasiado.");
    translationMessage("El original quedó guardado. Podés reintentar la última frase.");
   }
   translationQueue.complete(task.id);
   pumpTranslationQueue();
  },45000L);
  client.translate(task.phrase)
   .addOnSuccessListener(translated->{
    if(!isCurrentTranslation(generation,task,client))return;
    String clean=translated==null?"":translated.trim();
    if(clean.isEmpty()){
     if(task.fromMicrophone)recordEvent("TRADUCCIÓN NO REALIZADA ("+
      task.language+") · sin texto · original: "+shortOriginal(task.phrase));
     if(displayTranslation(task)){
      translationResult.setText("El traductor no devolvió texto.");
      translationMessage("La transcripción original está guardada. Probá REINTENTAR.");
     }
    }else{
     if(task.fromMicrophone){
      // Store a bilingual reference that can be read again after stopping.
      recordEvent("TRADUCCIÓN ("+task.language+") de «"+
       shortOriginal(task.phrase)+"»: "+clean);
     }
     if(displayTranslation(task)){
      translationResult.setText(clean);
      translationMessage(task.fromMicrophone&&transcript.provisional()?
       "Traducción de texto parcial. Puede cambiar al completar la frase.":"TRADUCCIÓN LISTA");
     }
    }
    translationQueue.complete(task.id);
    pumpTranslationQueue();
   })
   .addOnFailureListener(error->{
    if(!isCurrentTranslation(generation,task,client))return;
    lastTranslationFailure="TRADUCTOR "+error.getClass().getSimpleName();
    if(task.fromMicrophone)recordEvent("TRADUCCIÓN NO REALIZADA ("+
     task.language+") · original: "+shortOriginal(task.phrase));
    if(displayTranslation(task)){
     translationResult.setText("No pude traducir esta frase.");
     translationMessage("Error de ML Kit. El original se guardó; podés reintentar.");
    }
    translationQueue.complete(task.id);
    pumpTranslationQueue();
   });
 }
 private String shortOriginal(String original){
  String compact=original.replace('\n',' ').replace('\r',' ').trim();
  return compact.length()>90?compact.substring(0,90)+"…":compact;
 }
 private Intent speechRequest(){
   Intent intent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
   intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
   intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE,recognizedLanguage());
   intent.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true);
   // Advisory to Android's service. Leave room for softer endings and short pauses.
   intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS,1050L);
   intent.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,700L);
   intent.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,3);
   return intent;
 }
 private void startSpeech(){
  if(mode!=MODE_SPEECH||speechInFlight)return;
  OpeningAudio.stop();
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){
   state.setText("MICRÓFONO SIN PERMISO");detail.setText("Volvé a autorizar el micrófono desde Android.");
   stopAll(false);return;
  }
  state.setText("ESCUCHANDO CONVERSACIÓN");
  if(transcript.latest().isEmpty()&&eventCount==0)result.setText("Hablá a un volumen cómodo cerca del micrófono…");
  detail.setText("Transcripción activa. Las pausas no interrumpen el historial; el micrófono se detiene al salir.");
  if(!SpeechRecognizer.isRecognitionAvailable(this)){
   state.setText("SIN RECONOCIMIENTO DE VOZ");
   if(transcript.latest().isEmpty())result.setText("No hay servicio de transcripción en este teléfono.");
   stopAll(false);return;
  }
  try{
   if(recognizer==null){
    boolean local=Build.VERSION.SDK_INT>=31&&SpeechRecognizer.isOnDeviceRecognitionAvailable(this);
    recognizer=local?SpeechRecognizer.createOnDeviceSpeechRecognizer(this):SpeechRecognizer.createSpeechRecognizer(this);
    speechTiming.engine(local);
   }
   final SpeechRecognizer current=recognizer;
   bindSpeechListener(current);
   Intent intent=speechRequest();
   speechInFlight=true;
   speechTiming.request(SystemClock.elapsedRealtime());
   beginSpeechWatchdog(current);
   current.startListening(intent);
  }catch(SecurityException permissionError){
   releaseSpeech();
   state.setText("MICRÓFONO SIN PERMISO");
   detail.setText("Android denegó el micrófono. Autorizalo antes de iniciar otra sesión.");
   stopAll(false);
  }catch(RuntimeException ex){
   releaseSpeech();
   long delay=speechRetries.onTemporaryFailure();
   if(delay>=0&&mode==MODE_SPEECH){
    state.setText("INTENTANDO RECUPERAR MICRÓFONO");
    detail.setText("No se pudo iniciar el servicio de voz. Reintentando sin perder la sesión.");
    scheduleSpeechRetry(delay);
   }else{
    state.setText("TRANSCRIPCIÓN DETENIDA");
    detail.setText("No se pudo iniciar el reconocimiento: "+ex.getMessage());
    stopAll(false);
   }
  }
 }

 private void bindSpeechListener(final SpeechRecognizer current){
   final int turn=++speechTurn;
   current.setRecognitionListener(new RecognitionListener(){
    public void onReadyForSpeech(Bundle params){
     if(turn==speechTurn&&mode==MODE_SPEECH&&recognizer==current&&speechInFlight){
      long now=SystemClock.elapsedRealtime();
      speechWatchdog.ready(now);
      speechTiming.ready(now);
      speechTiming.route(getSystemService(android.media.AudioManager.class));
      state.setText("ESCUCHANDO · HABLÁ AHORA");
     }
    }
    public void onBeginningOfSpeech(){
     if(turn==speechTurn&&mode==MODE_SPEECH&&recognizer==current&&speechInFlight){
      if(cloudMascot!=null)cloudMascot.setSpeaking(true);
      speechWatchdog.speechBegan(SystemClock.elapsedRealtime());
      state.setText("DETECTANDO VOZ");
     }
    }
    public void onRmsChanged(float rms){
     if(turn!=speechTurn)return;
     if(mode!=MODE_SPEECH||recognizer!=current||!speechInFlight)return;
     speechTiming.rms(rms);
     if(visual!=null)visual.setEnergy(Math.max(0f,Math.min(1f,rms/12f)));
    }
    public void onBufferReceived(byte[] buffer){}
    public void onEndOfSpeech(){
     if(turn==speechTurn&&mode==MODE_SPEECH&&recognizer==current&&speechInFlight){
      if(cloudMascot!=null)cloudMascot.setSpeaking(false);
      long now=SystemClock.elapsedRealtime();
      speechWatchdog.speechEnded(now);
      speechTiming.voiceEnded(now);
      state.setText("PROCESANDO PALABRAS…");
     }
    }
    public void onError(int error){
     if(turn!=speechTurn)return;
     if(mode!=MODE_SPEECH||recognizer!=current||!speechInFlight)return;
     lastSpeechError=error;
     if(cloudMascot!=null)cloudMascot.setSpeaking(false);
     if(audioHealth!=null)audioHealth.setText("Error del reconocimiento de voz: código "+
      error+" · "+SpeechRetryController.explanation(error));
     speechInFlight=false;
     cancelSpeechWatchdog();
     keepUnconfirmedPartial();
     if(SpeechRetryController.isSilence(error)){
      // Silence is normal during long conversations; do not count it as a failure.
      state.setText("VOZ EN PAUSA · REANUDANDO");
      detail.setText("Android terminó la escucha por silencio. Se reanudará automáticamente; durante la pausa no hay captura.");
      scheduleSpeechRetry(speechRetries.silenceDelay());
     }else if(SpeechRetryController.isTemporary(error)){
      releaseSpeech();
      long delay=speechRetries.onTemporaryFailure();
      if(delay>=0){
       state.setText("RECONEXIÓN AUTOMÁTICA · SIN CAPTURA");
       detail.setText(SpeechRetryController.explanation(error)+" · próximo intento en "+((delay+999)/1000)+" s");
       scheduleSpeechRetry(delay);
      }else{
       state.setText("TRANSCRIPCIÓN PAUSADA");
       detail.setText("Android rechazó varios intentos. Tocá ESCUCHAR para reintentar cuando quieras.");
       stopAll(false);
      }
     }else{
      state.setText("TRANSCRIPCIÓN DETENIDA");
      detail.setText(SpeechRetryController.explanation(error)+". Podés iniciar una nueva sesión.");
      stopAll(false);
     }
    }
    public void onResults(Bundle data){
     if(turn!=speechTurn)return;
     if(mode!=MODE_SPEECH||recognizer!=current||!speechInFlight)return;
     speechInFlight=false;
     cancelSpeechWatchdog();
     speechTiming.finalResult(SystemClock.elapsedRealtime());
     String phrase=transcript.confirm(recognitionResults(data));
     if(!phrase.isEmpty()){
      speechFinalResults++;
      lastSpeechError=-1;
      lastTranscript=phrase;
      manualTranslationRequested=false;
      result.setText(transcript.display());
      recordEvent(phrase);
      if(translationResult!=null)
       translationResult.setText("Tocá TRADUCIR ÚLTIMA FRASE cuando lo necesites.");
      syncWideText();
       // Opt-in only; do not submit recognized speech automatically.
      speechRetries.reset();
      if(visual!=null){visual.setEnergy(.75f);visual.setDetected(true);}
     }else keepUnconfirmedPartial();
     if(cloudMascot!=null)cloudMascot.setSpeaking(false);
     if(phrase.isEmpty()){
      state.setText("SIN FRASE FINAL · REANUDANDO");
      scheduleSpeechRetry(speechRetries.silenceDelay());
     }else{
      state.setText("FRASE RECIBIDA · REANUDANDO");
      scheduleSpeechRetry(speechRetries.phraseDelay());
     }
    }
    public void onPartialResults(Bundle data){
     if(turn!=speechTurn)return;
     if(mode!=MODE_SPEECH||recognizer!=current||!speechInFlight)return;
     if(!transcript.revise(recognitionResults(data)))return;
     speechPartialResults++;
     manualTranslationRequested=false;
     if(cloudMascot!=null)cloudMascot.setSpeaking(true);
     long now=SystemClock.elapsedRealtime();
     speechWatchdog.partialResult(now);
     speechTiming.partial(now);
     result.setText(transcript.display());
     translationMessage("Texto provisional. Traducí únicamente cuando quieras.");
    }
    public void onEvent(int event,Bundle params){}
   });
 }
 private void releaseSpeech(){
  speechInFlight=false;
  cancelSpeechWatchdog();
  if(recognizer!=null){
   SpeechRecognizer old=recognizer;
   recognizer=null;
   old.destroy();
  }
 }
 private final SoundLiveWindow soundLiveWindow=new SoundLiveWindow();
 private Runnable soundDisplayTick;
 private SoundLiveWindow.Item personalDisplay;
 private long personalDisplayAt;

 private void updateLiveSoundDisplay(long now){
  if(mode!=MODE_SOUND||!soundRunning)return;
  if(soundReconnecting){
   if(soundStage!=null)soundStage.clearSignal();
   result.setText("RECONECTANDO EL MICRÓFONO…\nNo se están detectando sonidos durante la reconexión");
   return;
  }
  java.util.List<SoundLiveWindow.Item> recent=personalDisplay!=null&&now-personalDisplayAt<=1000L
   ?java.util.Collections.singletonList(personalDisplay):soundLiveWindow.snapshot(now,4);
  if(soundStage!=null)soundStage.detections(recent,stageAccepted,now);
  if(recent.isEmpty()){
   result.setText("Escuchando…\nSin sonidos identificados ahora");
   return;
  }
  StringBuilder lines=new StringBuilder();
  for(SoundLiveWindow.Item item:recent){
   if(lines.length()>0)lines.append("\n");
   lines.append(item.label).append(" · IA ").append(item.score).append("/100");
  }
  result.setText(lines.toString());
 }
 private void stopSoundDisplayTick(){
  if(soundDisplayTick!=null){main.removeCallbacks(soundDisplayTick);soundDisplayTick=null;}
  soundLiveWindow.clear();
  stageAccepted.clear();
  if(soundStage!=null)soundStage.clearSignal();
 }
 private void beginSoundDisplayTick(final int run){
  stopSoundDisplayTick();
  soundDisplayTick=new Runnable(){
   @Override public void run(){
    if(soundRunning&&mode==MODE_SOUND&&soundSession==run){
     long current=SystemClock.elapsedRealtime();
     updateLiveSoundDisplay(current);
     if(audioHealth!=null){
      long age=captureStats.callbackAge(current);
      audioHealth.setText(age<0?
       "IA: sin respuesta todavía · muestras "+captureStats.getSamples():
       "IA: "+captureStats.getResults()+" respuestas · última hace "+(age/1000)+
        " s · reconexiones "+captureStats.getRecoveries());
     }
     main.postDelayed(this,1000L);
    }
   }
  };
  main.postDelayed(soundDisplayTick,1000L);
 }
 private void chooseSoundInput(){
  android.content.SharedPreferences preferences=getSharedPreferences("aurora",0);
  int choice=preferences.getBoolean("sound_voice_input",false)?1:0;
  new android.app.AlertDialog.Builder(this).setTitle("Fuente del micrófono")
   .setSingleChoiceItems(new String[]{"Micrófono · 44,1 kHz","Reconocimiento de voz · 16 kHz"},choice,(dialog,index)->{
    dialog.dismiss();
    if(index==choice)return;
    preferences.edit().putBoolean("sound_voice_input",index==1).apply();
    if(soundRunning&&mode==MODE_SOUND&&!experimentalSpeaker)restartSoundSource();
   }).setNegativeButton("Cancelar",null).show();
 }
 private void toggleExperimentalSpeaker(){
  experimentalSpeaker=!experimentalSpeaker;
  if(soundStage!=null)soundStage.route(experimentalSpeaker);
  if(!soundRunning||mode!=MODE_SOUND)return;
  restartSoundSource();
 }
 private void restartSoundSource(){
  ++soundSession;
  if(soundFeedback!=null)soundFeedback.stop();
  AudioRecord previous=audioRecord;
  if(previous!=null){try{previous.stop();}catch(RuntimeException ignored){}}
  soundLiveWindow.clear();
  stageAccepted.clear();
  if(soundStage!=null)soundStage.clearSignal();
  startSounds(); // The same executor releases the old recorder and route before opening another.
 }
 private void startSounds(){
  OpeningAudio.stop();
  soundFeedback=new SoundEventFeedback(this);
  soundFeedback.vibrationObserver(captureStats::vibrationRequested);
  soundRunning=true;
  soundReconnecting=false;
  captureStats.begin(SystemClock.elapsedRealtime());
  final int run=++soundSession;
  final boolean useSpeaker=experimentalSpeaker;
   soundRouteReport="";
  foregroundSoundGate.reset();
  personalDisplay=null;
  beginSoundDisplayTick(run);
  state.setText("ABRIENDO MICRÓFONO");
  result.setText("Preparando modelo YAMNet…");
  detail.setText("La pantalla actualiza sonidos recientes aunque no generen alertas. No se graba audio.");
  work.execute(()->{
   int consecutiveFailures=0;
   while(soundRunning&&soundSession==run&&mode==MODE_SOUND){
    FastSoundCapture localCapture=null;
    AudioRecord localRecord=null;
    SoundRecordingRoute route=null;
    final PersonalSoundLive personal=new PersonalSoundLive(this);
    final java.util.concurrent.atomic.AtomicLong lastResult=new java.util.concurrent.atomic.AtomicLong(0L);
    final java.util.concurrent.atomic.AtomicReference<String> classifierError=new java.util.concurrent.atomic.AtomicReference<>();
    final java.util.concurrent.atomic.AtomicBoolean activeClassifier=new java.util.concurrent.atomic.AtomicBoolean(true);
    long started=SystemClock.elapsedRealtime();
    long recoveryDelay=0L;
    try{
     LiveSoundInference.Listener onFrame=(frame,inferenceMs)->{
       if(!activeClassifier.get()||!soundRunning||soundSession!=run)return;
       long callbackAt=SystemClock.elapsedRealtime();
       lastResult.set(callbackAt);
       captureStats.classified(callbackAt,inferenceMs);
       final java.util.Map<String,Float> current=SoundEvidence.liveScores(frame.scores);
       final PersonalSoundHit personalHit=personal.forWindow(frame.timestampMs,frame.embedding);
       final boolean transientEvidence=personal.hasTransient(frame.timestampMs);
       final long evidenceAt=frame.elapsedTime(callbackAt,SystemClock.uptimeMillis());
       captureStats.windowRecognized(callbackAt-evidenceAt);
       main.post(()->{
        if(!activeClassifier.get()||!soundRunning||soundSession!=run||mode!=MODE_SOUND)return;
        long now=SystemClock.elapsedRealtime();
        soundLiveWindow.observe(current,now);
        stageAccepted.entrySet().removeIf(e->now-e.getValue()>SoundLiveWindow.LIVE_MS);
        personalDisplay=null;
        if(personalHit!=null){
         LearnedSound hit=personalHit.getSound();
         personalDisplay=new SoundLiveWindow.Item(hit.getName(),personalHit.getScore(),0);
         personalDisplayAt=now;
         if(personalHit.getConfirmed())stageAccepted.put(hit.getName(),now);
         else stageAccepted.remove(hit.getName());
         if(personal.allowAlert(personalHit,evidenceAt)){
          RecentSoundEvents.add(this,hit.getName(),personalHit.getScore());
          showRecentSounds();
          captureStats.eventConfirmed(now);
          if(soundFeedback!=null)soundFeedback.onPersonal(hit.getName(),hit.getVibration(),hit.getFlash());
         }
        }
        int sensitivity=minConfidence<=22?0:minConfidence>=45?2:1;
        int maxConfirmed=0;
        for(java.util.Map.Entry<String,Float> event:current.entrySet()){
         String label=event.getKey();
         int score=Math.round(event.getValue()*100f);
         if(!foregroundSoundGate.accept(label,score,sensitivity,evidenceAt,transientEvidence))continue;
         stageAccepted.put(label,now);
         maxConfirmed=Math.max(maxConfirmed,score);
         recordSoundEvent(label,score);
        }
        updateLiveSoundDisplay(now);
        if(maxConfirmed>0&&visual!=null){
         visual.setEnergy(maxConfirmed/100f);
         visual.setDetected(true);
        }
       });
      };
     LiveSoundInference.ErrorListener onError=error->{
      if(activeClassifier.get())classifierError.compareAndSet(null,
        error==null||error.getMessage()==null?"Error del clasificador":error.getMessage());
     };
     if(!soundRunning||soundSession!=run)return;
     if(useSpeaker){
      route=SoundRecordingRoute.openMusicInput(this,SoundRecordingRoute.Source.VOICE_COMMUNICATION,true,16000);
     }else{
      route=PersonalSoundWindow.INSTANCE.openInput(this);
     }
     localRecord=route.recorder();
     audioRecord=localRecord;
     if(!soundRunning||soundSession!=run)return;
     localRecord.startRecording();
     if(localRecord.getRecordingState()!=AudioRecord.RECORDSTATE_RECORDING)
      throw new IllegalStateException("Android no habilitó el micrófono");
     soundReconnecting=false;
     main.post(()->{if(wideSpectrum!=null&&wideMode)wideSpectrum.setListening(stageMotionEnabled);});
     started=SystemClock.elapsedRealtime();
     main.post(()->{
      if(soundRunning&&soundSession==run&&mode==MODE_SOUND){
       state.setText("ESCUCHANDO EL ENTORNO");
       detail.setText("Sonidos en vivo. Los avisos sólo aparecen al confirmarse. No se guarda audio.");
      }
     });
     final java.util.concurrent.atomic.AtomicBoolean spectrumPending=new java.util.concurrent.atomic.AtomicBoolean();
     localCapture=new FastSoundCapture(this,localRecord.getSampleRate(),personal,onFrame,onError,(reading,readAt)->{
      if(!soundScreenVisible||legacySpectrum||!spectrumPending.compareAndSet(false,true))return;
      main.post(()->{
       spectrumPending.set(false);
       if(soundScreenVisible&&soundStage!=null&&soundRunning&&soundSession==run&&activeClassifier.get()){
        soundStage.showSpectrum(reading,()->{
         if(soundRunning&&soundSession==run)captureStats.spectrumPresented(SystemClock.elapsedRealtime(),readAt);
        });
       }
      });
     },(pcm,at)->{
      if(wideMode&&stageMotionEnabled&&(soundStage==null||legacySpectrum&&soundScreenVisible)){
       LiveAudioSpectrum.Reading spectrum=LiveAudioSpectrum.fromPcm(pcm);
       main.post(()->{
        if(!wideMode||!soundRunning||mode!=MODE_SOUND||soundSession!=run||(legacySpectrum&&!soundScreenVisible))return;
        if(wideSpectrum!=null)wideSpectrum.setSpectrum(spectrum);
        if(wideIntensity!=null){
         String intensity=spectrum.level>=.70f?"FUERTE":spectrum.level>=.27f?"MEDIA":"BAJA";
         wideIntensity.setText("INTENSIDAD RELATIVA · "+intensity+" · NO SON DECIBELES CALIBRADOS");
        }
       });
      }
     });
     int emptyReads=0;
     long lastRouteReport=0L;
     while(soundRunning&&soundSession==run&&mode==MODE_SOUND){
      if(classifierError.get()!=null)throw new IllegalStateException("El modelo perdió la conexión de audio");
      int frames=localCapture.read(localRecord);
      if(frames>0){
       long frameTime=SystemClock.elapsedRealtime();
       captureStats.captured(frames,frameTime,localCapture.getDroppedChunks());
       if(frameTime-lastRouteReport>=1500L&&soundSession==run){
        soundRouteReport=route.report();
        lastRouteReport=frameTime;
       }
       emptyReads=0;
      }else{
       if(++emptyReads>=12)throw new IllegalStateException("Micrófono sin muestras");
       SystemClock.sleep(120L);
      }
      long now=SystemClock.elapsedRealtime();
      long last=lastResult.get();
      if(SoundRecoveryPolicy.isStalled(last>0?last:started,now))
       throw new IllegalStateException("El modelo dejó de responder");
     }
    }catch(Exception error){
     if(!soundRunning||soundSession!=run||mode!=MODE_SOUND)break;
     android.util.Log.w("AURORA","Escucha interrumpida: recuperación de micrófono/modelo",error);
     captureStats.recovering(error.getClass().getSimpleName()+": "+error.getMessage());
     soundReconnecting=true;
     main.post(()->{
      if(wideSpectrum!=null)wideSpectrum.setListening(false);
      if(wideIntensity!=null)wideIntensity.setText("RECONECTANDO · SIN MEDICIÓN DE AUDIO");
     });
     if(SystemClock.elapsedRealtime()-started>30000L)consecutiveFailures=0;
     // An unavailable experimental route is actionable. Wait for the user to switch or retry.
     recoveryDelay=useSpeaker&&localRecord==null?-1:SoundRecoveryPolicy.delayAfterFailure(++consecutiveFailures);
     if(recoveryDelay<0){
      final String reason=error.getMessage()==null?"Error persistente":error.getMessage();
      captureStats.failed(error.getClass().getSimpleName()+": "+reason);
      main.post(()->{
       if(soundRunning&&soundSession==run&&mode==MODE_SOUND){
        stopAll(false);
        if(useSpeaker){
         experimentalSpeaker=false;
         if(soundStage!=null)soundStage.route(false);
        }
        state.setText("ESCUCHA DETENIDA · ERROR");
        result.setText("El detector no está escuchando");
        detail.setText(reason+". Revisá permisos y tocá ESCUCHAR para reiniciar.");
       }
      });
      break;
     }
     final int attempt=consecutiveFailures;
     main.post(()->{
      if(soundRunning&&soundSession==run&&mode==MODE_SOUND){
       soundLiveWindow.clear();
       stageAccepted.clear();
       if(soundStage!=null)soundStage.clearSignal();
       state.setText("RECONECTANDO EL DETECTOR");
       result.setText("Reconectando micrófono…");
       detail.setText("Interrupción detectada. Reintento "+attempt+" de 5.");
      }
     });
    }finally{
     activeClassifier.set(false);
     if(route!=null)route.close();
     if(localCapture!=null)localCapture.close();
     if(audioRecord==localRecord)audioRecord=null;
    }
    // The old AudioRecord must be released BEFORE waiting to reconnect.
    long retryAt=SystemClock.elapsedRealtime()+recoveryDelay;
    while(soundSession==run&&soundRunning&&SystemClock.elapsedRealtime()<retryAt)
     SystemClock.sleep(Math.min(100L,Math.max(1L,retryAt-SystemClock.elapsedRealtime())));
   }
  });
 }
 private void stopAll(boolean show){
  if(mode==MODE_SPEECH)keepUnconfirmedPartial();
  invalidateTranslation(); // Do not write late ML Kit results after closing the journal.
  cancelSpeechRetry();speechRetries.reset();
  soundSession++;
  if(soundFeedback!=null){soundFeedback.stop();soundFeedback=null;}
  mode=MODE_NONE;soundRunning=false;soundReconnecting=false;stopSoundDisplayTick();
  if(wideSpectrum!=null)wideSpectrum.setListening(false);
  if(wideIntensity!=null)wideIntensity.setText("MICRÓFONO DETENIDO");
  if(visual!=null){visual.setListening(false);visual.setDetected(false);visual.setEnergy(0f);}
  if(cloudMascot!=null)cloudMascot.setListening(false);
  finishHistory();
  releaseSpeech();
  AudioRecord record=audioRecord;if(record!=null){try{record.stop();}catch(Exception ignored){}}
  if(show){state.setText("MICRÓFONO APAGADO");detail.setText("Escucha detenida. Ninguna función está capturando audio.");}updateModeVisibility();
  updateStageStatus();
  updateConversationStage();
 }
 @Override protected void onStop(){
  soundScreenVisible=false;
  if(speechCheck!=null)speechCheck.close();
  if(soundStage!=null)getContentResolver().unregisterContentObserver(stageMotionSettings);
  stopAll(true);super.onStop();
 }
 @Override protected void onDestroy(){
  stopAll(false);
  work.shutdownNow();historyWorker.shutdown();super.onDestroy();
 }
}