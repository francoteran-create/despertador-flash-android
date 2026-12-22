# BIM BAM · Prueba de sonidos para la 4.64

Propuesta sobre 4.63 (108), commit `61ef56d9e449baa3f6ab32a5ec60b683bbc3cb0e`. Sin distribución ni cambio de la firma.

## Uso

En Sonidos → Mis sonidos → Prueba rápida del entorno, elegir timbre, golpes, aplausos, ladrido, llanto o teléfono. Hacer el sonido al empezar la cuenta. La escucha dura hasta nueve segundos, ocho para la acción y un segundo para que el final entre en dos ventanas del modelo. Al detener la captura se esperan hasta 1,5 segundos para terminar los cálculos pendientes. La prueba se puede cancelar.

La prueba rápida compara los mismos 521 puntajes, etiquetas y reglas que la pantalla de escucha en sensibilidad media, con estado independiente. Separa confirmación, aproximación, otra identificación y resultado desconocido. Un perro genérico no basta para declarar ladrido. El diagnóstico muestra nivel, saturación, pérdidas y ventanas analizadas. Los puntajes no son probabilidades. No se envían avisos ni se cambia la base de perfiles. Ante una confusión se ofrece iniciar voluntariamente el ejercicio correspondiente con nuevas tomas.

En un perfil guardado, Probar sonido conserva la comparación personal y la vista previa de vibración o linterna solo si se confirmó el perfil solicitado. La cancelación, la pérdida de fragmentos y los fallos de lectura o del motor invalidan la prueba. No cambian los permisos, las preferencias, el formato de perfiles, los modelos, los servicios de arranque ni las alarmas.

## Cambios en escucha

- Cada pico se ubica dentro del bloque de 500 ms y solo puede corroborar las ventanas de 975 ms en las que ocurrió. Se conserva la regla de energía y duración. Un pico por sí solo nunca asigna una etiqueta.
- En modo Precisa se exigen dos observaciones para un timbre o impacto incluso si hubo un pico. Sirenas e incendio conservan su ruta de confirmación rápida.
- Las observaciones durante la pausa entre avisos no cuentan para la confirmación posterior. El portazo requiere evidencia de puerta y de la etiqueta real Slam. Los golpes ambiguos conservan una descripción genérica.
- Se corrigieron coincidencias parciales de etiquetas, por ejemplo Train/Rain, Crowd/Crow y Belly laugh/Bell. Sin ajuste de umbrales numéricos ni reentrenamiento del modelo.

## Validación en computadora

Se ejecutaron 103 pruebas Python y 91 pruebas Java de sonido, espectro y música, incluidas diez nuevas. Se usó OpenJDK 21 con fuente y destino 17 y un ejecutor local de aserciones compatibles con las usadas por estas pruebas, con interfaces mínimas de Android. Quedan pendientes la suite Gradle completa y Kotlin.

El ensayo exploratorio leyó los pesos del modelo YAMNet extraído de la APK 4.61, con el mismo SHA-256 fijado en la 4.63 (`4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf`). Se reprodujeron en NumPy las operaciones y la cuantización del modelo. El redondeo puede diferir de LiteRT. Las reglas de decisión se ejecutaron en Java. Se usaron ventanas de 15.600 muestras con saltos de 7.680 a 16 kHz.

Se tomaron 70 archivos de cinco segundos del subconjunto [ESC-10 de Karol J. Piczak](https://github.com/karolpiczak/ESC-50), diez clases. Primer archivo de cada clase en cada partición 1–3 y primeros dos de cada clase con origen nuevo en cada partición 4–5, según meta/esc50.csv. Se añadió una segunda pasada con lluvia de otro archivo a la mitad de la desviación estándar del original. Las mezclas reutilizan los audios y no son ejemplos independientes.

Comparación exploratoria sobre las 40 grabaciones de las particiones 4–5 con nueve ventanas completas por clip, sin la vía rápida del pico. La categoría esperada apareció al menos una vez en 27/40 antes y 28/40 después, y en 18/40 y 19/40 con lluvia. Los aciertos añadidos son de la categoría máquina. Hubo 25 y 24 etiquetas adicionales en originales, 17 y 18 en mezclas sin contar agua añadida. Una etiqueta adicional puede corresponder al fondo. Se retiraron varias etiquetas de máquina después de inspeccionar resultados, así que hace falta validación independiente. No se demostró reducción global de falsas alertas.

## Prueba rápida con la lógica nueva

Se ejecutaron las seis opciones en paralelo para cada caso con la clase Java SoundCheck, la ubicación de picos y 17 ventanas por caso. Se completaron con silencio los cinco segundos de audio hasta nueve. De las 220 entradas, 70 son originales de ESC-10, 70 son sus mezclas, 60 son señales sintéticas positivas y 20 son controles de silencio o lluvia. Se cuentan únicamente coincidencias del tipo pedido.

| Sonido | Original | Con lluvia |
| --- | ---: | ---: |
| Ladrido específico | 5/7 | 1/7 |
| Llanto | 6/7 | 4/7 |
| Sin coincidencias de las seis opciones en otros audios reales | 55/56 | 56/56 |

En 4-167063-A-11.wav se indicó teléfono sobre olas. No hay positivos reales de teléfono en este lote. En las pruebas sintéticas se usaron dos tonos decrecientes de distinta altura, tres impactos amortiguados y cuatro ráfagas filtradas. Ninguna de las diez variantes de cada grupo, solas o mezcladas, confirmó el tipo pedido. No se puede inferir la tasa de aciertos de timbres, golpes o aplausos reales con estas simulaciones. Los veinte controles adicionales de silencio o lluvia no activaron ninguna opción. No se usan las grabaciones para entrenar. La evaluación no mide la fiabilidad de los perfiles personales ni la latencia de Android.

## Repetir con el intérprete oficial y grabaciones nuevas

Con JDK 17, Python 3.10+, NumPy, SciPy y ai-edge-litert, crear un TSV local con columnas `path` y `expected`. Cada ruta apunta a un WAV PCM16 de hasta ocho segundos, relativo al TSV. Etiquetas admitidas BELL, IMPACT, CLAP, BARK, CRY, PHONE y NONE. Mantener separados los orígenes por tipo y entorno, incluir negativos como televisión, vajilla, llaves y conversaciones. Añadir tomas reales a diferentes distancias sin reutilizar las de entrenamiento.

```sh
python3 scripts/sound_audit/replay_quick.py app/src/main/assets/yamnet.tflite pruebas.tsv
```

El programa informa por fila si hubo coincidencia y qué otras clases se confirmaron. Las seis comprobaciones se ejecutan en memoria. Esta sesión verificó la comunicación de Python con Java y los 521 puntajes usando la reproducción NumPy. La ejecución del intérprete oficial está pendiente.

## Antes de distribuir

Compilar con Gradle 8.7 y Temurin 17, ejecutar las pruebas de interfaz y verificar en Galaxy S9+ Android 10 ARM64 los permisos, la cancelación y el paso a segundo plano, TalkBack, texto grande, pantalla horizontal, calor, tiempo por ventana y continuidad del micrófono. Verificar la escucha con y sin perfiles, el último segundo de la prueba, los avisos simultáneos y que el modo Precisa no silencie las alertas urgentes. Medir falsas alertas por hora y omisiones por clase. Conservar el aviso de detección aproximada. No usar como detector de emergencias.
