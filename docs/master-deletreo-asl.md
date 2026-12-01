# Deletreo ASL para AURORA 4.45

El Notebook se regeneró desde AURORA 4.44, rama aurora-fingerspelling-kaggle, commit f3cf22d6f9a817a1b6b14e605fddcdcec0d270bc. La autenticación HTTP se verificó al consultar el Notebook privado. Las celdas de la versión 2 coincidieron con el respaldo regenerado. Pasaron 93 pruebas Python del repositorio y 7 del pipeline. El ensayo se envió con GPU T4, Internet desactivado y la fuente oficial de la competencia ASL Fingerspelling.

Consulta del 1 de diciembre de 2026 a las 16:22 de Buenos Aires. Kaggle informó QUEUED para la versión privada 2, sin registro de ejecución. La cuenta mostraba 30,00 h gratuitas de GPU disponibles y 0,00 h usadas. El ensayo queda pendiente. También quedan pendientes la auditoría de sus resultados, el entrenamiento completo y la evaluación de un modelo candidato. Todavía no hay métricas de precisión, tamaño ni latencia para el nuevo modelo.

Para avanzar con el entrenamiento completo se requiere un ensayo exitoso, particiones disjuntas por participante, pérdidas finitas, un ZIP LiteRT verificable y cuota gratuita suficiente. Para evaluar el modelo completo se medirán CER, coincidencia exacta, cobertura, rechazos y errores por carácter en firmantes apartados. Se compararán precisión y tamaño de FP32 y FP16, y se comprobarán el SHA-256, la inferencia LiteRT y la atribución y los permisos de redistribución.

La integración en AURORA 4.45 queda condicionada a la validación de extremo a extremo en modo avión en Android 10 ARM64, con comprobación del preprocesamiento y decodificador CTC, rechazo sin manos y mediciones de precisión, latencia y memoria en dispositivo.

https://www.kaggle.com/code/francoteran/aurora-fingerspelling?scriptVersionId=2

Continuidad del 1 de diciembre de 2026. La versión 2 permanecía en cola y se conservó como única ejecución. Se identificaron dos candidatos preentrenados con licencias comerciales declaradas para señas y letras aisladas. Quedan pendientes la verificación de procedencia y atribución, la conversión cuando corresponda y la prueba en Android.

Se preparó el contrato del adaptador de deletreo y la prueba JVM sintética de CTC, y se diseñó el administrador de paquetes descargables con catálogo firmado, instalación verificable y uso offline. La activación del deletreo depende de un modelo completo auditado y de la prueba física en Android 10.

La repetición de YAMNet en host con 12 clips ESC-10 obtuvo 10 aciertos con salto de 975 ms y 9 con 480 ms, sobre 72 y 120 ventanas respectivamente. Se conserva el salto actual. También se verificaron los 32 identificadores y hashes de derivados de avatares. Se investigaron animaciones Compose, Rive y Lottie. No se implementaron animaciones. La metodología, las fuentes y los criterios están en docs/aurora-4.45-continuidad.md.

Entrega beta 4.45. Se implementó el administrador de paquetes desde Señas con verificación de catálogo firmado, revisión, origen HTTPS, licencia declarada, límites, hashes del ZIP y modelo e inferencia LiteRT antes de instalar. El catálogo de distribución requiere aprovisionamiento autorizado. Los adaptadores de reconocimiento descargados quedan pendientes de validación. El paquete ASL integrado se conserva.

Auditoría offline en host. El modelo ganador Google ASL Signs coincidió con el SHA-256 publicado y pesó 11.242.036 bytes. ASL Now se convirtió desde los pesos TFJS del autor a 47.712 bytes y reprodujo el argmax de referencia en 128 entradas sintéticas. Ambos modelos ejecutaron inferencia LiteRT en Linux x86-64. Se registraron las licencias y la evidencia disponible. Quedan pendientes precisión con señantes apartados, autorización final de redistribución y Android 10 ARM64 en modo avión.

Se preparó un segundo Notebook para transferencia multietiqueta de YAMNet, con alarma, timbre, golpe de puerta, bocina, ladrido y llanto. El extractor oficial y 21 WAV sintéticos completaron localmente el flujo hasta un modelo LiteRT de 134.012 bytes. La mejora acústica con un corpus real todavía no se midió. El ensayo privado de deletreo v2 seguía en cola y las animaciones de avatares permanecen pendientes. Ver docs/aurora-4.45-entrega.md.
