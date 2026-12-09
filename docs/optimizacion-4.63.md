# Auditoría de peso y decisiones de la 4.63 privada

Se midió la APK estable 106 exacta. Pesa 93.958.826 bytes. El objetivo de 80 MB exige reducir 13.958.826 bytes. Sus mayores entradas son Holistic Landmarker (13.683.609 bytes), Gesture Recognizer (8.373.440), los JNI de MediaPipe Vision y Audio (7.626.612 y 7.597.416), el JNI de ML Kit Translate (7.213.912) y el DEX principal (6.096.347). El MP3 original pesa 2.897.128 bytes.

La auditoría comprobó SHA-256 de todas las entradas mayores de 64 KiB. No encontró copias completas byte por byte entre ellas. Gradle resuelve una única aparición de las dependencias transitivas marcadas como repetidas. Vision y Audio conservan sus motores JNI distintos. Tasks Core se incorpora una sola vez mediante el AAR local sin registro remoto. LiteRT, ML Kit, CameraX, Compose y protobuf se mantienen mientras sus rutas activas o las garantías de compatibilidad dependan de ellos.

Los modelos oficiales de MediaPipe ya usan pesos FP16 y el paquete de gestos comparte los pesos de manos con el detector reconstruido. Se mantienen los pesos y su SHA-256. Una cuantización adicional requeriría contrastar precisión, latencia y comportamiento offline con un conjunto etiquetado. No se dispone de esa evidencia para incorporarla a la entrega.

Se probó la recodificación WebP sin pérdida de todos los WebP de arte neón mediante Pillow, método 6, comparando píxeles RGBA decodificados. Ningún archivo mejoró de tamaño. Se conservaron los originales procesados, las dimensiones, las animaciones y la marca.

Se revisó el almacén de paquetes de señas. Ya admite descarga opcional, verificación de origen y caché. El alfabeto y los modelos integrados siguen disponibles offline. Separarlos en módulos descargables cambiaría la disponibilidad tras una instalación sin red. La entrega los incluye. Los paquetes de ML Kit que requieren descarga inicial mantienen su comportamiento anterior.

La cámara de gestos del menú mantiene solo el último cuadro, limita el análisis a un intervalo mínimo de 125 ms (185 ms con ahorro de batería) y omite el mapeo de posiciones para una superposición que el menú no usa. Desde API 29 detiene la sesión ante temperatura severa. El ahorro real requiere medición en dispositivo.

Como experimento aparte se aplicó DEFLATE nivel 9 a los contenedores de Holistic Landmarker, Gesture Recognizer y YAMNet. La simulación pasó de 26.183.859 a 20.316.896 bytes. Estos motores abren los recursos como activos del APK. Cambiar la carga a descompresión en memoria o a una copia temporal requiere validar arranque, RAM y funcionamiento offline en ARM64. Se mantuvieron los activos almacenados y sus bytes originales.

## Experimentos de compilación

Se generaron dos APK privadas ARM64 en Gradle 8.7 con JDK 17. Se eliminaron los huecos del empaquetado incremental con zipalign y se firmaron con el almacén existente para comparar el tamaño real. Ambas superaron la verificación estática de firma, paquete, ABI y actualización frente a 106.

| Variante experimental | Bytes normalizados |
| --- | ---: |
| R8, con reducción de recursos desactivada | 85.518.817 |
| R8 más reducción de recursos | 85.085.330 |

R8 redujo el total comprimido de entradas DEX de 14.294.351 a 5.848.226 bytes. La reducción de recursos aportó otros 433.487 bytes de ahorro frente al experimento R8 equivalente. Estas variantes quedan fuera de la entrega. Su funcionamiento con JNI, SDK de cámara, modelos, recursos de acceso dinámico y funciones offline requiere pruebas de ejecución en Android ARM64. Ninguna alcanzó por sí sola el objetivo de 80 MB.

Se detectaron 1.141.997 bytes de espacio vacío entre entradas DEX en el empaquetado incremental normal. El APK de entrega se regeneró con un estado limpio de empaquetado. Se verificaron los mismos contenidos de aplicación antes y después, además de los 73 activos y las nueve bibliotecas que coinciden con la 106.
