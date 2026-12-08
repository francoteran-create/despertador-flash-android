# BIM BAM · Accesibilidad sonora y visual

Aplicación Android para ayudar a personas sordas e hipoacúsicas a percibir
sonidos del entorno, recibir avisos, usar alarmas y convertir voz en texto.
El reconocimiento de sonidos es probabilístico y NO sustituye dispositivos
certificados de seguridad ni servicios de emergencia.

## BIM BAM 4.62 · Apertura y juegos

Bloques de neón amplía el tablero y se juega tocando sus cuatro zonas. Viborita acelera cada diez puntos y muestra el nivel. La pista de la compilación privada acompaña el logo, la bienvenida, el menú y los juegos. [MASTER de la versión](docs/master-experiencia-4.62.md)

## BIM BAM 4.61 · Experiencia y rendimiento

Transcripción reutiliza el reconocedor entre frases y guarda la conversación por grupos. Se renovaron los controles de Bloques de neón y Viborita. La apertura agrega la frase BIM BAM sobre negro. [MASTER de la versión](docs/master-experiencia-4.61.md) · [Prueba de transcripción local](docs/sherpa-host-4.61.md)

## BIM BAM 4.60 · Audio de apertura

El audio del logo continúa por las pantallas de BIM BAM. Se puede apagar desde Ajustes. [MASTER de la versión](docs/master-audio-apertura-4.60.md)

## BIM BAM 4.59 · Identidad comercial

BIM BAM es la marca visible del proyecto AURORA. El logo oficial aparece en el inicio, la bienvenida y el icono de Android. VIBRÁ CONMIGO es el eslogan en castellano. VIBE WITH ME es el eslogan en inglés. [MASTER de la versión](docs/master-bim-bam-4.59.md)

## Hoja de ruta

[Avatar personal inteligente](docs/plan-avatar-personal.md) reúne el retiro del piloto, la revisión de los nombres del catálogo y la evaluación de un prototipo offline para crear avatares desde el perfil. El desarrollo experimental avanza por separado de la publicación comercial.

## AURORA 4.58 SLIM

El icono GESTO del inicio usa las acciones habilitadas en CONTROL GESTUAL. La captura visible termina al ejecutar una acción. Los 32 avatares conservan el arte y migran las selecciones existentes a sus nuevos nombres. El ZIP ARM64 incluye el MASTER y la comparativa de tamaño. [Notas de la beta](docs/master-slim-4.58.md)

## AURORA 4.43 · Señas experimentales offline

El Traductor de señas ofrece cámara, puntos de manos y cuerpo, y reconocimiento temporal entrenado por la propia persona. La beta incluye un modo personal para enseñar señas y letras. Los paquetes de lenguas y la traducción de frases requieren modelos y derechos adicionales. El texto se puede editar, leer con voz offline, copiar o compartir con confirmación. La auditoría de modelos y datos está en [Señas 4.43](docs/senas-4.43.md).

## AURORA 4.42 · Captura experimental y juegos

Escuchar sonidos permite probar una fuente de comunicación con altavoz. El
laboratorio compara fuentes, entrada real, procesamiento y distancia ingresada.
La evaluación física del alcance sigue pendiente. YAMNet y los perfiles locales
conservan su funcionamiento.

El sector Juegos reúne Bloques de neón, Tatetí y Viborita. El Truco queda
archivado en el commit 82c93b2, fuera de la APK activa.

## AURORA 4.39 · Gaming Experience

Juegos incorpora Truco argentino offline contra tres niveles de estrategia local.
La baraja se dibuja en vector. Hay partidas a 15 y 30, envido, Truco y Flor
opcional. En la variante elegida, Falta envido adopta el tramo de malas o
buenas. El rival recibe solo su mano y cartas públicas. Los subtítulos se
pueden ajustar y la voz local se suspende durante la escucha ambiental.

Bloques añade caída instantánea y fijación natural de 450 ms. Se completan
la ampliación de retrato, el CUD privado con PDF o imagen, la división visible
de Mostrador y la celebración anual de cuatro segundos.

## AURORA 4.38 · Neón y Juegos

La entrada muestra el mismo logo durante dos segundos y continúa con un saludo
local con avatar y nombre del perfil. La fecha de nacimiento puede quitarse
desde el perfil y el estado del CUD sigue siendo opcional y privado.
El menú Juegos ofrece Bloques de neón con escucha ambiental voluntaria mediante
el monitor YAMNet existente. El juego y su récord funcionan sin conexión.

## AURORA 4.37 · Global Clean Neon UX

El icono abre una entrada animada breve y después el menú. El onboarding
conserva la selección y el perfil existentes. Alarmas y temporizador siguen
entrando de forma directa a sus avisos. El mural principal se dibuja al tamaño
de pantalla, sin un bitmap HD adicional.

Transcripción presenta el avatar y el texto, con idiomas, traducción a pedido,
historial y diagnóstico en Opciones. Perfil, conversaciones guardadas, voz,
comunicación, SOS, música y otras herramientas usan paneles y encabezados
compartidos.

## AURORA 4.36 · Slim & Neon Experience

Escuchar sonidos presenta una onda de micrófono reutilizando el PCM de YAMNet,
ilustraciones vectoriales y controles de escucha en Compose. El menú de sonidos
mantiene historial, sensibilidad, avisos, registros y diagnóstico. La escucha
empieza cuando tocás Escuchar. El indicador de confianza no representa certeza.

Los 32 originales HD se conservan en `db8ed5d`. El APK incluye derivados
WebP de 720 × 900, calidad 94 con Sharp YUV, e idénticos IDs, encuadre y logo.
`scripts/avatar-derivatives.json` registra hashes, tamaño y comparación digital.
La tipografía Permanent Marker distribuida en el APK usa licencia Apache 2.0.

## AURORA 4.35 · Neon Experience

El selector usa `assets/neon/catalogo.json` y los 32 WebP en `avatares/`
como fuente de verdad. La APK incluye el logo fijo en `interfaz/logo_aurora.png`.
GitHub Actions verifica los bytes de los originales y publica la APK ARM64 y
el MASTER PDF en un único ZIP. Las maquetas y la demo no se empaquetan.

## AURORA 4.34 · Compose Pilot

La rama `aurora-4.34-compose-pilot` parte del commit auditado `7f8953c`.
El perfil usa Kotlin 2.1.10, Compose BOM 2025.02.00 y Material 3. La beta
`4.34-compose-pilot-beta` (versionCode 74) usa `com.despertadorflash.beta427`
y se distribuye para ARM64. El mínimo sigue siendo API 24.

El flujo de entrega está en [AGENTS.md](AGENTS.md). GitHub Actions publica un
solo ZIP con la APK completa y el MASTER PDF. Para ejecutar las pruebas
instrumentadas del perfil, conectá un dispositivo ARM64 de prueba y ejecutá
`gradle :app:connectedDebugAndroidTest` con Gradle 8.7 y JDK 17.

## Fuentes oficiales y estado

- Repositorio: francoteran-create/despertador-flash-android
- Rama estable de código: `main` (MASTER interna 4.0, versionCode 40).
- Rama de trabajo de precisión: `aurora-sense-precision-2026-11-10`
  (4.27-musica-haptica-beta, versionCode 67), revisión en PR #1.
- Referencia visual elegida por el usuario: APK AURORA 2.8 proporcionada
  en la conversacion. La pantalla inicial se restauro desde el codigo
  fuente historico del commit 1c0f41cbd9f44a798890afdfd23103db8d7ab9e9.
  Se elimino el personaje animado de versiones 3.x.
  PENDIENTE: verificacion visual y de interaccion en Galaxy S9+.
- CI: pruebas JUnit y compilación Android solo ARM64 (64 bits). El resultado se
  consulta en GitHub Actions por commit; no equivale a verificación física.
- Pruebas en Samsung Galaxy S9+, batería y clips reales: PENDIENTES.
- Evaluación de precisión, falsos positivos y omisiones: NO MEDIDA.

## Funciones representadas en el código

YAMNet local para sonido ambiental, escucha explícita de primer plano,
servicio de micrófono con notificación, categorías configurables de avisos,
alarmas y temporizadores, transcripción mediante SpeechRecognizer Android,
traducción ML Kit, registros locales y consulta de información registrada.
Ver `docs/AURORA_V1_CIERRE.md`: distingue código existente de pruebas reales.

En la rama 4.1: etiquetas conservadoras para timbre/puerta/golpes,
portazo, perro/ladridos, voz/conversación y música; normalización de
eventos simultáneos, antirrebote de confirmaciones y avisos opcionales
de voces. Ver `docs/AURORA_SENSE_PRECISION.md` y los tests JUnit.

## Modo de validacion de sonidos (opcional)
En Ajustes, activar "Evaluar detecciones con ACERTÓ / NO COINCIDE".
En la pantalla SONIDOS se puede marcar una etiqueta correcta o incorrecta,
y registrar manualmente sonidos que no fueron detectados. Las marcas
se muestran en el panel de prueba y NO crean archivos de sonido.
El analizador historico `scripts/evaluate_sound_feedback.py` sigue
disponible solo para evaluar antiguos TXT de prueba y NO calcula
tasas representativas de precision.
El script tiene tests en `scripts/tests/` ejecutados por GitHub Actions.

Las notificaciones de eventos simultaneos se identifican por etiqueta,
para que un timbre y unos golpes de puerta no se reemplacen dentro de
la misma categoria. Desactivar avisos retira solo esa categoria.

## Cambios 4.27 — SENTIR LA MÚSICA
- COMUNICAR incorpora Música Háptica: el usuario activa micrófono y
  AURORA analiza acentos de energía y graves en PCM para crear pulsos.
- Intensidad SUAVE, MEDIO o FUERTE, vibraciones breves y espaciadas.
- No guarda audio ni lo transmite. Se detiene al salir de la pantalla.
- Necesita prueba física en Galaxy S9+ y no interpreta melodías/notas.
- Ver `docs/AURORA_427_MUSICA_HAPTICA.md`.

## Cambios 4.26 — SOS a contacto de confianza
- COMUNICAR integra SOS: número de confianza guardado localmente,
  mensaje editable, vista previa y confirmación antes de abrir SMS.
- Casilla optativa para ubicación aproximada reciente. Sin posición
  reciente o permiso, se prepara el mensaje sin ubicación.
- Alternativa compartir mensaje en otra app. Envío nunca automático.
- No equivale a un servicio de emergencias ni garantiza recepción.
- Pendiente validación física en Samsung Galaxy S9+.

## Cambios 4.25 — Modo Mostrador corregido
- El usuario escribe abajo y su texto aparece ARRIBA para quien está enfrente (180°).
- El interlocutor habla; al activar ESCUCHAR RESPUESTA, el texto reconocido aparece ABAJO para quien escribe.
- Las respuestas escuchadas no reemplazan el mensaje que se muestra al interlocutor.
- Pruebas de regresión para ambos destinos; requiere validación física.

## Cambios 4.24 — Modo Mostrador
- COMUNICAR contiene pantalla 2 lados: mensaje para personal de frente
  rotado 180°, editor de respuesta y lectura en voz alta.
- Transcripción activada manualmente con Android SpeechRecognizer.
  No se guardan mensajes ni se escucha continuamente.
- Faltan ensayos físicos de teclado, rotación y micrófono en Galaxy S9+.
- MASTER incorpora instrucciones permanentes para continuar en otro chat.
- Ver `docs/AURORA_424_MODO_MOSTRADOR.md`.

## Cambios 4.23 — AURORA VOZ
- Desde COMUNICAR se escribe un mensaje y se genera archivo WAV local
  mediante Android TextToSpeech, con vista previa y frases rápidas.
- Permite compartir el audio por WhatsApp o por aplicaciones compatibles
  mediante FileProvider y Android ACTION_SEND con permisos temporarios.
- El usuario debe elegir el contacto y confirmar envío en la otra app.
- Requiere prueba física; no equivale a nota de voz nativa de WhatsApp.
- Ver `docs/AURORA_423_VOZ_WHATSAPP.md`.

## Cambios 4.22 — diagnóstico y avisos del teléfono
- El usuario informa no recibir notificaciones; **sin validación física**.
- SONIDOS ahora tiene botón de prueba sin micrófono y CONFIGURACIÓN
  permite revisar permisos, bloqueo de canal y último intento.
- Los avisos confirmados en primer plano usan un canal del teléfono
  separado de la función opcional de smartwatch.
- No se declara resuelta la detección hasta probar sonidos reales.
- Detalles: `docs/AURORA_422_DIAGNOSTICO_NOTIFICACIONES.md`.

## Cambios 4.21 — personajes más diferenciados
- Se refuerza la identidad visual de las dos variantes de la nube.
- Personaje alternativo incorpora ojos expresivos, accesorios
  y detalles gráficos violetas distintos del personaje urbano.
- Al seleccionar una variante aparece confirmación, se actualiza
  la descripción accesible y la opción persiste localmente.
- Sigue siendo una primera interpretación vectorial, NO una copia
  exacta de las imágenes de referencia. Falta validar en Samsung S9+.
- Ver `docs/AURORA_421_PERSONAJES_HERO.md`.

## Cambios 4.20 — HERO graffiti 2×2, dos nubes protagonistas
- Cuatro accesos en esquinas: Sonidos y Conversación arriba,
  Alarma y Comunicar abajo. Personaje central con brazos cruzados,
  auriculares y acentos violeta sobre negro.
- Tocar personaje central permite elegir entre una versión urbana
  y una variante con otra expresión. Preferencia se guarda localmente.
- Estética vectorial dibujada por código: todavía no reproduce con
  exactitud los diseños generados, requiere prueba visual S9+.
- Se preservan los módulos originales y la configuración.
- Ver `docs/AURORA_420_HERO_GRAFFITI.md`.

## Cambios 4.19 — portada HERO minimalista
- Pantalla inicial totalmente negra; nube blanca central con gesto
  tranquilo y cuatro botones con forma de nube a la izquierda:
  SONIDOS, CONVERSACIÓN, ALARMA y COMUNICAR.
- Se quitaron del inicio las tarjetas repetidas, el reloj decorativo
  y los paneles de transcripción. No se eliminaron funciones internas.
- Páginas secundarias SONIDOS, CONVERSACIÓN, ALARMA y COMUNICAR
  usan fondo negro. El estilo de todos los controles internos todavía
  necesita armonización visual y ensayo de accesibilidad.
- Ajustes quedan bajo un botón pequeño, discreto, arriba a la derecha.
- Ver `docs/AURORA_419_HERO_MINIMALISTA.md`. No validado en S9+.

## Cambios 4.18 — dibujos en notificaciones para Wear OS
- Notificaciones Android con ilustraciones monocromas de puerta,
  perro, bocina, música, gente hablando, sirena, llanto y teléfono.
- Los avisos confirmados del monitor se enriquecen sin duplicarse;
  la captura visible también puede enviar una notificación.
- Configuración incluye interruptor y prueba de puerta sin micrófono.
- Wear OS puede reflejar el aviso, pero **no se garantiza** dibujo
  en pantalla completa, vibración ni presentación en todos los relojes.
- No se ha instalado ni desarrollado todavía una app Wear OS dedicada.
- Ver `docs/AURORA_418_RELOJ_NOTIFICACIONES.md`.

## Cambios 4.17 — Nube negra estilo grafiti y dibujos
- Mascota vectorial Android Canvas, negra con líneas blancas y
  sombras grises, sin archivo GIF pesado ni red.
- Reacciona al estado de escucha y a la voz recibida; se detiene
  cuando el usuario detiene la captura.
- Tras una detección CONFIRMADA muestra pictogramas de puerta,
  perro, bocina, música, voces, sirena, llanto o teléfono.
- Respeta ahorro de batería y configuración de animaciones reducidas.
- Esta mejora es **solo del teléfono**: dibujos en relojes Wear OS,
  cobro USD 1/mes y lanzamiento público están pendientes.
- Detalles y pruebas físicas: `docs/AURORA_417_NUBE_Y_PICTOGRAMAS.md`.

## Cambios 4.16 — Chino simplificado e hindi más seis idiomas
- CONVERSACIÓN tiene listas desplegables de idioma hablado y destino,
  con español, inglés, portugués, francés, italiano, alemán, chino
  simplificado e hindi.
- El código usa etiquetas de voz Android y etiquetas de traducción
  ML Kit de un catálogo único con pruebas. Las preferencias de los
  primeros tres idiomas son compatibles con versiones anteriores.
- Sigue siendo traducción **solo a pedido**. El reconocimiento de voz
  depende del servicio Android disponible; no se garantiza transcripción
  en los ocho idiomas en un Galaxy S9+ sin ensayo físico.
- La interfaz principal no está traducida todavía. Notificaciones
  smartwatch, Play Billing a USD 1/mes y mascota reactiva quedan
  planificadas y NO deben anunciarse como implementadas.
- Detalles: `docs/AURORA_416_IDIOMAS_INTERNACIONALES.md`.

## Cambios 4.15 — Flash ambiental observable y desacoplado
- Cuando el monitor confirma un sonido de una categoría habilitada,
  el intento de LED ya no depende de publicar correctamente la notificación.
- Si la cámara rechaza encender el LED, ese intento no consume los
  12 segundos de descanso de la política de destellos.
- En Configuración aparece «CONSULTAR ÚLTIMO ESTADO DEL FLASH DE SONIDOS»,
  para ver permiso Cámara y el resultado del último intento sin registrar audio.
- El flash por sonidos sigue DESACTIVADO por defecto y las protecciones
  contra fotosensibilidad se conservan. No se garantiza su funcionamiento
  en todos los estados de Android o con la cámara ocupada.
- El flash LED de alarmas todavía depende de que Android abra la pantalla
  de alerta. Verificación con pantalla bloqueada: PENDIENTE en Galaxy S9+.
- Ver `docs/AURORA_415_DIAGNOSTICO_FLASH.md`. CI no sustituye prueba física.

## Cambios 4.14 — respuesta a bloqueos silenciosos de voz
- El `SpeechStallWatchdog` detecta cuando SpeechRecognizer deja de emitir
  callbacks sin devolver un error: 45 s esperando voz, 90 s durante voz sin
  avances y 18 s esperando el resultado final, comprobados cada 5 s.
- Cierra **el reconocedor antiguo antes de reiniciar**, conservando las
  frases finales ya registradas y sin abrir micrófonos simultáneos.
- La pantalla indica cuándo Android está reconectando y no está capturando.
  El diagnóstico cuenta los reinicios sin guardar audio ni palabras.
- Continúa la traducción **solo cuando el usuario la solicita**.
- Código con pruebas Java y regresiones Python, pero aún falta verificar
  conversaciones largas y consumo real en Galaxy S9+.
- La 4.14 tiene paquete propio `com.despertadorflash.beta414`: se prueba
  en paralelo, no importa datos de 4.13 ni debe escuchar simultáneamente.
  Ver `docs/AURORA_414_RESILIENCIA_VOZ.md`.

## Instalación de la beta y seguridad de los datos
La versión 4.27 BETA usa el paquete independiente
`com.despertadorflash.beta427`, nombre visible `AURORA 4.27 BETA`.
La app original es `com.despertadorflash`, y las betas previas
(4.2, 4.3, 4.4, 4.5, 4.6, 4.7, 4.8, 4.9, 4.10, 4.13, 4.14, 4.15, 4.16, 4.17 y 4.18) tienen identificadores distintos. Se instala en paralelo
**sin desinstalar las anteriores**, y NO migra sus alarmas o datos de
forma automatica. No mantener dos escuchas de microfono activas ni
activar alarmas duplicadas.

No ejecutar ambos detectores de microfono a la vez: detener la escucha
en la AURORA original antes de probar la beta (Android puede bloquear
el acceso simultaneo al microfono).

Instrucciones de esta beta: `docs/AURORA_413_LABORATORIO_SONIDOS.md`, `docs/AURORA_412_ALERTAS_SIN_DUPLICADOS.md`, `docs/AURORA_411_RECUPERACION_CONFIABILIDAD.md`, `docs/AURORA_410_ICONO_ONDA_TRADUCCION.md`, `docs/AURORA_49_VISUALIZACION_HORIZONTAL.md`, `docs/AURORA_48_COLA_BILINGUE.md`, `docs/AURORA_47_TRADUCCION_AUTOMATICA.md`, `docs/AURORA_46_AVISOS_SONOROS.md` y `docs/AURORA_45_SONIDOS_30.md`. Diagnóstico de voz y traducción: `docs/AURORA_44_DIAGNOSTICO_REAL.md`.

La beta tiene firma de desarrollo efimera. Puede no actualizar otra
beta ya instalada con firma distinta: exportar primero alarmas y
registros de la beta anterior. **No desinstalar la AURORA original.**
La beta 4.27 no restaura por si sola la informacion de una AURORA 2.8
anterior: el exportador nuevo solo existe en las versiones que lo
incorporan. La copia nueva de configuracion no contiene datos privados
de perfil ni historiales.

En 4.6, el respaldo de preferencias es V2: incluye vibración y flash de sonidos. Sigue aceptando copias V1 de betas anteriores sin activar flash involuntariamente.

En AJUSTES aparecen los botones `GUARDAR ALARMAS Y AJUSTES EN UN
ARCHIVO` y `RESTAURAR ALARMAS Y AJUSTES`. Exportan/importan un TXT
con checksum SHA-256 y valores restringidos a alarmas, preferencias de
vibracion/flash y avisos. No incluye sesiones, perfil ni audio. La
importacion solicita confirmacion y reprograma las alarmas. El checksum
detecta corrupcion, **no autentica al emisor del archivo**.

En CONVERSACIONES GUARDADAS, elegir una carpeta del telefono y tocar
`RESPALDAR Y VERIFICAR CONVERSACIONES`. Unicamente las conversaciones
se respaldan por TXT, con hash verificado. Se conservan antiguos archivos
SONIDOS de otras versiones sin borrarlos: pueden verse activando
`Mostrar archivos antiguos de sonidos`. No se crean nuevos archivos de sonidos.

La beta 4.27 sigue siendo una version de PRUEBA, no un lanzamiento para
Play Store; hacen falta validacion en Galaxy S9+ y sonidos reales.

## Correcciones criticas 4.3: escucha y traduccion
- La pantalla SONIDOS muestra hasta cuatro hipotesis de sonido recientes,
  actualiza cuando cambia el entorno y limpia resultados vencidos a los
  3,5 segundos. El historial solo agrega sonidos confirmados.
- Ambos detectores YAMNet examinan hasta 40 categorias con umbral inicial
  reducido. El clasificador no se limita a una sola clase dominante.
- Si falla el micrófono o el clasificador, se liberan recursos y se
  permitían hasta tres reconexiones con backoff en aquella versión (4.11: cinco). La interfaz o notificacion
  indica RECONECTANDO y no da a entender que protege durante ese lapso.
  Tras errores persistentes informa claramente ESCUCHA DETENIDA.
- En CONVERSACION, la transcripcion y la TRADUCCION son dos paneles
  independientes. El usuario elige Espanol, Ingles o Portugues de destino.
  Puede traducir una frase final o parcial reconocida, con estado de
  descarga del modelo, progreso y errores visibles. La primera descarga
  de ML Kit puede requerir Internet.
- Se corrigieron resumenes de sonidos y consultas de conversaciones
  que buscaban el formato de registros antiguo y podian devolver vacío.
- Si no se eligio carpeta externa, guardar el historial interno NO
  genera un falso mensaje de error de copia.
- La pausa entre sesiones de Android SpeechRecognizer aumenta; aun puede
  haber cortes propios del servicio de Android, que no es una escucha
  ininterrumpida garantizada.

Detalles tecnicos y plan de prueba: `docs/AURORA_43_CORRECCIONES.md`.

## Correcciones y prueba de diagnóstico 4.4
- **Hallazgo técnico:** faltaba `android.permission.INTERNET` en el
  manifest de 4.3. Agregados INTERNET y ACCESS_NETWORK_STATE para
  descarga inicial de modelos ML Kit y proveedores de voz con red.
  GitHub Actions inspecciona ambos permisos en las APK compiladas.
- SONIDOS prueba bloques de entrada de 500 ms (antes 1 segundo) y
  muestra eventos breves antes que música/viento/agua del ambiente.
  No significa que YAMNet separe toda mezcla de sonidos.
- `SoundCaptureTelemetry`: estados de muestreo, respuestas del modelo,
  tiempo desde la última respuesta y recuperaciones, sin grabar sonido.
  Botón **COPIAR DIAGNÓSTICO (SIN AUDIO)**. También incluye código de
  error SpeechRecognizer, cantidad de frases parciales/finales y
  categoría de error ML Kit, sin guardar frases ni audio.
- CONVERSACIÓN permite escribir un texto de prueba y traducirlo
  SIN depender del micrófono. Se desplaza a la traducción al tocar
  el botón y avisa si no responde tras 30 segundos.
- Se limita la vista de historial a 90 elementos para evitar que
  una pantalla larguísima degrade la escucha; el archivo de sesión
  tiene su propia conservación de registros.
- **Limitación técnica real:** Android SpeechRecognizer no garantiza
  transcripción continua. Según el proveedor Android, puede usar
  procesamiento remoto. AURORA no guarda audio, pero ese servicio
  externo puede procesarlo. Para transcripción continua de verdad
  hace falta evaluar otro motor, no prometerlo por estas correcciones.
- **Prueba recomendada**: escribir "Buenos días, ¿cómo estás?"
  con idioma origen español y destino inglés; si traduce, el fallo
  de voz está antes de ML Kit. Si no traduce, copiar diagnóstico.
  En SONIDOS observar que suban los contadores de respuestas IA.

Ver documentación: `docs/AURORA_44_DIAGNOSTICO_REAL.md`.

## Cambios 4.5 — sonido con lista de 30, conversaciones con archivos
- Los sonidos confirmados por YAMNet, tanto en pantalla como en el
  servicio de escucha continua, pasan a `RecentSoundEvents`:
  **30 eventos como máximo, más reciente primero**, fecha/hora,
  sin archivos TXT ni PDF de sonidos. Cada nueva detección desplaza
  el evento más antiguo al completar 30.
- La lista está dentro de AURORA y puede borrarse con confirmación;
  la acción NO modifica transcripciones ni alarmas.
- Los eventos se limitan mediante `SoundTimeline` con JUnit
  que comprueba 31+ eventos, simultaneidad, orden y control de tamaños.
- Los botones opcionales de validación `ACERTÓ/NO COINCIDE` se
  muestran aparte, sin contar como nuevos eventos detectados ni crear TXT.
- La consulta del asistente usa la lista de 30; ya no busca los
  sonidos en antiguos archivos.
- `RecordsActivity` se centra en **CONVERSACIONES GUARDADAS**;
  ofrece un selector para ver archivos de sonido de betas anteriores,
  sin eliminarlos. Respaldos masivos solo de conversaciones.
- La transcripción sigue guardándose al detener o salir,
  con opción de releer y exportar. El reconocimiento continuo
  de voz sigue limitado por Android SpeechRecognizer.
- La interfaz visual histórica 2.8 no se reemplazó con la
  mascota experimental; las ideas de diseño espacial quedaron para futuro.

Especificación completa: `docs/AURORA_45_SONIDOS_30.md`.

## Mejoras 4.6 — vibración y flash por sonidos confirmados
- **SONIDOS en pantalla:** avisos de vibración al confirmar una categoría
  habilitada. El sonido queda visible en la lista de 30 incluso sin aviso.
- **Escucha en segundo plano:** las notificaciones de Android siguen
  realizando la vibración, sin duplicar la vibración desde la app.
- **Flash LED opcional:** desactivado de fábrica. Requiere permiso de
  Cámara y confirmación informada sobre fotosensibilidad; se detiene
  al finalizar la escucha. Máximo 2,6 s por aviso, con enfriamiento
  de 12 s entre flashes para no parpadear continuamente.
- Una nueva clase `SoundFeedbackPolicy` evita avisos por múltiples
  clasificaciones seguidas; `SoundEventFeedback` controla vibración
  y linterna. Incluye pruebas JUnit.
- **Prueba sin micrófono** en Ajustes para verificar vibración/flash sin
  añadir un evento falso a la lista de sonidos.
- No se tocaron las alarmas ni la estética principal 2.8.
- **Faltan pruebas físicas** del flash y vibración en el Galaxy S9+.

Detalles y protocolo: `docs/AURORA_46_AVISOS_SONOROS.md`.

## Histórico 4.7 — traducción automática (reemplazada por traducción a pedido en 4.10)
- Dos paneles juntos: **LO QUE SE DIJO · ORIGINAL** y
  **TRADUCCIÓN AUTOMÁTICA**, con texto traducido grande.
- El idioma de la conversación y el de destino se eligen arriba.
  No se permite elegir un mismo idioma para ambos.
- Cada resultado final de Android SpeechRecognizer comienza la
  traducción con ML Kit automáticamente, sin tocar un botón.
  Los parciales aún se transcriben hasta que Android cierra la frase.
- Se reutiliza un cliente de traducción por par de idiomas y se
  descartan respuestas antiguas. La primera descarga de modelos
  puede necesitar Internet; los fallos se muestran claramente.
- El inicio de AURORA lleva al módulo único desde
  **ABRIR TRADUCTOR**; desaparece el flujo independiente
  de transcripción inmediata sin traducción de la portada.
- Los controles de diagnóstico y prueba escrita quedan apartados.
  **REINTENTAR TRADUCCIÓN** sigue disponible solo para fallas.
- Se conserva el guardado de conversaciones (frases originales),
  la lista de 30 sonidos sin archivos y los avisos de 4.6.
- No se promete traducción palabra por palabra o voz continua
  hasta evaluar un motor nuevo y medir comportamiento en S9+.

Detalles: `docs/AURORA_47_TRADUCCION_AUTOMATICA.md`.

## Mejora 4.8: cola de traducciones y registros bilingües
- Se procesan frases finales por orden con `TranslationWorkQueue`,
  de capacidad máxima 64. Una frase nueva no hace que el resultado
  de una anterior se descarte silenciosamente.
- Toda frase original sigue escribiéndose en la conversación.
  Las traducciones que alcanzan a completarse antes de DETENER
  se agregan a ese mismo historial, referenciando su original.
- Errores, tiempos agotados o cola llena se distinguen de
  traducciones exitosas. No se promete un traductor continuo
  palabra por palabra ni recuperar traducciones pendientes
  después de cerrar la sesión.
- Las pruebas JUnit cubren orden, saturación y cancelación;
  los contratos Python comprueban integración al recibir
  frases finales.
- El código de la estética futura no se introdujo ni se cambió
  la rama `main` estable.

Detalles: `docs/AURORA_48_COLA_BILINGUE.md`.

## NUEVO 4.13: mediciones manuales reales por tipo de sonido
- El MODO DE VALIDACIÓN optativo ya no pierde las respuestas:
  guarda **ACERTÓ / NO COINCIDE / NO DETECTÓ** por grupo.
- Grupos de prueba: timbres, puertas/golpes, mascotas,
  bocinas/tránsito, sirenas, voces, llanto y otros.
- SONIDOS permite evaluar hasta cinco detecciones recientes
  sin que cada nueva pregunta reemplace la anterior.
- CONFIGURACIÓN muestra un panel local con conteos,
  coincidencia entre alertas evaluadas y cobertura de
  pruebas marcadas. Se puede copiar el informe o borrar
  solo sus estadísticas con confirmación.
- Los resultados se guardan en preferencias privadas,
  con límites de tamaño. No guardan audios, conversaciones,
  ubicación, nombres, momentos concretos ni archivos TXT.
- Los porcentajes **no son precisión científica**:
  miden solo los ejemplos que una persona marcó.
  La precisión acústica real sigue pendiente de pruebas
  controladas con el Galaxy S9+.
- Incluye JUnit para los conteos y regresiones Python
  de integración, privacidad y opt-in.
- Se conserva la 4.12 (avisos redundantes), la 4.11
  (reconexiones), traducción voluntaria y horizontal negro.

Guía: `docs/AURORA_413_LABORATORIO_SONIDOS.md`.

## NUEVO 4.12: menos avisos repetidos y etiquetas más prudentes
- `SoundEventFamily` agrupa solo hipótesis equivalentes para
  evitar dobles alertas de PERRO/LADRIDO, PUERTA/PORTAZO
  y VOZ/CONVERSACIÓN dentro de la misma ventana de 15 segundos.
- NO mezcla TIMBRE con PORTAZO, ni TIMBRE con GOLPES,
  ni BOCINA con VEHÍCULO. Son eventos distintos.
- Las etiquetas genéricas PERRO, PUERTA O CAJÓN, VEHÍCULO
  y VOZ HUMANA requieren dos observaciones independientes
  incluso si una sola puntuación fue alta.
- Se corrigieron falsos mapeos semánticos: el instrumento
  French horn no es una bocina; "cat" no se infiere de
  fragmentos de palabras inglesas que no significan gato.
- Nuevas pruebas JUnit verifican duplicados, umbrales,
  cooldown, separación de eventos y etiquetas en castellano.
- El detector todavía NO está calibrado con un corpus real:
  sin pruebas físicas no podemos afirmar un porcentaje
  medido de mejora de precisión.

Guía: `docs/AURORA_412_ALERTAS_SIN_DUPLICADOS.md`.

## NUEVO 4.11: más resistencia real de escucha
- VOZ: después de fallas temporales, Android SpeechRecognizer
  se vuelve a iniciar con tiempos de espera graduales hasta 30 s.
  La app ya no abandona la transcripción simplemente por
  acumular seis errores temporales. Los errores de permiso e
  idioma se siguen tratando como fallos no recuperables solos.
- SONIDOS: hasta **5 reconexiones escalonadas** antes de mostrar
  que el detector se detuvo, en vez de 3. No se confunden
  callbacks viejos de YAMNet con detecciones nuevas.
- Al detener la escucha de fondo se descartan también eventos
  que permanecían esperando en la cola de procesamiento.
- Se añadieron tests unitarios Java y contratos Python de
  recuperación, límites y no traducción automática.
- **No se afirma mayor precisión acústica en porcentaje**:
  hay que medirla con sonidos y dispositivos reales.
- Se conserva el icono del celular con flechas, el horizontal
  negro minimalista, el zigzag luminoso real y la traducción
  manual de la 4.10.

Detalles: `docs/AURORA_411_RECUPERACION_CONFIABILIDAD.md`.

## NUEVO 4.10: pantalla negra minimalista y traducción a pedido
- El acceso al horizontal es exclusivamente el **ícono de celular
  con dos flechas (una arriba y otra abajo)**, no un botón largo.
- En horizontal se eliminó la cabecera y el botón grande DETENER:
  fondo negro completo y **una flechita pequeña para VOLVER**.
  VOLVER no corta la escucha. Para detener y guardar se vuelve a
  vertical y se toca DETENER.
- CONVERSACIÓN presenta las palabras blancas grandes sobre negro.
  La traducción **NO se ejecuta automáticamente**: solo al
  tocar TRADUCIR ÚLTIMA FRASE. Si se pidió una traducción,
  podrá mostrarse también sobre el negro horizontal.
- SONIDOS reemplaza las barras por **una onda continua zigzag
  multicolor y luminosa**, alimentada por muestras firmadas
  REALES del mismo micrófono de YAMNet. El brillo y los picos
  aumentan con sonidos fuertes; se conserva la descripción.
- No se agrega una segunda captura ni se guardan audios;
  los 30 eventos ambientales continúan en lista local.
- Pruebas automatizadas comprueban la voluntariedad de la
  traducción, la onda real y la ausencia de segundo micrófono.
- Continúan pendientes pruebas físicas en Galaxy S9+.

Guía específica: `docs/AURORA_410_ICONO_ONDA_TRADUCCION.md`.

## Histórico 4.9: vistas horizontales originales (reemplazadas en 4.10)
- En CONVERSACIÓN, el botón **VISTA HORIZONTAL** abre sobre la
  misma pantalla una vista negra a lo ancho del S9+ con texto
  blanco grande: lo hablado y la traducción automática.
- En SONIDOS, el mismo botón abre un espectro de **32 bandas
  multicolores luminosas**. Se alimenta del audio PCM real
  que ya analiza YAMNet. Un sonido más fuerte aumenta las
  barras, sin simular niveles desde la confianza de IA.
- La descripción del sonido permanece visible debajo.
- **VOLVER** sale de la vista horizontal y regresa a vertical
  sin finalizar la conversación ni perder el micrófono.
- **DETENER Y GUARDAR** cierra el micrófono y finaliza el
  registro; las frases guardadas se pueden releer. Para
  seguridad, salir de la Activity también finaliza el registro,
  y se escriben frases incrementalmente para resistir fallos.
- Se maneja el cambio de orientación dentro de una sola
  Activity para no reiniciar por rotación.
- Ninguna de estas vistas abre otro micrófono ni registra
  audio adicional. No son medidores de decibelios calibrados.
- Pruebas unitarias: silencio, intensidad, grave/agudo,
  más contratos de rotación y vistas en vivo. Los aspectos
  físicos siguen **PENDIENTES de prueba en Galaxy S9+**.

Guía técnica: `docs/AURORA_49_VISUALIZACION_HORIZONTAL.md`.

## Entrega vigente: EXACTAMENTE DOS ARCHIVOS
El workflow `.github/workflows/android-apk.yml` verifica primero
las pruebas automatizadas, luego compila **solo arm64-v8a**.
En entregas marcadas `[DELIVERY]` o ejecuciones manuales
publica exactamente:
1. `AURORA_4_13_ARM64.apk`: un instalador 64 bits para el Galaxy S9+.
2. `AURORA_4_13_MASTER_ESTADO_Y_PLAN.pdf`: estado compilado,
   verificado en CI, pendiente de prueba física y plan futuro.

**No entregamos ZIP de fuentes ni APK de 32 bits**. El historial
del código, la rama y los commits están en GitHub. GitHub Actions
puede envolver ambos archivos en un ZIP de descarga externo, pero
dentro solo hay los dos documentos previstos.

La firma es DEBUG y requiere pruebas reales antes de uso de producción.

## Cómo probar AURORA 4.13
Instalar `AURORA 4.13 BETA` en paralelo. Iniciar CONVERSACIÓN:
ver texto en vivo y confirmar que NO traduce solo. Tocar TRADUCIR
ÚLTIMA FRASE solo cuando se necesite. Pulsar el icono de celular
con flechas para abrir la pantalla negra horizontal y volver con
una flecha pequeña sin cortar. En SONIDOS, verificar el zigzag
multicolor real con sonidos fuertes y suaves. Detener desde vertical
y abrir CONVERSACIONES GUARDADAS.
Si falla, usar COPIAR DIAGNÓSTICO SIN AUDIO. Los tiempos de
respuesta y la tasa de error en Samsung Galaxy S9+ aún no
fueron medidos.

## Cierre del bloque SONIDOS 30 — beta 4.5
La implementacion de sonidos esta consolidada en el codigo, con
tests automatizados de orden, limite, simultaneidad y separacion
de archivos. Los sonidos nuevos se almacenan solo como los
30 eventos de la lista dentro de la app; las conversaciones
se siguen guardando en TXT para releerlas. El guardado de eventos
de sonidos no crea documentos. Los antiguos TXT se preservan.

**Aún pendiente:** probar en Galaxy S9+ la interfaz y eventos
reales, vibracion/flash, el comportamiento en segundo plano,
consumo de bateria y traduccion. La beta no se fusiona a main.

## Estado de entrega 4.6
Se incluye el modulo de alertas vibracion/flash opcional que se
activa por los eventos confirmados, sin grabar audio.
Se preserva la lista local de 30 sonidos y el guardado de
conversaciones. La app 4.6 usa `com.despertadorflash.beta46`.
Verificar CI y pruebas de Galaxy S9+ antes de declararla estable.

## Bloque de entrega 4.6 consolidado
Código de alertas físicas, pruebas de confirmación/repetición,
conservación de 30 sonidos, transcripciones y respaldo de ajustes V2
con lectura de V1 quedan documentados en esta rama.

**No aprobado como versión estable:** faltan pruebas físicas de
Galaxy S9+, precisión del detector, vibración/linterna bajo permisos
reales y continuidad de transcripción/traducción.

## Estado de cierre de AURORA 4.7
La pantalla de conversacion incluye original y traduccion automatica
en tarjetas contiguas. Cada frase final de SpeechRecognizer se traduce
sin pedir una accion extra; ML Kit conserva el traductor por par de idiomas
y evita mostrar respuestas viejas. Inicio abre directamente este modulo.
Los textos originales de conversacion se guardan; los sonidos se limitan
a una lista interna de 30 eventos sin nuevos TXT ni PDF.

No se afirma que funcione con precision real sin comprobarlo en un
Galaxy S9+; los modelos de idioma pueden necesitar Internet al principio.
Las betas anteriores y el MASTER 4.0 de main no se sustituyen.

## Punto de continuidad de la entrega 4.8
Este commit marca el cierre técnico del bloque de cola de traducciones
y la primera entrega simplificada con **únicamente una APK de 64 bits
y un MASTER PDF**. Las pruebas automatizadas pueden verificar el build,
pero las funciones físicas aún necesitan pruebas Galaxy S9+.

## Histórico: estado consolidado de la entrega 4.9
- Vista horizontal en CONVERSACIÓN: fondo negro, letras blancas,
  original y traducción en grande, sin detener al entrar/salir.
- Vista horizontal en SONIDOS: espectro FFT real de 32 bandas
  multicolor y descripción visible, desde el mismo micrófono YAMNet.
- Botón DETENER Y GUARDAR cierra conversación y su historial.
  Android también cierra por seguridad si se abandona la Activity.
- No hay segundo micrófono ni registros de audio; la lista de 30
  sonidos y el historial de conversaciones conservan su estructura.
- Redibujado del espectro pausado cuando no está visible, para
  evitar consumo de CPU y batería sin utilidad.
- Pendientes pruebas físicas en Samsung S9+: orientación, continuidad,
  legibilidad, respuesta de barras e historial tras detener.
- Entrega exclusivamente APK ARM64 y MASTER PDF desde el mismo commit.

## Continuidad histórica 4.10
La próxima tarea es validar en Galaxy S9+ el ícono celular con dos
flechas, la vuelta con botón discreto, el zigzag neón en silencio/
sonido fuerte, y la traducción solo por petición. Código y pruebas
están en esta rama beta y la estabilidad de `main` no se altera.

## Verificación necesaria antes de declarar estable
AURORA 4.10 compila con tests de origen firmado del zigzag,
interfaz de rotación y ausencia de traducción automática.
Hay que corroborar físicamente en S9+ que el giro no detenga,
que el botón chico vuelva a vertical y que DETENER guarde
la conversación desde la pantalla normal.

## Estado de 4.11 y tareas siguientes
Código mejorado: reintentos de transcripción sin agotamiento por
errores temporales, cinco reintentos de sonidos y descarte de
detecciones antiguas al reconectar. Las pruebas de GitHub Actions
son automatizadas; la precisión real en Galaxy S9+ sigue sin medirse.
Mantener la rama main estable intacta mientras no se valide la beta.

## Continuidad de la beta 4.12
Lo nuevo es la reducción de notificaciones duplicadas entre
hipótesis equivalentes, confirmación reforzada para etiquetas
genéricas y corrección de mapeos semánticos. Lo ya existente
(escucha con reconexión, traducción manual, pantalla negra
horizontal, zigzag de audio real, 30 sonidos) se conserva.
CI sólo verifica compilación y pruebas deterministas; falta
medir sensibilidad y falsos positivos con ejemplos en el S9+.

## Continuidad 4.13
La novedad es el panel de evaluaciones manuales guardadas sin audio
para detectar aciertos, falsas alertas y omisiones por categoría.
La próxima mejora debe usar casos reales probados en el S9+ para
ajustar umbrales, sin declarar porcentajes científicos basados en
pocos ejemplos. `main` sigue estable, PR en borrador.

## Retomar desde otro chat
Buscar en GitHub la rama `aurora-sense-precision-2026-11-10`
y el último commit verificado por CI. Consultar el MASTER PDF de
esa revisión, `docs/AURORA_48_COLA_BILINGUE.md` y los registros
de GitHub Actions. No suponer que CI prueba la precisión real
en un teléfono ni que la estética futura ya se implementó.

