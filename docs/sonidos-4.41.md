# Reconocimiento de sonidos en AURORA 4.41

## Captura e interpretación

- MediaPipe Tasks Audio 1.2.2 solicita `VOICE_RECOGNITION`, mono y PCM flotante a 16.000 Hz. Ese formato describe lo que Android entrega a la app. La frecuencia física del micrófono y el procesamiento del fabricante requieren una medición en el dispositivo.
- La inspección de `AudioData.load(AudioRecord)` en el bytecode mostró que lee con `READ_NON_BLOCKING` y conserva un búfer circular. El código anterior enviaba los 8.000 valores del búfer aunque la lectura tuviera menos muestras nuevas. Podía reenviar muestras o, si la lectura excedía el búfer, omitir el comienzo. 4.41 acumula lecturas bloqueantes en bloques completos de 8.000 muestras nuevas y calcula la marca temporal por número de muestras. La ruta de diagnóstico usa el mismo código de captura. El nivel RMS, el pico y las muestras al límite se calculan sobre el PCM recibido y se muestran en dBFS, sin calibración acústica.
- Este YAMNet recibe 15.600 valores en `[-1, 1]` a 16.000 Hz y devuelve 521 puntuaciones float por ventana. Las puntuaciones se comparan dentro del flujo y carecen de calibración probabilística. El modelo empaquetado conserva este SHA-256: `4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf`.
- 4.40 solicitaba hasta 40 resultados con mínimo 0,12 y leía la primera ventana y la primera salida de cada resultado. La revisión recibe todas las clases, procesa cada ventana, registra la traducción y los motivos de descarte en el laboratorio y confirma cada categoría con su propia evidencia. AURORA presenta a la vez voces y otros sonidos, con prioridad visual para eventos ambientales más específicos. Algunas coincidencias literales del traductor eran demasiado amplias: `Engine knocking`, `Tapping (guitar technique)`, `Water tap, faucet` y `Baby laughter` ahora se tratan explícitamente. La rama mantiene la semántica anterior para reproducir el comparador.
- En modo Equilibrado, el mínimo anterior era 30/100 para todas las categorías y el pase de una sola ventana generalmente exigía 88/100. Los sonidos breves específicos pasan a 25/100 y pueden confirmarse en una ventana a partir de 66/100; voz o conversación pasan a 42/100 y requieren evidencia repetida. Agua conserva 30/100 con evidencia repetida. Las sirenas conservan paso rápido con una regla diferenciada. El modo Precisa sigue exigiendo evidencia repetida para eventos ordinarios. Los umbrales son provisionales y la decisión depende también de confirmación y enfriamiento por familia.
- El grafo del clasificador MediaPipe consultado configura tamaño y frecuencia y no fija `num_overlapping_samples` (valor predeterminado 0). El laboratorio compara saltos de 975 ms y 480 ms sobre el mismo audio. La escucha de producción conserva el grafo nativo y una sola captura. La variante superpuesta procesó 280 ventanas frente a 168 con salto de 975 ms en esta prueba, y tuvo regresiones puntuales además de mejoras. Antes de activarla de forma general se necesita medir impacto sostenido en el teléfono.

## Comparación con archivos etiquetados

Se usó el YAMNet incluido en la APK, LiteRT con un hilo y las clases Java de interpretación reales. Fuente: [ESC-50](https://github.com/karolpiczak/ESC-50). Selección: primer archivo por categoría de cada fold 1 a 3 según [esc50.csv](https://github.com/karolpiczak/ESC-50/blob/master/meta/esc50.csv). Fold 1 sirvió para calibración inicial; folds 2 y 3 para la comparación siguiente. El script `scripts/sound_audit/replay.py` recibe el modelo y un TSV con columnas `path` y `expected`, con la etiqueta española exacta. Requiere JDK, NumPy, SciPy y `ai-edge-litert`. Usa remuestreo polifásico en el host; el analizador de WAV Android usa un remuestreo por integración. Las políticas fueron comparadas sobre las mismas puntuaciones. 

| Etiqueta esperada en 18 clips apartados | 4.40, 975 ms | 4.41, 975 ms | 4.41, 480 ms |
|---|---:|---:|---:|
| Bocina | 0/2 | 1/2 | 2/2 |
| Alarma de reloj | 0/2 | 0/2 | 0/2 |
| Llanto | 2/2 | 2/2 | 2/2 |
| Ladrido | 1/2 | 2/2 | 1/2 |
| Golpes en puerta | 0/2 | 1/2 | 2/2 |
| Rotura/impacto de vidrio | 0/2 | 0/2 | 0/2 |
| Agua (lluvia y vertido) | 4/4 | 4/4 | 4/4 |
| Sirena | 2/2 | 2/2 | 2/2 |
| **Total** | **9/18** | **12/18** | **13/18** |

- Calibración inicial, con otros 9 clips: 5/9, 7/9 y 7/9 respectivamente. En un ejemplo de llanto, YAMNet asignó mayor puntuación a voz y risa. En un ejemplo de rotura obtuvo sobre todo `Breaking`, `Engine starting` y `Crack`. Los dos fallos de vidrio se mantuvieron con ambas variantes. Tampoco se evaluaron con WAV timbres, teléfonos ni voces aisladas.
- A las demás etiquetas no se les asignó verdad de referencia: aparecieron en 10, 7 y 8 de esos 18 WAV, respectivamente, y podrían ser sonidos secundarios reales. Un clip sintético de silencio de cinco segundos produjo cero eventos en las tres variantes. La concurrencia de voz y timbre se verificó en una prueba JVM con puntuaciones sintéticas. Hace falta un conjunto anotado con coincidencias y negativos duros para obtener precisión, falsas alarmas, y una matriz de confusión interpretable por categoría.
- Entre los aciertos de cada variante, el evento apareció a una mediana de 1.950, 1.950 y 1.455 ms desde el inicio del archivo, respectivamente. Los conjuntos de aciertos difieren y la posición de inicio de cada sonido no está anotada. La inferencia en el host tuvo mediana de 1,08 ms en 448 ventanas; esto excluye micrófono y teléfono. APK y código no se validaron físicamente. Quedan por medir latencia física, clipping, continuidad, memoria y batería en el S9+ Android 10.
- El laboratorio reproduce la lógica anterior y actual sobre las mismas ventanas para aislar la interpretación. La comparación de archivos no reconstruye la antigua discontinuidad del micrófono y no representa tasas de acierto en campo.

## Especialización y aprendizaje local

| Opción | Resultado de la evaluación |
|---|---|
| [Transferencia con YAMNet](https://www.tensorflow.org/tutorials/audio/transfer_learning_audio) | Es el siguiente candidato para las categorías prioritarias. Los ejemplos de transferencia usan embeddings. El artefacto actual sólo entrega puntuaciones; haría falta exportar el modelo con embeddings y calibrar una cabeza multietiqueta con clips independientes, negativos y mezclas. |
| [EfficientAT](https://github.com/fschmid56/EfficientAT) | Ofrece variantes ligeras y entrenadas en AudioSet. Compararlo con el mismo conjunto, medición ARM64, licencias y conversión antes de incluirlo. No se ejecutó ni se incorporó en 4.41. |
| Características de espectro | El prototipo utiliza un vector normalizado de media y variación de 32 bandas sobre bloques seleccionados por el usuario. Pide al menos 3 ejemplos, descarta muestras muy bajas o saturadas y exige coincidencia con dos ejemplos y margen frente a otros perfiles. |
| Combinación de modelos | Compartir los mismos bloques PCM, tiempo y un extractor evita capturas simultáneas. Una cabeza secundaria podría evaluarse sólo al detectar un candidato. El prototipo actual funciona en el laboratorio, sin activar notificaciones automáticas. |

El usuario controla la captura en el laboratorio. Cada acción de aprendizaje abre una ventana breve, descarta audio original y guarda sólo vectores en preferencias privadas excluidas del respaldo. Los perfiles se renombran, se prueban con muestras nuevas y se eliminan. El laboratorio usa YAMNet sin servidor y se detiene al salir.

Fuentes técnicas: [MediaPipe Audio Classifier](https://ai.google.dev/edge/mediapipe/solutions/audio/audio_classifier/android), [grafo de MediaPipe](https://github.com/google-ai-edge/mediapipe/blob/v0.10.22/mediapipe/tasks/cc/audio/audio_classifier/audio_classifier_graph.cc) y [documentación de YAMNet](https://www.tensorflow.org/hub/tutorials/yamnet).
