# AURORA 4.46 · Hearing Engine

La beta mantiene YAMNet y las advertencias de escucha aproximada. El aprendizaje personalizado en el laboratorio exige dos ejemplos similares a la captura y coherentes entre sí. Conserva el formato de perfiles, la captura voluntaria y la ausencia de avisos automáticos. Una prueba JVM verificó que rechaza un caso ambiguo que antes satisfacía el umbral y acepta dos referencias coherentes.

Entrenamiento local exploratorio con grabaciones FSD50K de licencias compatibles por clip. La prueba incluyó 133 casos apartados por autor, entre grabaciones, atenuaciones, mezclas y negativos difíciles. La cabeza LiteRT de 134.012 bytes detectó todas las clases esperadas en 52 de 69 casos multiclase frente a 17 de 69 del YAMNet calibrado. Generó 29 propuestas en 10 negativos difíciles frente a 4 del YAMNet calibrado. La repetición de las reglas de Android produjo cero avisos objetivo en esos 83,86 segundos. Estas mediciones no establecen una tasa de campo.

Kaggle completó el entrenamiento privado v1 en CPU con FSD50K y YAMNet oficial. Una auditoría independiente en Kaggle verificó el ZIP, SHA-256, tensores e inferencia de la cabeza LiteRT de 134.132 bytes. En 891 clips de prueba, el F1 macro subió de 0,623 a 0,676 y los aciertos multiclase completos de 58 a 140 sobre 301. En 38,29 minutos de negativos difíciles, las propuestas erróneas aumentaron de 45 a 125.

La beta conserva el motor anterior porque el candidato todavía emite demasiadas propuestas en negativos. Quedan pendientes las pruebas de distancia física, latencia de extremo a extremo y batería en Android 10 ARM64. El ensayo privado de señas v2 siguió en cola como única ejecución. Los resultados por clase están en docs/hearing-engine-4.46.md.
