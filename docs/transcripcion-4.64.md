# BIM BAM · Transcripción para la 4.64

Base de trabajo `8c2ccfeaac466e9627f2744fb87566feab0908e9`. Esta propuesta se suma al cambio de sonidos y conserva la versión de distribución, los permisos, la firma y el servicio de voz de Android.

## Qué se puede comprobar

- La pantalla conserva las ocho últimas intervenciones y una línea provisional. Cada revisión del proveedor sustituye la provisional, incluso si es más corta. Un resultado vacío no borra la última hipótesis útil. Se mantiene el orden del proveedor al elegir la primera alternativa con texto entre las solicitadas.
- Al detener, cambiar de idioma, agotar la espera o recibir un error, el texto pendiente se identifica una sola vez como PARCIAL. Dos frases finales iguales en turnos distintos se conservan. El límite visual no cambia el historial.
- Los avisos tardíos del oyente anterior se descartan. Traducir sigue siendo manual y toma la frase visible más reciente. Se ocultan traducciones desactualizadas si cambia el original.
- El diagnóstico reinicia los contadores por sesión e incluye el idioma y el número de parciales sin confirmar. No incluye frases reconocidas.

## Prueba voluntaria en español de Argentina

En Transcripción → Opciones → Probar voz en español, pulsar Empezar. Se cierra la conversación activa antes de usar el micrófono para la prueba. La prueba no se incorpora al historial ni se traduce. Se puede detener, cerrar o repetir. La conversación se reanuda manualmente. Se usa el proveedor de Android, que puede requerir conexión.

Una persona lee la frase indicada. Se comparan nueve palabras por distancia de edición con alineación, ignorando puntuación y mayúsculas y conservando tildes y ñ. El informe muestra palabras omitidas, agregadas o cambiadas frente al texto de referencia. Si la persona lee otra cosa, el resultado también refleja esa diferencia. La prueba no entrena al reconocedor ni estima la precisión general.

## Verificación y límites

En computadora pasaron 107 pruebas Python y 25 pruebas de lógica Java, entre ellas ocho nuevas de transcripción y comparación de palabras. Se usó OpenJDK 21 con fuente y destino 17 y un ejecutor local para las aserciones JUnit empleadas. También se simularon las devoluciones de los métodos de la actividad con dependencias de Android sustituidas. Se cubrieron respuestas duplicadas y tardías, silencio, final vacío, caída de conexión, recuperación y falta de permiso.

Quedan pendientes compilación Gradle, prueba Compose añadida, TalkBack, texto grande, rotación y validación física en el Galaxy S9+ con Android 10. Comparar en silencio y con ruido, con voces distintas. Verificar que una pausa normal no borre lo anterior, que no se guarde la prueba y que el micrófono se libere al salir. No se midió la tasa de error con voz real ni se cambió el modelo acústico.
