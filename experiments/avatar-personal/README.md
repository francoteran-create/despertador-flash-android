# Avatar personal · prueba offline

![Foto de referencia y tres resultados reales](evidence/comparativa.webp)

Se procesó el mismo recorte de 384 × 384 del retrato de Eileen Collins, publicado por NASA y tomado de la copia que scikit-image identifica como de dominio público. Los dos modelos Magenta recibieron el mismo patrón neón, dibujado por el script. [Procedencia y licencia de la foto](https://github.com/scikit-image/scikit-image/blob/v0.25.2/skimage/data/_fetchers.py) · [Archivo de referencia](https://raw.githubusercontent.com/scikit-image/scikit-image/v0.25.2/skimage/data/astronaut.png) · [Publicación de NASA](https://flic.kr/p/r9qvLn)

| Método | Pesos (bytes) | Primera vista (ms) | P50 de 9 vistas (ms) | RSS pico (MiB) | WebP (bytes) |
| --- | ---: | ---: | ---: | ---: | ---: |
| MediaPipe Selfie Segmenter + composición | 249.537 | 146,00 | 68,83 | 54,1 | 27.960 |
| Magenta INT8 | 3.113.236 | 508,56 | 77,45 | 289,3 | 54.086 |
| Magenta FP16 | 5.130.436 | 246,04 | 95,99 | 307,8 | 49.544 |

La prueba usó CPU AMD EPYC 9V74, x86-64, LiteRT 2.4.1 con XNNPACK y dos hilos. Se ejecutó cada método en un proceso propio. La primera vista incluye inicialización y, para Magenta, cálculo de estilo. Las vistas posteriores reutilizan el estilo. El tiempo excluye escribir WebP. RSS incluye el intérprete y Python. Los tiempos y la memoria del Galaxy S9+ quedan pendientes. [Mediciones crudas](evidence/metrics.json)

MediaPipe conserva mejor la cara, el traje y el casco. Se ve un pequeño resto de fondo junto al hombro y en bordes del casco. La composición logra un contorno neón, con una apariencia cercana a la fotografía. Magenta aporta una textura más ilustrada y colores más marcados, pero degrada los detalles del rostro y deja el fondo de la foto. INT8 retuvo el estilo visual de FP16 con menos peso. A partir de este retrato, MediaPipe es el candidato para una siguiente prueba de parecido y Magenta INT8 es una referencia para estilización. Validar con más luces, tonos de piel, peinados y accesorios antes de elegir. [Recorte](evidence/mediapipe.webp) · [INT8](evidence/int8.webp) · [FP16](evidence/fp16.webp)

El experimento no usa servicios pagos. Los repositorios de código de MediaPipe y Magenta publican Apache 2.0. Para redistribuir en una APK falta confirmar licencia y avisos de cada archivo de pesos publicado, en particular los cuatro derivados cuantizados de Magenta. Se conservan origen y huella verificable. La rama publica el código de prueba y los resultados, y deja los pesos fuera de Git y de AURORA. [Licencia de código MediaPipe](https://github.com/google-ai-edge/mediapipe/blob/master/LICENSE) · [Licencia de código Magenta](https://github.com/magenta/magenta/blob/main/LICENSE) · [Ejemplo de transferencia de estilo](https://www.tensorflow.org/lite/examples/style_transfer/overview)

El prototipo deja abierta una animación ligera de respiración mediante capas y parpadeo mediante malla facial. No se evaluaron animaciones en esta comparación. El siguiente ensayo puede contrastar la estética del recorte con una capa ilustrada de geometría facial sin exigir otro modelo generativo dentro de la APK.

## Reproducción local

Con Python 3.12 y los archivos de `sources.tsv` guardados con los nombres de la primera columna. Verificar sus hashes antes de ejecutar. Una vez descargados, la comparación funciona offline.

```bash
python -m pip install 'ai-edge-litert==2.4.1' 'Pillow==13.0.0' 'numpy==2.1.3'
python compare.py astronaut.png ./models ./resultado --trials 9 --threads 2
```
