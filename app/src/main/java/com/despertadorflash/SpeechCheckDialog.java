package com.despertadorflash;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.SpeechRecognizer;
import android.widget.Button;

/** Explicit one-shot test. Owns the mic only after the conversation releases it. */
final class SpeechCheckDialog {
    private final Activity activity;
    private final Intent request;
    private final Runnable stopConversation;
    private final AlertDialog dialog;
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer active;
    private boolean closed;
    private final Runnable timeout = () -> finish("El servicio de voz no respondió a tiempo.");

    SpeechCheckDialog(Activity activity, Intent request, Runnable stopConversation, Runnable dismissed) {
        this.activity = activity;
        this.request = request;
        this.stopConversation = stopConversation;
        dialog = new AlertDialog.Builder(activity)
            .setTitle("Probar voz en español")
            .setMessage("Al empezar se cierra y guarda la conversación activa. Después, una persona puede leer la frase en voz alta. BIM BAM no guarda la prueba. El servicio de voz de Android puede usar Internet.")
            .setPositiveButton("Empezar", null)
            .setNegativeButton("Cerrar", null)
            .create();
        dialog.setOnDismissListener(ignored -> {
            closed = true;
            release();
            dismissed.run();
        });
    }

    void show() {
        dialog.show();
        Button start = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        start.setOnClickListener(v -> {
            if (active == null) startTrial();
            else finish("Prueba cancelada.");
        });
    }

    private void startTrial() {
        if (closed || !dialog.isShowing()) return;
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            finish("Autorizá el micrófono desde Transcripción y volvé a probar.");
            return;
        }
        if (!SpeechRecognizer.isRecognitionAvailable(activity)) {
            finish("No hay un servicio de voz disponible.");
            return;
        }
        stopConversation.run();
        dialog.setMessage("Preparando el micrófono… Esperá la indicación para leer.");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("Detener");
        try {
            boolean local = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(activity);
            SpeechRecognizer current = local ? SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
                : SpeechRecognizer.createSpeechRecognizer(activity);
            active = current;
            current.setRecognitionListener(new RecognitionListener() {
                private boolean valid() {
                    return active == current && !closed && dialog.isShowing();
                }
                @Override public void onReadyForSpeech(Bundle params) {
                    if (valid()) dialog.setMessage("Leé en voz alta\n\n«" + SpanishSpeechCheck.PROMPT + "»");
                }
                @Override public void onEndOfSpeech() {
                    if (valid()) dialog.setMessage("Comparando la frase…");
                }
                @Override public void onResults(Bundle data) {
                    if (!valid()) return;
                    String heard = LiveTranscript.firstUsable(data == null ? null :
                        data.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION));
                    finish("Frase de prueba\n«" + SpanishSpeechCheck.PROMPT + "»\n\n" + SpanishSpeechCheck.report(heard));
                }
                @Override public void onError(int code) {
                    if (valid()) finish(SpeechRetryController.explanation(code) + ". Volvé a probar.");
                }
                @Override public void onBeginningOfSpeech() {}
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onPartialResults(Bundle partial) {}
                @Override public void onEvent(int event, Bundle params) {}
            });
            main.postDelayed(timeout, 18000L);
            current.startListening(request);
        } catch (RuntimeException error) {
            finish("No se pudo abrir el servicio de voz. Revisá el permiso y el idioma.");
        }
    }

    private void finish(String message) {
        release();
        if (closed || !dialog.isShowing()) return;
        dialog.setMessage(message);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setText("Repetir");
    }

    private void release() {
        main.removeCallbacks(timeout);
        SpeechRecognizer old = active;
        active = null;
        if (old != null) old.destroy();
    }

    void close() {
        closed = true;
        release();
        dialog.dismiss();
    }
}
