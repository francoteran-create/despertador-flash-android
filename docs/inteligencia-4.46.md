# Investigación y validación · AURORA 4.46

## Señas y licencias

- **Argentina.** La Ley 27.710 reconoce la LSA como lengua natural y establece el papel de consulta de las organizaciones representativas integradas por personas sordas. LSA64 cubre 64 señas aisladas y sus páginas indican licencias no comerciales. LSA-T es un corpus continuo para investigación. La licencia MIT del repositorio del proyecto no acredita los permisos de los videos ni de pesos derivados. LSApp y los modelos de puntos de MIDUSI son candidatos de investigación. Falta confirmar permisos comerciales de los datos, consentimiento, distribución de pesos y evaluación offline con firmantes independientes. Propuesta de colaboración con la Confederación Argentina de Sordos y el equipo MIDUSI para validar vocabulario, variación regional, criterios de captura y consentimiento. [Ley 27.710](https://www.argentina.gob.ar/normativa/nacional/norma-383041/texto) · [LSA64](https://midusi.github.io/lsa64/) · [LSA-T](https://midusi.github.io/lsa-t/) · [LSApp](https://midusi.github.io/lsapp/sign-language-app-src/templates/faq.html)
- **Chile, Colombia, México y Brasil.** El catálogo firmado preparado en 4.45 separa los identificadores `csg`, `csn`, `mfs` y `bzs` y muestra sus nombres localizados. Para cada lengua se requiere un paquete y una validación propia, con revisión del consentimiento, licencia, vocabulario, dialecto y pruebas por firmante. SignCorpus es una fuente inicial para Chile que requiere verificar las condiciones de la versión concreta. [SignCorpus](https://www.signcorpus.com/) · [ISO 639-3 en SIL](https://iso639-3.sil.org/code_tables/639/data)
- **ASL.** El paquete offline existente cubre Hola, Sí y No. Los pesos de 250 señas y 26 letras tienen evidencia de inferencia en el host y las medidas de tamaño ya documentadas. Falta la evaluación por firmante, la prueba Android 10 ARM64, la integración de las entradas específicas y cerrar el expediente de redistribución antes de publicar. Las guías visuales se abren por acción del usuario y requieren Internet. El reconocimiento y el diccionario siguen offline. [Auditoría de los pesos](aurora-4.45-entrega.md) · [Hola](https://www.lifeprint.com/asl101/pages-signs/h/hello.htm) · [Sí](https://www.lifeprint.com/asl101/pages-signs/y/yes.htm) · [No](https://www.lifeprint.com/asl101/pages-signs/n/no.htm)

## Audio y evaluación

El pipeline extendido trabaja con grabaciones FSD50K filtradas por licencia, separadas por autor, y agrega sirenas y voz a las seis clases evaluadas anteriormente. Incluye mezclas de dos eventos con ruido y variaciones de ganancia. En validación, el umbral especializado de cada clase queda limitado al número de propuestas que hace YAMNet en negativos difíciles. El test permanece apartado. Las etiquetas consignan presencia por clip. Para medir latencia de alerta y falsos avisos en escucha continua se necesitan marcas temporales y reproducción calibrada en Android 10.

La repetición de audio y el aprendizaje personalizado de 4.46 se conservan. El candidato anterior aumentó las propuestas en negativos difíciles, por lo que la APK conserva el motor anterior. Se recomienda contrastar el candidato extendido con una verificación secundaria temporal usando la misma captura PCM y, como comparación adicional, EfficientAT compacto. Para las pruebas de dispositivo conviene usar ADB y Perfetto y comparar los motores con un corpus idéntico. El conector GitHub y Actions sirven para seguir el artefacto. La CLI oficial de Kaggle conserva la trazabilidad de las versiones privadas. [Evaluación anterior](hearing-engine-4.46.md) · [EfficientAT](https://github.com/fschmid56/EfficientAT) · [Perfetto](https://developer.android.com/topic/performance/tracing)


## Audio v2 · resultados auditados

Se entrenó en CPU de Kaggle con 1.135 clips de entrenamiento, 843 de validación y 1.017 de prueba, contando variantes, con parada temprana a las cinco épocas. Se auditaron integridad, SHA-256 e inferencia de la cabeza LiteRT con ocho salidas. Pesó 134.392 bytes y el SHA-256 fue `7621d8f57e5765486ca6c6441db2b4038b3f4cc2ef629577e0434876a4bfa2f6`. Mediana CPU 0,0091 ms y P95 0,0203 ms, sólo invocación de la cabeza sobre embeddings sintéticos. [Entrenamiento v2](https://www.kaggle.com/code/francoteran/aurora-hearing-engine?scriptVersionId=2) · [Auditoría v2](https://www.kaggle.com/code/francoteran/aurora-hearing-engine-audit?scriptVersionId=2)

| Métrica en prueba apartada | YAMNet calibrado | Cabeza v2 |
|---|---:|---:|
| F1 macro | 0,649 | 0,697 |
| Todas las etiquetas detectadas, clips multiclase | 103/353 | 149/353 |
| Propuestas en 180 negativos difíciles (40,39 min) | 66 | 56 |
| Sensibilidad macro a −12 dB | 75,9 % | 86,8 % |
| Sensibilidad macro a −24 dB | 50,2 % | 48,0 % |

| Clase | YAMNet · precisión / sensibilidad | v2 · precisión / sensibilidad |
|---|---:|---:|
| Alarma | 74,3 % / 58,8 % | 77,6 % / 80,2 % |
| Timbre | 100 % / 17,6 % | 61,5 % / 23,5 % |
| Golpe de puerta | 61,8 % / 70,7 % | 88,8 % / 65,4 % |
| Bocina | 64,1 % / 55,4 % | 59,4 % / 55,4 % |
| Ladrido | 97,1 % / 68,5 % | 90,4 % / 69,8 % |
| Llanto | 85,0 % / 77,3 % | 78,6 % / 100 % |
| Sirena | 85,0 % / 50,0 % | 93,2 % / 60,3 % |
| Voz | 78,9 % / 69,5 % | 79,5 % / 65,7 % |

La comparación usa propuestas de clase por clip y la base calibrada con las mismas particiones. Quedan pendientes la tasa de falsos avisos en escucha continua, la sensibilidad a distancia física, la ejecución offline de extremo a extremo y la batería en Android 10 ARM64. El candidato queda fuera de producción. Los resultados de audio v1 y v2 se informan con sus vocabularios y pruebas respectivos.
