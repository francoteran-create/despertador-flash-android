# Entrenamiento privado de deletreo ASL para AURORA

## Acceso

El Notebook ya debe existir y estar privado. El usuario accede con su cuenta de Kaggle y confirma personalmente la autorización. La opción OAuth desde el cliente Codex que admite MCP es:

```bash
codex mcp add kaggle --url https://www.kaggle.com/mcp
codex mcp login kaggle
```

En la pantalla de consentimiento, usar la cuenta propietaria. Si se pide aprobar acceso, verificar la cuenta y los permisos que muestra Kaggle. Desde una terminal local también se puede autorizar la CLI oficial con `kaggle auth login`. La sesión gestionada puede usar un secreto seguro `KAGGLE_API_TOKEN`, cargado por el usuario en la configuración del entorno. El valor queda fuera del código, los argumentos, el Notebook y Git. [MCP oficial](https://www.kaggle.com/docs/mcp) · [Autorización de la CLI](https://github.com/Kaggle/kaggle-cli/blob/main/skills/references/auth.md)

En Codex se comprobó el handshake HTTP 200 de MCP y la enumeración de herramientas. Las llamadas sin identidad para leer la información y el estado del Notebook privado devolvieron error de acceso. La CLI 2.2.5 también solicitó autenticación.

## Ejecución

Instalar la CLI oficial en el entorno que ejecutará el cliente y comprobar la cuota semanal con `kaggle quota`. El lanzador elige T4 y no crea recursos pagos. Si la cuenta no tiene cuota disponible, revisar el estado y retomar cuando Kaggle la renueve. [Comandos de Notebooks](https://github.com/Kaggle/kaggle-cli/blob/main/docs/kernels.md)

Para un ensayo dentro del Notebook existente:

```bash
python scripts/fingerspelling/kaggle_notebook.py run PROPIETARIO/NOTEBOOK \
  --profile smoke --collect /ruta/privada/ensayo
```

El lanzador obtiene sólo la metadata y el código de la versión existente. Verifica que el ID sea el solicitado y que la visibilidad sea privada antes de subir la versión. En Kaggle quedan disponibles las versiones previas. El envío fija `is_private=true` e Internet desactivado. `--save-only` guarda la versión sin iniciar el cómputo. El perfil `smoke` usa hasta tres firmantes por cada partición y hasta ocho secuencias por firmante, leídas de hasta nueve Parquet proyectados. Sirve para comprobar el montaje, el entrenamiento y la salida.

Después de validar el ensayo, el comando completo es:

```bash
python scripts/fingerspelling/kaggle_notebook.py run PROPIETARIO/NOTEBOOK \
  --profile full --collect /ruta/privada/modelo
```

`--collect` espera a que Kaggle termine, baja sólo `AURORA_ASL_FINGERSPELLING.zip` y verifica su perfil, tensores y SHA‑256. Se pueden usar `wait` y `download` en procesos separados para continuar después de cerrar la terminal. Una ejecución que agote el tiempo o la cuota deja el estado en Kaggle y no se presenta como completa.

Para trabajar desde la interfaz de Kaggle, generar el Notebook autocontenido con `python scripts/fingerspelling/kaggle_notebook.py bundle /ruta/privada`, incorporar sus celdas al Notebook privado, conservar la competencia montada y elegir **Save Version → Save & Run All**. El parámetro `PROFILE` selecciona el alcance. TensorFlow y PyArrow deben estar instalados en la imagen de Kaggle. El intérprete utiliza `ai-edge-litert` si está presente o el intérprete TFLite de TensorFlow, probado con TensorFlow 2.19.1.

## Qué hace y qué devuelve

- Lee `train.csv` y las columnas de manos y hombros en Parquet directamente desde `/kaggle/input`. La prueba inicial utiliza sólo el conjunto principal, con particiones reproducibles y disjuntas por participante. Usa TFRecords temporales comprimidos y los elimina al cerrar el proceso. Los clips del corpus, sus textos y los identificadores personales quedan fuera de las salidas.
- Entrena una TCN con CTC, que permite deletreo del alfabeto de la competencia y repeticiones de letras. Elige el checkpoint mediante CER en validación. Compara exportaciones FP32 y FP16 en validación, y elige FP16 si su CER queda a hasta 0,01 de la versión FP32. La evaluación TensorFlow usa la prueba completa. La evaluación LiteRT usa hasta 2.048 clips por partición, límite configurable que aparece en los recuentos finales.
- Informa CER, coincidencias exactas, cobertura, rechazos, errores por carácter, mediana y percentil 95 de inferencia y pico de memoria del proceso. El umbral se ajusta en validación. El control de entrada vacía es sintético. Las métricas sobre texto etiquetado corresponden a clips segmentados. [Datos oficiales y licencia CC BY 4.0](https://www.kaggle.com/competitions/asl-fingerspelling/data)
- Escribe un solo ZIP con `model.tflite`, `manifest.json`, `metrics.json` y `NOTICE.txt`. El manifiesto documenta forma `[1,128,126]`, orden de las manos, índices de presencia, recorte y cadencia, salida de logits, orden de caracteres y clase CTC vacía. La licencia de los datos se audita por separado de los pesos antes de una eventual redistribución. El objetivo es deletreo ASL. La traducción de frases queda fuera de esta prueba.

## Integración posterior en AURORA

El verificador exige un artefacto `full` para aceptar la entrega como candidata. La APK 4.44 conserva su paquete de señas aisladas. El nuevo importador deberá distinguir ambas tareas ASL, reconstruir las 126 características en el mismo orden, agrupar fotogramas hasta el fin del segmento y aplicar el decodificador CTC sólo sobre el rango válido. Para funcionar en el teléfono hay que reproducir la cadencia efectiva del modelo, rechazar segmentos sin manos y medir CER, cambios de mano, iluminación, temperatura y latencia con firmantes apartados, en modo avión. El manifiesto del candidato registra esa validación como pendiente.

Se verificó el flujo completo Parquet → TensorFlow → LiteRT → ZIP en CPU con un conjunto sintético. Valida la mecánica del pipeline, la conversión y la estructura del artefacto. La ejecución y métricas con los datos oficiales requieren autorización para el Notebook privado.
