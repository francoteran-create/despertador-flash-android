# Hearing Engine 4.46 · Evidencia verificable

Base de aplicación: `82eba6ab600d6297bacadb555bc8036d4a2a07eb`. Experimentos del 1 de diciembre de 2026. La APK conserva YAMNet, su captura y sus reglas de avisos. El candidato especializado se mantiene fuera de producción.

## Grabaciones y ejecución

FSD50K documenta CC BY 4.0 para la colección y una licencia independiente por grabación. La copia montada en Kaggle se filtró con el metadato por clip. Se aceptaron CC0 y CC BY 3.0/4.0 y se excluyeron NC y Sampling+. Se conserva la atribución y el SHA-256, sin incluir audios en el ZIP del modelo. Golpe de puerta exige anotación de golpe y referencia a puerta. Llanto infantil exige anotación de llanto y referencia a bebé. Las etiquetas son débiles a nivel de clip. [FSD50K y licencias](https://zenodo.org/records/4060432) · [Copia de audio](https://www.kaggle.com/datasets/alekseysavinov/fsd50k) · [Metadatos](https://www.kaggle.com/datasets/alekseysavinov/fsd50k-metadata)

El selector descarta autores de evaluación en desarrollo, separa autores de entrenamiento y validación, comprueba soporte por clase y conserva negativos difíciles de voz, tráfico, motor, lluvia, tos e impactos. Las variantes por partición tienen ganancia −12/−24 dB y mezclas de dos sonidos con ruido a 0/5/10 dB SNR. La atenuación prueba nivel digital. Las distancias físicas, la reverberación de salas y el procesamiento del micrófono requieren un ensayo aparte. La versión privada 1 de Kaggle se envió en CPU, sin Internet y con el extractor YAMNet oficial montado. Generar el Notebook con `python3 scripts/sound_train/kaggle_notebook.py hearing.ipynb --fsd50k`. [Entrenamiento privado](https://www.kaggle.com/code/francoteran/aurora-hearing-engine?scriptVersionId=1) · [Extractor](https://www.kaggle.com/models/google/yamnet/tensorFlow2/yamnet/1)

## Comparación local exploratoria

Una época con el extractor oficial y un subconjunto descargado de FSD50K produjo 57 clips derivados para entrenamiento, 60 para validación y 133 para prueba. En prueba hubo 41 grabaciones objetivo y 10 negativos originales, más 41 atenuaciones y 41 mezclas. Los derivados de una misma grabación son observaciones dependientes. Se ajustaron ambos modelos sólo en validación. El candidato exportado pesó 134.012 bytes, con SHA-256 `a87d286d438f401d9646439c2906729ca78af291ca2bd2a47d38df8fd4a32f06`.

| Clase | YAMNet calibrado, precisión / sensibilidad | Cabeza especializada, precisión / sensibilidad |
|---|---:|---:|
| Alarma | 72,2 % / 53,4 % | 65,2 % / 100 % |
| Timbre | 63,6 % / 26,9 % | 20,6 % / 100 % |
| Golpe de puerta | 78,9 % / 48,4 % | 65,7 % / 74,2 % |
| Bocina | 72,7 % / 66,7 % | 31,9 % / 95,8 % |
| Ladrido | 70,8 % / 54,8 % | 64,0 % / 51,6 % |
| Llanto | 100 % / 69,0 % | 100 % / 69,0 % |

| Configuración | F1 macro | Todas las etiquetas presentes en clips multiclase | Propuestas o avisos objetivo en 83,86 s negativos |
|---|---:|---:|---:|
| YAMNet calibrado por clip | 0,620 | 17/69 | 4 propuestas |
| Cabeza calibrada por F1 | 0,616 | 52/69 | 29 propuestas |
| Cabeza con umbrales F0,5 | 0,580 | 29/69 | 12 propuestas |
| Modelo empaquetado y reglas Java actuales reproducidas en host | — | 1/69 | 0 avisos objetivo |

Con F1, la sensibilidad macro de la cabeza a −12 dB fue 91,1 % frente a 58,3 % de YAMNet calibrado. A −24 dB fue 76,7 % frente a 46,6 %. El costo de ese aumento en este subconjunto fue una caída de precisión, particularmente en timbre y bocina. La normalización de 83,86 segundos equivale a 1.245 propuestas/h para la cabeza F1, 515 para F0,5 y 172 para YAMNet calibrado. Son propuestas por etiqueta y clip, con un denominador muy pequeño y anotaciones incompletas. La repetición Java cuenta como máximo un aviso por etiqueta y clip. Ninguna de estas cifras mide falsos avisos por hora de escucha continua.

La invocación de la cabeza tuvo una mediana de 0,0030 ms y P95 de 0,0033 ms en 3.585 llamadas en el host, excluyendo embeddings y captura. El replay del modelo empaquetado dio una mediana de 1,10 ms por ventana sobre los dos saltos del replay. No hay medición comparable del candidato completo en dispositivo. Reproducir el motor actual con `scripts/sound_audit/compare_hearing.py` y el manifiesto de prueba.

## Próximos experimentos para resolver los falsos avisos

- Añadir grabaciones continuas con inicio y fin de cada evento, negativas confirmadas y ambientes reales. Evaluar sensibilidad al mismo presupuesto de falsos avisos por hora y tiempo desde el inicio hasta el aviso. Usar etiquetas simultáneas y medir por evento, además del F1 por clip. [Protocolo de detección polifónica DCASE](https://dcase.community/challenge2021/task-sound-event-detection-and-separation-in-domestic-environments)
- Comparar agregación temporal para etiquetas débiles y una verificación secundaria activada por candidatos, sobre la misma captura PCM. Medir EfficientAT compacto con el mismo conjunto antes de evaluar conversión LiteRT y la licencia exacta de sus pesos. [EfficientAT](https://github.com/fschmid56/EfficientAT)
- En Galaxy S9+ Android 10 ARM64, comparar ambos motores offline con la misma calibración del altavoz, orden alternado, distancias y niveles medidos, ambientes, mezcla de eventos, pantalla apagada y temperatura de partida comparable. Registrar latencia extremo a extremo (mediana y P95) y consumo durante escucha sostenida mediante contadores disponibles o medidor externo. Usar Perfetto para CPU, memoria y planificación. También validar el respaldo ante fallo del candidato. [Trazado en Android](https://developer.android.com/topic/performance/tracing) · [Contadores de batería Perfetto](https://perfetto.dev/docs/data-sources/battery-counters)

Las mejoras del aprendizaje personalizado verificadas por pruebas sintéticas son de coherencia de ejemplos. La mejora acústica en usuarios reales sigue pendiente de medición.
