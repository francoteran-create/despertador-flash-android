# BIM BAM 4.61 · Validación ampliada de voz

La APK ARM64 de 4.61 sigue siendo la publicada para el commit `d4419ee`. Este ensayo mide los candidatos locales con transcripciones de referencia. [APK y MASTER PDF](https://github.com/francoteran-create/despertador-flash-android/actions/runs/48118895817/artifacts/16192124931)

## Muestra y condiciones

Ocho clips españoles de dos personas, con 131 palabras de referencia por condición. JFSpeech aporta cuatro clips de Joyfull, identificada como narradora por la fuente. CSS10 aporta cuatro clips atribuidos a Tux. Las frecuencias fundamentales estimadas por autocorrelación fueron 191–216 Hz y 127–135 Hz, respectivamente. [Fuente y referencias JFSpeech](https://github.com/ryuclc/JFSpeech/tree/e79cb481165a446cf9b73ecbda3b2072be160902) · [Fuente CSS10](https://github.com/kyubyong/css10) · [Datos CSS10 y licencia CC0](https://www.kaggle.com/datasets/bryanpark/spanish-single-speaker-speech-dataset)

Se repitieron los mismos clips en limpio, atenuados digitalmente 18 dB y con ruido blanco a 8 dB SNR. Se agregó una secuencia de cuatro turnos alternados, con 350 ms de separación y 64 palabras de referencia. La atenuación prueba nivel de señal. La distancia, la acústica de una sala y una voz producida con poco esfuerzo requieren pruebas físicas.

## Resultados de referencia

El WER suma sustituciones, omisiones e inserciones, divididas por las palabras de referencia. Las omisiones se indican como D. Se decodificó con sherpa-onnx 2.0.3, con dos hilos y CPU AMD EPYC 9V74 x86-64. [Resultados por clip](mediciones/bim-bam-4.61-voz.json)

| Grupo y condición | Kroko Zipformer WER · D | Whisper Tiny INT8 WER · D |
| --- | ---: | ---: |
| JFSpeech, limpia | 8,3 % · 0 | 19,4 % · 2 |
| JFSpeech, atenuada 18 dB | 8,3 % · 0 | 19,4 % · 2 |
| JFSpeech, ruido a 8 dB SNR | 9,7 % · 0 | 58,3 % · 2 |
| CSS10, limpia | 3,4 % · 0 | 30,5 % · 0 |
| CSS10, atenuada 18 dB | 3,4 % · 0 | 32,2 % · 0 |
| CSS10, ruido a 8 dB SNR | 3,4 % · 0 | 45,8 % · 1 |
| Cuatro turnos alternados | 3,1 % · 0 | 20,3 % · 1 |

En la narradora, reducir amplitud mantuvo el WER en cada candidato y el ruido aumentó los errores. El resultado corresponde a esa voz y esos textos. Los acentos, el contenido y la calidad de la grabación son distintos entre los dos grupos. Se desconoce la intersección de estas muestras con los datos de entrenamiento de los modelos.

El primer parcial de Kroko se observó después de alimentar bloques de audio al reconocedor. Whisper Tiny se evaluó en modo por segmentos, donde solo entrega el resultado final. El tiempo de CPU y la memoria máxima del proceso se registran junto a cada salida. El reloj de inferencia del host, el audio de entrada hasta el primer parcial y la latencia perceptible del micrófono son mediciones diferentes.

## Tamaño y primer parcial

Kroko tiene 155.832.407 bytes de pesos y usó 306.320 KiB de RSS pico en este ensayo. Whisper Tiny INT8 tiene 102.793.173 bytes y usó 427.928 KiB. El primer parcial de Kroko llegó tras 1.500 ms de señal alimentada en 24 de los 25 casos. Un caso requirió 2.800 ms. El tiempo de alimentación en bloques incluye el contexto que necesita el modelo. [Resultados por clip](mediciones/bim-bam-4.61-voz.json)

La inspección del archivo Kroko encontró 344 operadores MatMulInteger en el codificador. La cuantización dinámica adicional de matrices con ONNX Runtime 1.23.2 conservó las cuentas de aciertos y errores y aumentó los pesos a 155.940.227 bytes. Los candidatos siguen fuera de la aplicación. La comparación contra SpeechRecognizer y la licencia de distribución de la variante Kroko requieren validación adicional. [Script de cuantización](../scripts/benchmarks/quantize_kroko.py)

## Dispositivo y conservación

El motor Android sigue activo en la APK. El entorno de pruebas carece de un Galaxy S9+ conectado y no estuvo disponible el proveedor de voz de Android 10. Quedan pendientes la comparación de precisión y latencia con ese proveedor, la batería y la memoria PSS en el teléfono. La matriz física debe alternar interlocutores y probar voz suave, auriculares y micrófono integrado, a 0,5, 1 y 3 m con ruido ambiental controlado. [Diagnóstico y alcance de 4.61](master-experiencia-4.61.md)

Esta ampliación enlaza el APK y el MASTER de la entrega verificada. Los audios de investigación y los pesos quedan fuera de Git y de la distribución. El APK público de 4.61 excluye el MP3 privado de apertura.

## Reproducción

Descargar los modelos del piloto anterior y los ocho WAV especificados en el TSV. Guardar los clips de JFSpeech en `jfspeech/` y los de CSS10 en `bryan/19demarzo/`, junto a una copia local del TSV. Ejecutar los dos comandos con NumPy, ffmpeg y sherpa-onnx 2.0.3 disponibles. [Clips y textos normalizados](mediciones/bim-bam-4.61-voz-referencias.tsv) · [Descarga de modelos](sherpa-host-4.61.md)

```bash
python scripts/benchmarks/sherpa_spanish_labeled.py kroko MODELOS casos.tsv
python scripts/benchmarks/sherpa_spanish_labeled.py whisper MODELOS casos.tsv
```
