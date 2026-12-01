# AURORA 4.44 · Sign Intelligence 2.0

## Alcance

AURORA incluye un paquete ASL experimental de tres señas aisladas. Las etiquetas ASL `hello`, `no` y `yes` se muestran como «Hola», «No» y «Sí» en castellano. La cuarta salida del modelo corresponde al rechazo. La construcción de un mensaje agrega etiquetas confirmadas y permite corregirlas o deshacerlas. Una entrada personal puede insertar un mensaje completo asociado voluntariamente con una seña. El deletreo automático y la traducción de frases quedan pendientes.

El paquete ASL es un módulo de recursos distinto del detector. El mismo código abre el modo personal sin ese módulo cuando se compila con `-PsignLanguageAssets=false`. La entrega completa incorpora ambos modos y funciona sin descargar recursos en el teléfono. El instalador descargable de paquetes y los demás idiomas quedan pendientes.

## Datos, licencias y consentimiento

| Artefacto | Fuente, permisos, consentimiento | Uso realizado |
|---|---|---|
| PopSign ASL v1.0 | Georgia Tech y DPAN publican los datos bajo CC BY 4.0. La ficha y el suplemento documentan el consentimiento para participar, las imágenes identificables y la publicación. CC BY permite adaptación y reutilización comercial con atribución. Los derechos de privacidad y de imagen siguen siendo independientes. [Ficha oficial](https://signdata.cc.gatech.edu/view/datasets/popsign_v1_0/) · [Suplemento NeurIPS](https://proceedings.neurips.cc/paper_files/paper/2023/file/00dada608b8db212ea7d9d92b24c68de-Supplemental-Datasets_and_Benchmarks.pdf) · [Licencia](https://creativecommons.org/licenses/by/4.0/) | Se usaron rangos de los archivos oficiales para cuatro señas y una prueba externa al vocabulario. Se extrajeron coordenadas en host y se entrenaron pesos propios. La APK distribuye sólo los pesos derivados y la atribución bajo CC BY 4.0. |
| Google Isolated Signs | Las reglas permiten uso comercial y aplican CC BY 4.0 a los datos. La ficha anuncia 250 signos y coordenadas Holistic 0.9.0.1 de 21 firmantes. El uso de las coordenadas para identificar personas está fuera del alcance autorizado. [Reglas](https://www.kaggle.com/competitions/asl-signs/rules) · [Datos](https://www.kaggle.com/competitions/asl-signs/data) | La descarga de archivos por API respondió 401. Kaggle requiere acceso con cuenta y aceptación de reglas. Se preparó un cargador Parquet con selección de puntos de manos y hombros y división por participante. Queda pendiente ejecutarlo sobre el conjunto autorizado. |
| Google Fingerspelling | La ficha publica coordenadas MediaPipe y texto bajo CC BY 4.0, con límites al uso de datos de identidad. Contiene secuencias y texto alineado a nivel de clip. Hace falta evaluar los límites imperfectos de los clips y la variación por persona. [Datos](https://www.kaggle.com/competitions/asl-fingerspelling/data) · [Ficha](https://www.kaggle.com/competitions/asl-fingerspelling/overview) | La API también respondió 401. Se revisaron las propuestas de [primer puesto](https://github.com/ChristofHenkel/kaggle-asl-fingerspelling-1st-place-solution) y [quinto puesto](https://github.com/affjljoo3581/Google-American-Sign-Language-Fingerspelling-Recognition). Un repositorio de entrenamiento no reemplaza la comprobación de permisos de un archivo de pesos concreto ni su validación con la cámara de AURORA. El deletreo automático queda pendiente. |
| Holistic, CameraX y LiteRT | El código de MediaPipe, CameraX y LiteRT se distribuye con licencia Apache 2.0. La ficha del archivo Holistic exacto declara Apache 2.0 y enlaza fichas de sus componentes. Los detalles públicos de los datos de ese detector siguen siendo parciales. [Pesos Holistic](https://huggingface.co/litert-community/MediaPipe-HolisticLandmarker/tree/4f2fac960e1bbb53343073a56ff524a1cfcc177e) · [LiteRT](https://github.com/google-ai-edge/LiteRT) · [CameraX](https://developer.android.com/jetpack/androidx/releases/camera) | CameraX captura y Holistic conserva las funciones de ambas manos, postura y expresiones del modo personal. LiteRT Android 1.4.1 ejecuta la cabeza ASL de AURORA con un hilo y sin Select TF Ops. El modelo de producción opera sobre manos y referencia de hombros. |

## Entrenamiento y resultados

Se procesaron clips reales PopSign con MediaPipe Holistic 1.2.2 y FFmpeg. Se extrajeron hasta 36 fotogramas por clip a 9 FPS, se normalizaron muñecas respecto a los hombros y dedos respecto a la propia mano y se remuestreó a 20 pasos. Se excluyeron clips sin el mínimo de puntos visibles del pipeline. Los rangos parciales fueron de hasta 176 MiB por signo en entrenamiento y 100 MiB por signo en validación y prueba. Son muestras pequeñas del archivo oficial y su orden de almacenamiento influye en la selección. Los clips completos se leyeron de los TAR y se procesaron temporalmente. No se distribuyen sus medios, coordenadas ni identificadores.

| División original | Participantes | Clips | Hola / No / otra / Sí |
|---|---:|---:|---:|
| Entrenamiento | 27 | 96 | 20 / 24 / 24 / 28 |
| Validación | 8 | 43 | 12 / 10 / 4 / 17 |
| Prueba | 8 | 82 | 19 / 23 / 14 / 26 |

Se comprobó que los conjuntos de participantes eran disjuntos. `after` representó la cuarta clase. Se usó validación para elegir arquitectura y umbrales. La selección priorizó evitar sustituciones y el tamaño rompió el empate entre las dos precisiones de pesos. El script conserva la matriz de confusión con rechazos explícitos. [Resultados completos](senas-4.44-metricas.json)

| Modelo FP16 | Peso | Aciertos, emisiones incorrectas y rechazos de objetivo en 82 clips de prueba | LiteRT, mediana host |
|---|---:|---:|---:|
| TCN | 29.776 B | 59, 6, 5 | 0,006 ms |
| GRU | 79.372 B | 52, 4, 13 | 0,015 ms |
| LSTM | 73.340 B | 50, 9, 10 | 0,013 ms |

Las emisiones incorrectas incluyen señas objetivo sustituidas y salidas indebidas de la clase de rechazo. El GRU obtuvo 32 aciertos y 2 emisiones incorrectas en validación. La TCN obtuvo 34 y 3. En el conjunto de prueba, cuantizar los pesos GRU a FP16 conservó todas las decisiones observadas y redujo el peso de 94.660 a 79.372 bytes. SHA-256 del peso distribuido: `d88eae1b68eb68275286382a65e0df84db1682e536f4dd87c9b3bd65d7ee8265`.

| Seña | Aciertos / clips de esa seña | Precisión entre las emisiones de la etiqueta | Rechazos |
|---|---:|---:|---:|
| Hola | 14/19 | 14/16 | 5 |
| No | 18/23 | 18/19 | 3 |
| Sí | 20/26 | 20/21 | 5 |

Rechazó 13 de 14 clips de `after` y 10 de 10 clips de `thankyou`, que no se usó para entrenar ni calibrar. Esta última muestra corresponde a siete participantes de prueba. Los resultados son del clasificador sobre clips recortados. La cámara en vivo agrega localización, segmentación temporal, confirmación y liberación de señas. Queda por medir su efecto, además de falsos positivos con transiciones, luz, distancias, fondos, manos dominantes y personas fuera del corpus. El tiempo LiteRT excluye CameraX, Holistic, ventana de captura y voz.

### Detector y consumo

Se repitieron la foto de muestra oficial y un control negativo 24 veces por detector en un host x86‑64. Con la foto positiva, Holistic marcó manos en 24/24 (mediana 144,0 ms) y el detector sólo de manos en 24/24 (75,0 ms). Su pico RSS de proceso fue de 262,3 y 183,2 MiB respectivamente. En el control negativo, Holistic marcó manos en 5/24 antes de aplicar el ancla humana y el detector de manos en 0/24. Estos ensayos se ejecutaron con carga compartida en el host. El detector de manos de 7.819.105 bytes es más chico que el bundle Holistic de 13.683.609 bytes y carece de los hombros y expresiones que usa AURORA. Se conserva Holistic y no se incorpora el segundo detector al APK. Queda pendiente medir FPS, latencia completa, PSS, batería, temperatura y modo avión en Galaxy S9+ con Android 10.

## Reproducción y ampliación

En Linux, usar Python 3.12, TensorFlow CPU 2.19.1, MediaPipe 1.2.2, LiteRT Python, Pillow, NumPy y FFmpeg. Para probar el cargador alternativo se necesita PyArrow. Los entornos virtuales separados para extracción e inferencia evitan conflictos de NumPy entre dependencias.

```bash
mkdir -p work/senas
for label in hello no yes after:other; do
  python scripts/sign_train/prep_popsign.py app/src/main/assets/sign/holistic_landmarker.task \
    "work/senas/$label.npz" "$label" --train-mib 176 --eval-mib 100 --max-clips 32 --per-participant 5
done
python scripts/sign_train/train.py work/senas/models \
  work/senas/hello.npz work/senas/no.npz work/senas/yes.npz work/senas/after:other.npz
python scripts/sign_train/export_package.py work/senas/models app/src/sign-packages/assets/sign/packages/ase
python scripts/sign_train/prep_popsign.py app/src/main/assets/sign/holistic_landmarker.task \
  work/senas/novel.npz thankyou:other --splits test --eval-mib 56 --max-clips 10
python scripts/sign_train/evaluate_novel.py app/src/sign-packages/assets/sign/packages/ase work/senas/novel.npz
```

Kaggle Notebooks permite trabajar con los archivos de competencia montados después de obtener acceso, sin descargar videos a la máquina. El cargador `prep_kaggle.py` conserva la división por participante y lee las columnas necesarias de Parquet. Colab admite el piloto a partir de coordenadas compactas, con almacenamiento persistente para los resultados. Para corpus completos conviene preparar lotes o fragmentos y comprobar la cuota de espacio antes de copiar 56,43 GB de señas aisladas o 189,09 GB de coordenadas de deletreo. Los experimentos de deletreo necesitan además un decodificador temporal, tasa de error por carácter, segmentación y un conjunto externo. Las cuotas y disponibilidad de aceleradores dependen de cada plataforma. [Kaggle Notebooks](https://www.kaggle.com/docs/notebooks) · [Colab FAQ](https://research.google.com/colaboratory/faq.html)
