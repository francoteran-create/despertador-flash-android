# Comparación de transcripción local en español

El proveedor SpeechRecognizer de Android entrega parciales y resultados por turnos. Su ganancia, detección de voz y entrada efectiva dependen del dispositivo y proveedor. La aptitud offline debe verificarse para el idioma instalado. El ensayo host no puede ejecutar ese proveedor de Android.

Se ejecutó sherpa-onnx 2.0.3 con dos hilos en CPU AMD EPYC 9V74 x86-64. Se usaron tres grabaciones en español de los paquetes de prueba oficiales, sin publicar el audio. Variaciones de amplitud y ruido se aplicaron digitalmente. Son pruebas de robustez, con F0 estimada entre 128 y 171 Hz y sin etiquetas de género ni distancias físicas. Se decodificaron las condiciones en serie. RSS refleja el proceso completo, no PSS de Android. No se midió energía. [Grabación de Kroko y pesos](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-es-kroko-2025-08-06.tar.bz2) · [Muestra de identificación de idioma](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/spoken-language-identification-test-wavs.tar.bz2) · [Muestra Google multi_es.flac](https://storage.googleapis.com/cloud-samples-data/speech/multi_es.flac)

| Alternativa | Peso ONNX | Primer parcial | RSS pico del host | Inicialización |
| --- | ---: | --- | ---: | ---: |
| Kroko Zipformer streaming ES | 155.832.407 B | 1.500 ms de señal en las diez condiciones | 304.340 KiB | 6.156 ms |
| Whisper Tiny multilingüe INT8 | 102.793.173 B | No aplica en el modo por segmentos evaluado | 335.240 KiB | 741 ms |

Kroko conservó el proverbio en limpio y sustituyó palabras al atenuar o añadir ruido. En la secuencia de tres clips omitió las ocho palabras del segundo al compararlo con su salida limpia y recuperó dos del tercero. Whisper omitió el segundo y tercero en la secuencia, y tuvo más sustituciones en el primero bajo ruido. Las anotaciones exactas de referencia independientes y una muestra mayor son necesarias para afirmar WER. [Salidas y tiempos](sherpa-host-4.61.json)

Para repetir, extraer los tres paquetes de GitHub en un directorio local y guardar ahí la muestra Google con el nombre multi_es.flac. Ejecutar `python scripts/benchmarks/sherpa_spanish.py kroko DIRECTORIO` y repetir con `whisper`. Se requiere ffmpeg, NumPy y sherpa-onnx 2.0.3. La licencia del motor no determina la de los pesos. El paquete Kroko remite a Banafo y su permiso de redistribución comercial quedó pendiente. El experimento dejó los pesos y las grabaciones fuera de Git y de la APK. [Paquete Whisper Tiny](https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-tiny.tar.bz2) · [Licencia Whisper](https://github.com/openai/whisper/blob/main/LICENSE) · [Fuente Kroko](https://huggingface.co/Banafo/Kroko-ASR)

Vosk pequeño en español figura como candidato posterior de 39 MB bajo Apache 2.0 según su catálogo. El host no permitió bajar el archivo, por lo que quedó sin ejecutar. [Catálogo oficial Vosk](https://github.com/alphacep/vosk-space/blob/master/models.md)
