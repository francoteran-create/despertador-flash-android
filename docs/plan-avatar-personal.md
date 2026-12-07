# Avatar personal inteligente

**Estado.** Plan de desarrollo sobre AURORA 4.57, commit `b61ed34`. El prototipo tendrá su propia rama y aplicación de prueba. La publicación comercial sigue su curso con las funciones actuales y los requisitos de lanzamiento ya acordados.

## Catálogo y retiro del piloto

- Retirar de la app el acceso **Más funciones → Piloto de avatares**, la actividad `AvatarPilotActivity`, su registro en el manifiesto y los textos, pruebas y recursos exclusivos. Comprobar que la actividad quede fuera del APK y que funcionen el selector de perfil, el saludo y los juegos que usan avatares.
- Conservar los 32 personajes, sus originales HD en `db8ed5d` y los derivados WebP aprobados. Verificar los 32 archivos por SHA-256 antes y después de la limpieza, incluso cuando cambie su ruta.
- Revisar las 32 denominaciones y reemplazar las referencias inapropiadas por nombres inspirados en la estética o el personaje, como **Prisma**, **Órbita** o **Nimbo**. Aplicar los nombres en pantalla, descripciones de accesibilidad, catálogo y recursos activos. Si cambia un ID guardado en una instalación, mapearlo al mismo personaje antes de actualizar la selección local. Verificar la migración de perfiles existentes y la correspondencia en `scripts/avatar-derivatives.json`.

## Prototipo independiente

Preparar en Android ARM64 el recorrido **Elegir foto → Vista previa → Personalizar → Guardar**. El primer comparativo usa una sola foto y el mismo encuadre en todas las variantes. Personalizar recorte, paleta de neón y fondo. Al cancelar, conservar la selección previa y limpiar la vista temporal. Luego de validar el prototipo, **CREAR MI AVATAR** se ubicará dentro de **Perfil → Foto y avatar**, junto a las opciones actuales y con los mismos componentes visuales de AURORA.

Usar el selector de documentos de Android para acceder a la foto elegida. Leerla a tamaño acotado, respetar la orientación y conservarla sólo durante la edición. Guardar únicamente el WebP generado en almacenamiento privado excluido del respaldo, con escritura atómica y opción de eliminarlo. La exportación WebP se comprobará en Android 10; comparar 512 y 720 px para equilibrar nitidez y tamaño. El flujo funciona en modo avión y utiliza fotos propias o autorizadas durante la prueba.

## Opciones para comparar

| Opción | Qué aporta | Tamaño de los pesos verificado |
|---|---|---:|
| MediaPipe Selfie Segmenter y composición con Canvas | Recorte de la persona, contornos, color y fondo neón. Sirve de referencia para medir fidelidad y el costo mínimo. | 249.537 bytes |
| Magenta Arbitrary Image Stylization v1-256 con LiteRT | Transfiere el aspecto de una ilustración propia de AURORA al retrato. Comparar INT8 y FP16 para ver cuánto detalle facial conservan. | 3.113.236 bytes INT8 y 5.130.436 bytes FP16, sumando predicción y transferencia |
| Estilización con capas para respiración y parpadeo | Aplicar la respiración como transformación suave y probar una capa de párpados sólo si queda bien alineada. Ejecutar el movimiento mientras el retrato está visible y respetar la escala de animación de Android. | Medir por separado el peso de las capas y cualquier modelo adicional |

Los tamaños se consultaron en los archivos oficiales. Antes de distribuir un modelo se documentarán la licencia del código y de los pesos exactos, el origen y los permisos de los datos, la atribución y el SHA-256. White-box Cartoonization y AnimeGANv2 declaran restricciones comerciales y quedan fuera de la selección para publicación. [MediaPipe Selfie Segmenter](https://ai.google.dev/edge/mediapipe/solutions/vision/image_segmenter) · [Pesos Selfie Segmenter float16 v1](https://storage.googleapis.com/mediapipe-models/image_segmenter/selfie_segmenter/float16/1/selfie_segmenter.tflite) · [Demo oficial Magenta para Android](https://github.com/tensorflow/examples/tree/master/lite/examples/style_transfer/android) · [Pesos del ejemplo](https://github.com/tensorflow/examples/blob/master/lite/examples/style_transfer/android/app/download_model.gradle) · [Licencia de White-box Cartoonization](https://github.com/SystemErrorWang/White-box-Cartoonization#license) · [Licencia de AnimeGANv2](https://github.com/TachibanaYoshino/AnimeGANv2#license)

## Comparación y decisión de integración

- Comparar los mismos retratos autorizados en Galaxy S9+ con Android 10. Puntuar parecido, estilo de videojuego neón y estabilidad con distintas iluminaciones, tonos de piel, gafas y ángulos. Medir tiempo hasta vista previa en frío y en caliente, memoria máxima, peso del WebP y diferencia de APK. Para respiración y parpadeo, medir cuadros lentos y revisar la opción con animaciones desactivadas.
- Registrar el costo de procesamiento, dependencias y mantenimiento por alternativa. Las pruebas se harán en el dispositivo con **costo de servicios de $0**. Cualquier servicio pago requiere autorización previa.
- Elegir el candidato que conserve mejor la identidad y cumpla las comprobaciones de privacidad, licencia y rendimiento. Evaluar primero la ruta más liviana y medir el peso final antes de decidir si los pesos se incluyen en la APK. El prototipo y su revisión avanzan por separado de la publicación comercial.
