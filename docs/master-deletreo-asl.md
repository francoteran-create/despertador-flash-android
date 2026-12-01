# Deletreo ASL para AURORA 4.45

El Notebook se regeneró desde AURORA 4.44, rama aurora-fingerspelling-kaggle, commit f3cf22d6f9a817a1b6b14e605fddcdcec0d270bc. La autenticación HTTP se verificó al consultar el Notebook privado. Las celdas de la versión 2 coincidieron con el respaldo regenerado. Pasaron 93 pruebas Python del repositorio y 7 del pipeline. El ensayo se envió con GPU T4, Internet desactivado y la fuente oficial de la competencia ASL Fingerspelling.

Consulta del 1 de diciembre de 2026 a las 16:22 de Buenos Aires. Kaggle informó QUEUED para la versión privada 2, sin registro de ejecución. La cuenta mostraba 30,00 h gratuitas de GPU disponibles y 0,00 h usadas. El ensayo queda pendiente. También quedan pendientes la auditoría de sus resultados, el entrenamiento completo y la evaluación de un modelo candidato. Todavía no hay métricas de precisión, tamaño ni latencia para el nuevo modelo.

Para avanzar con el entrenamiento completo se requiere un ensayo exitoso, particiones disjuntas por participante, pérdidas finitas, un ZIP LiteRT verificable y cuota gratuita suficiente. Para evaluar el modelo completo se medirán CER, coincidencia exacta, cobertura, rechazos y errores por carácter en firmantes apartados. Se compararán precisión y tamaño de FP32 y FP16, y se comprobarán el SHA-256, la inferencia LiteRT y la atribución y los permisos de redistribución.

La integración en AURORA 4.45 queda condicionada a la validación de extremo a extremo en modo avión en Android 10 ARM64, con comprobación del preprocesamiento y decodificador CTC, rechazo sin manos y mediciones de precisión, latencia y memoria en dispositivo.

https://www.kaggle.com/code/francoteran/aurora-fingerspelling?scriptVersionId=2
