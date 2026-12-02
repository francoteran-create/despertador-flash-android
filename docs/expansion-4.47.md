# AURORA 4.47 · Evaluación y uso de la beta

## Señas

Desde Señas, elegir **ASL y señas personales**. El modo acepta únicamente las salidas aceptadas por cada reconocedor y aplaza los resultados en conflicto. El filtro temporal exige confirmación y evita repetir un gesto sostenido. Los límites y el archivo privado de características mantienen compatibilidad de lectura con la beta anterior. Una prueba local ejercitó la capacidad de 250 gestos, seis muestras por gesto y tres ventanas, con rechazo de dos candidatos indistinguibles. La medición de host sólo representa el trabajo del clasificador personal, separado del detector de cámara.

| Candidato | Tamaño | Infiere en host | Pendiente de publicación |
|---|---:|---|---|
| ASL Signs ganador, 250 glosas | 11.242.036 bytes | 32 entradas sintéticas de 32 cuadros, mediana 6,34 ms | Proveniencia del envío exacto, atribución y consentimiento aplicables, preprocesamiento equivalente, precisión por firmantes y Android 10 |
| ASL Now, 26 letras | 47.712 bytes convertidos | 32 poses sintéticas, mediana 0,004 ms. La auditoría anterior reprodujo 128/128 argmax | Consentimiento y atribución, validez por firmante y por cámara, en especial J/Z en movimiento, y Android 10 |

Las reglas de ASL Signs exigen Apache 2.0 para la solución ganadora y los datos PopSign declaran CC BY 4.0. El repositorio de código y la ficha de la copia de pesos declaran MIT. El hash de la copia coincide con la ficha publicada. Para ASL Now, el autor publica código, pesos y corpus con MIT declarado. Estos elementos permiten preparar la revisión, pero queda pendiente cerrar los permisos del artefacto exacto y los datos. Las 250 traducciones de glosas de `scripts/sign_packages/asl250_es.tsv` preservan el índice del modelo y necesitan revisión lingüística antes de publicar. Son etiquetas de ASL para interfaz en castellano. El APK sólo reconoce el vocabulario ASL ya integrado y lo aprendido personalmente. [Auditoría previa](aurora-4.45-entrega.md) · [Reglas ASL Signs](https://www.kaggle.com/competitions/asl-signs/rules) · [Modelo ASL Now](https://huggingface.co/sid220/asl-now-fingerspelling) · [LSA y paquetes regionales](inteligencia-4.46.md)

## AURORA AI

**HACER SEÑAS** abre la herramienta local y devuelve al editor el texto confirmado. **ENVIAR** pide una confirmación antes de copiar y abrir ChatGPT en el navegador. Pegá la consulta en el sitio y luego importá la respuesta en AURORA. La voz de respuestas es local, voluntaria y arranca desactivada. La asignación de acciones admite una seña distinta para enviar con confirmación, limpiar o continuar el borrador. El reconocimiento de acciones usa señas personales. El historial local guarda hasta 30 turnos en `noBackupFilesDir` y puede borrarse desde la pantalla.

El acceso web tiene un nivel gratuito con límites del proveedor. Una integración por API requeriría un servidor autorizado que controle credenciales, autenticación y presupuesto. La interfaz de proveedores admite respuestas en la app para ese paso. Para un proveedor local, probar un Gemma pequeño cuantizado con LiteRT-LM en un prototipo separado. La app de demostración AI Edge Gallery exige Android 12 y su disponibilidad no verifica el Galaxy S9+ con Android 10. Medir memoria, latencia y castellano antes de seleccionar un modelo local. [ChatGPT gratuito](https://help.openai.com/en/articles/9275245-chatgpt-free-tier-faq) · [Buenas prácticas de claves de API](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety) · [LiteRT-LM](https://developers.google.com/edge/litert-lm/overview) · [Requisitos de AI Edge Gallery](https://github.com/google-ai-edge/gallery)

## Hearing Engine

El APK deja el motor original como predeterminado. En **Laboratorio de sonidos → Comparar con un WAV etiquetado**, el importador experimental admite dos archivos de hashes fijados dentro de un ZIP. Antes de aceptar el paquete, verifica integridad, dimensiones y una inferencia local. Alternar entre original y v2 se limita al WAV. Los resultados listan etiquetas que superan sus umbrales y la mediana de inferencia de ambas etapas. El paquete se guarda en almacenamiento privado y puede quitarse desde el mismo bloque.

Para una prueba autorizada, obtener el ZIP desde la salida de Kaggle v2 y el SavedModel oficial YAMNet v1. Generar el paquete con `python3 scripts/sound_train/build_lab_v2.py AURORA_YAMNET_TRANSFER.zip /ruta/yamnet-saved-model AURORA_HEARING_LAB_V2.zip` usando TensorFlow CPU 2.19.1. El script exige que ambas huellas coincidan con la auditoría. El entorno de trabajo no pudo descargar directamente el ZIP privado desde el servidor de archivos. El modelo no se incluyó en la APK. La cabeza ya fue verificada dentro de Kaggle. La conversión del extractor se reprodujo en host y dio error absoluto máximo de 7,15 × 10⁻⁶ en 16 entradas. La comparación adicional con 16 WAV reales de FSD50K dio un error máximo de 1,35 × 10⁻⁵ y una mediana de 2,70 ms por ventana. Las medidas del extractor y la cabeza de Kaggle son pruebas independientes. Faltan latencia, batería y falsos avisos continuos en Android 10 ARM64. EfficientAT compacto y un verificador temporal sobre la misma señal PCM son opciones para una comparación posterior. [Evaluación de ocho clases](inteligencia-4.46.md#audio-v2--resultados-auditados) · [Kaggle v2](https://www.kaggle.com/code/francoteran/aurora-hearing-engine?scriptVersionId=2) · [YAMNet oficial](https://www.kaggle.com/models/google/yamnet/tensorFlow2/yamnet/1) · [EfficientAT](https://github.com/fschmid56/EfficientAT)

La comparación documental de EfficientAT favorece empezar con `mn04_as` por su tamaño. Sus autores publican 0,983 millones de parámetros, 0,11 mil millones de MAC y mAP AudioSet de 43,2 frente a 4,88 millones, 0,54 mil millones y 47,1 para `mn10_as`. Son métricas publicadas sobre AudioSet, con entradas distintas del ensayo de AURORA. Quedan por comparar los pesos con los WAV apartados de AURORA, la licencia aplicable a los pesos y la exportación a LiteRT. [Tabla de los autores](https://github.com/fschmid56/EfficientAT#pre-trained-models)

## Avatares y medición

En **Más funciones → Piloto de avatares**, los dos retratos del catálogo conservan los archivos originales y usan animación Compose, parpadeo dibujado y reacción al toque. El contador informa cuadros por encima de 16,7 ms durante la visita. Medir en Galaxy S9+ con escala normal y desactivada y confirmar sostenibilidad antes de extender el piloto. Para automatizar seguimiento de compilación y resultados, usar GitHub Actions y el conector GitHub. Para dispositivo, ADB/Perfetto y pruebas de Compose permiten medir cuadros y reproducir escenarios accesibles. Para futuras auditorías, un agente independiente de revisión de corpus puede comprobar las atribuciones y la trazabilidad sin acceder a las credenciales de la aplicación. [Animaciones Compose](https://developer.android.com/develop/ui/compose/animation/quick-guide) · [Perfetto](https://developer.android.com/topic/performance/tracing)

## Ensayo adicional de bajo volumen

Kaggle v3 se entrenó en CPU privada sin Internet, con las ocho clases y el corpus FSD50K con licencias filtradas. La opción `--low-volume` agregó ejemplos a −24/−30 dB sólo al entrenamiento. En el subconjunto local se comprobó que la opción conserva los registros de validación y prueba. En Kaggle, v2 y v3 registraron 843 clips de validación, 1.017 de prueba y las mismas métricas de referencia YAMNet. v3 pasó de 1.135 a 1.730 casos de entrenamiento y completó cinco épocas.

| Métrica | YAMNet calibrado | v2 | v3 bajo volumen |
|---|---:|---:|---:|
| F1 macro | 0,649 | 0,697 | 0,674 |
| Sensibilidad macro a −24 dB | 50,2 % | 48,0 % | 55,6 % |
| Detección completa en 353 casos multiclase | 103 | 149 | 140 |
| Propuestas en 40,39 min de negativos difíciles | 66 | 56 | 52 |

La auditoría v3 verificó 134.392 bytes, SHA-256 `db44fbede76577fe2b49907d17828efe5347b440dd7e2d14c70608eeab322736` y 128 inferencias sintéticas de la cabeza LiteRT. La mejor sensibilidad a volumen bajo tuvo un costo global, con menor sensibilidad en timbre y bocina frente a v2. El conjunto de prueba ya se usó para diagnosticar v2, por lo que esta comparación es exploratoria. La elección para producción queda condicionada a una evaluación nueva y uso continuo en Android 10 ARM64. [Entrenamiento v3](https://www.kaggle.com/code/francoteran/aurora-hearing-engine?scriptVersionId=3) · [Auditoría v3](https://www.kaggle.com/code/francoteran/aurora-hearing-engine-audit?scriptVersionId=3)
