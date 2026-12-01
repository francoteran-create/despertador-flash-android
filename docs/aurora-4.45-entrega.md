# AURORA 4.45 · Implementación y evidencia

## Paquetes

El menú Señas → Paquetes lingüísticos permite consultar el catálogo, descargar, actualizar y quitar paquetes. La app conserva el índice firmado y los ZIP instalados en almacenamiento privado sin respaldo. Comprueba origen HTTPS, firma ECDSA SHA-256, revisión del catálogo, versión mínima, límites, SHA-256 del ZIP y del modelo, manifiesto, licencia e inferencia LiteRT con tensores declarados. Una descarga fallida deja la última versión instalada disponible. El diálogo usa transferencias en primer plano. Los paquetes auditados requieren un proveedor HTTPS y una clave de publicación del mantenedor. La beta incluye la interfaz y el instalador, con el catálogo sin aprovisionar. La APK conserva el reconocimiento de señas ASL integrado. La activación de modelos descargados requiere adaptadores por tarea y validación con usuarios.

Para configurar un catálogo, el mantenedor define un JSON con `schema: 1`, `revision` positiva creciente y un arreglo `packages`. Cada fila incluye `id`, `name`, `language`, `kind`, `version`, `license`, `url`, `bytes`, `sha256` y `minAppVersion`. El ZIP contiene `model.tflite`, `NOTICE.txt` y `manifest.json`. El manifiesto contiene `schema: 1`, `id`, `version`, `language`, `kind`, `license`, el SHA-256 de los pesos y los objetos `input` y `output` con `shape` y `dtype: float32`. Usar `scripts/sign_packages/sign_catalog.py` con una clave EC custodiada fuera de Git. Publicar `catalog.json` y los ZIP en el mismo host HTTPS y aprovisionar `trust.json` en `app/src/main/assets/sign/catalog/` en la compilación autorizada.

## Auditoría de pesos

| Artefacto | Evidencia en host Linux x86-64, LiteRT CPU |
|---|---|
| Google ASL Signs ganador | 11.242.036 bytes, SHA-256 `f55a2bb1ebe6d1e912a98e31c6ef3f995c9ae261f408fe115f2008099d3f0bb7`. La copia GitHub coincide byte a byte por hash con la ficha Hugging Face. Entrada temporal dinámica × 543 × 3 y salida de 250 logits float32. 32 entradas sintéticas de 32 cuadros, mediana 5,07 ms y P95 7,06 ms. |
| ASL Now, letras aisladas | TFJS del autor, revisión `ada5cd47541ed1fa2a6db42e7a2d5b6c9fc3f5c9`, 48.993 bytes entre JSON y pesos. Conversión de auditoría LiteRT float32 de 47.712 bytes, SHA-256 `fb332ac2e38c27e19fbe52185c4ef6ae631479ddfaa313a91c1c7018c01fedd6`. Entrada [1,21,3] y salida [1,26]. Coincidencia del argmax en 128/128 entradas sintéticas entre LiteRT y cálculo NumPy de los pesos originales. |

Google exige Apache 2.0 para la solución ganadora y licencia los datos de competencia CC BY 4.0. El repositorio de código del autor y la ficha de los pesos declaran MIT. Registrar ambas fuentes y sus avisos y confirmar que el artefacto exacto pertenece al envío cubierto antes de autorizar la redistribución. ASL Now publica el repositorio, los pesos Keras y el corpus bajo MIT. La conversión de esta auditoría parte de la versión TFJS del autor. Conservar el aviso MIT, documentar la conversión y verificar el alcance del consentimiento de los datos antes de distribuir. No se incorporaron estos pesos a la APK ni se publicaron en la rama.

[Reglas ASL Signs](https://www.kaggle.com/competitions/asl-signs/rules) · [Código del ganador](https://github.com/hoyso48/Google---Isolated-Sign-Language-Recognition-1st-place-solution) · [Hash publicado](https://huggingface.co/sign/kaggle-asl-signs-1st-place/blob/d831c2f/model.tflite) · [Copia auditada](https://github.com/nithyasris21/Real-Time-Sign-Language-Recognition/tree/778256c2b73d2becfa1a67be3412b75fcbecc43a/backend/data/models/islr) · [ASL Now](https://github.com/Sid220/asl-now/tree/ada5cd47541ed1fa2a6db42e7a2d5b6c9fc3f5c9) · [Pesos](https://huggingface.co/sid220/asl-now-fingerspelling) · [Datos](https://huggingface.co/datasets/sid220/asl-now-fingerspelling)

`scripts/sign_packages/benchmark.py` mide latencia y admite un NPZ etiquetado con el preprocesamiento y vocabulario del modelo. La muestra sintética sirve para examinar la ejecución. Quedan pendientes la precisión con señantes apartados y el rendimiento en Android 10 ARM64 en modo avión. El entorno no tuvo un dispositivo ARM64 conectado y el acceso al corpus publicado en Hugging Face recibió 403.

## Transferencia YAMNet y Kaggle

`python3 scripts/sound_train/kaggle_notebook.py aurora-yamnet-transfer.ipynb` genera un Notebook autocontenido. Montar el extractor YAMNet SavedModel y un corpus etiquetado con permiso de uso. El CSV requiere `path,group,split,labels,license,attribution,sha256`. Las etiquetas se separan con `|` y una fila sin etiqueta es un negativo. Crear grupos por fuente de grabación y excluir grupos y archivos duplicados entre particiones. El proceso entrena una cabeza multietiqueta, calibra umbrales con validación y mide la conversión LiteRT en prueba apartada. Las clases son alarma, timbre, golpe de puerta, bocina, ladrido y llanto.

Con YAMNet oficial de Kaggle y 21 WAV sintéticos (siete por partición), el flujo local completó extracción, entrenamiento de una época, conversión, inferencia LiteRT y verificación del ZIP. La cabeza FP16 pesó 134.012 bytes. Es una prueba de funcionamiento; no mide mejora en audio real. El Notebook de audio no se ejecutó en Kaggle. Sigue pendiente un corpus etiquetado con las seis clases y negativos suficientes. [YAMNet](https://www.kaggle.com/models/google/yamnet/tensorFlow2/yamnet/1)

El ensayo privado de deletreo v2 seguía en cola en la última consulta. No se duplicó ni se inició entrenamiento completo. Las animaciones interactivas de avatares siguen pendientes de implementación.
