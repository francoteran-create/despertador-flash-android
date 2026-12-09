#!/usr/bin/env python3
"""Package the verified ARM64 APK and current MASTER PDF in one ZIP."""
from __future__ import annotations

import argparse
from datetime import datetime
from zoneinfo import ZoneInfo
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
from tempfile import TemporaryDirectory
from xml.etree import ElementTree
from zipfile import ZIP_DEFLATED, ZipFile
from xml.sax.saxutils import escape

from apk_slim_report import comparison, write_entry_comparison
from apk_signing import verify_clean_install_package, verify_expected_signer, verify_update
from pack_shared_hand_model import shared_weights
from reportlab.lib import colors
from reportlab.lib.enums import TA_LEFT
from reportlab.lib.pagesizes import A4
from reportlab.lib.styles import ParagraphStyle, getSampleStyleSheet
from reportlab.lib.units import mm
from reportlab.platypus import (
    KeepTogether, PageBreak, Paragraph, SimpleDocTemplate,
    Spacer, Table, TableStyle
)

ROOT=Path(__file__).resolve().parents[1]
OUT=ROOT/"dist"
REPO="francoteran-create/despertador-flash-android"
BASE_BRANCH="aurora-4.43-sign-intelligence"
BASE_APK_BYTES=143562983
AUDITED_BRANCH="aurora-sense-precision-2026-11-10"

def git(*args):
    return subprocess.check_output(["git",*args],cwd=ROOT,text=True).strip()

def paragraph(txt,style):
    return Paragraph(escape(txt),style)

def create_master(path: Path, commit: str, branch: str, version: str, apk: Path, evidence: str,
                  signer: str, private: bool) -> None:
    styles=getSampleStyleSheet()
    dark=colors.HexColor("#142237")
    accent=colors.HexColor("#18758A")
    gold=colors.HexColor("#A78543")
    grey=colors.HexColor("#526071")
    styles.add(ParagraphStyle(
        name="AuroraTitle",fontName="Helvetica-Bold",
        fontSize=22,leading=27,textColor=dark,spaceAfter=8))
    styles.add(ParagraphStyle(
        name="AuroraHead",fontName="Helvetica-Bold",
        fontSize=11.5,leading=14.5,textColor=accent,spaceBefore=7,spaceAfter=3.5))
    styles.add(ParagraphStyle(
        name="AuroraBody",fontName="Helvetica",
        fontSize=8.7,leading=11.3,textColor=dark,spaceAfter=2.6))
    styles.add(ParagraphStyle(
        name="AuroraSmall",fontName="Helvetica",
        fontSize=8,leading=12,textColor=grey,spaceAfter=5))
    h=styles["AuroraHead"];body=styles["AuroraBody"];small=styles["AuroraSmall"]
    story=[
        paragraph("BIM BAM | MASTER DE CONTINUIDAD",styles["AuroraTitle"]),
        paragraph("Beta 4.63 · Optimization Experience",small),
        Spacer(1,4),
    ]
    def head(text):story.append(paragraph(text,h))
    def add(text):story.append(paragraph(text,body))
    def item(name,desc):
        story.append(paragraph("- "+name+": "+desc,body))
    rows=[
        ("Versión compilada",version),
        ("Paquete independiente","com.despertadorflash.beta427"),
        ("Repositorio",REPO),
        ("Rama de trabajo",branch),
        ("Base técnica","0375e00 · BIM BAM 4.62 privada (106)"),
        ("Rama auditada de 4.33",AUDITED_BRANCH),
        ("Commit exacto",commit),
        ("Instalador","Solo ARM64 / 64 bits - Galaxy S9+"),
        ("Variante","Privada para Fran" if private else "Pública"),
        ("SHA-256 certificado",signer),
        ("Generado en Buenos Aires",datetime.now(ZoneInfo("America/Argentina/Buenos_Aires")).strftime("%Y-%m-%d %H:%M")),
        ("SHA-256 APK",hashlib.sha256(apk.read_bytes()).hexdigest()),
    ]
    table=Table([
        [paragraph(k,small),paragraph(v,small)] for k,v in rows
    ],colWidths=[42*mm,129*mm])
    table.setStyle(TableStyle([
        ("ROWBACKGROUNDS",(0,0),(-1,-1),[colors.HexColor("#F0F3F6"),colors.white]),
        ("GRID",(0,0),(-1,-1),.35,colors.HexColor("#D9E0E6")),
        ("VALIGN",(0,0),(-1,-1),"TOP"),
        ("LEFTPADDING",(0,0),(-1,-1),7),("RIGHTPADDING",(0,0),(-1,-1),7),
        ("TOPPADDING",(0,0),(-1,-1),4),("BOTTOMPADDING",(0,0),(-1,-1),4),
    ]))
    story.append(table)
    current_bytes = apk.stat().st_size
    reduction = (1 - current_bytes / BASE_APK_BYTES) * 100
    baseline_bytes = json.loads((ROOT / "docs/apk-baseline-4.63.json").read_text())["apk_bytes"]
    delta = current_bytes - baseline_bytes
    add(f"La APK ARM64 tiene {current_bytes:,} bytes. La variación frente a 4.62 privada (106) es de {delta:+,} bytes ({delta/baseline_bytes*100:+.2f} %). La reducción frente a 4.35 local es del {reduction:.2f} %.")
    head("1 | ESTADO REAL DE ESTA ENTREGA")
    add(evidence)
    release = (ROOT / "docs/master-experiencia-4.63.md").read_text(encoding="utf-8")
    release_heading, *release_body = release.strip().split("\n\n")
    head(release_heading.removeprefix("# "))
    for summary in release_body:
        add(summary)
    previous = (ROOT / "docs/master-experiencia-4.61.md").read_text(encoding="utf-8")
    previous_heading, *previous_body = previous.strip().split("\n\n")
    head(previous_heading.removeprefix("# ") + " | Histórico")
    for summary in previous_body:
        add(summary)
    opening = (ROOT / "docs/master-audio-apertura-4.60.md").read_text(encoding="utf-8")
    opening_heading, *opening_body = opening.strip().split("\n\n")
    head(opening_heading.removeprefix("# ") + " | Histórico")
    for summary in opening_body:
        add(summary)
    identity = (ROOT / "docs/master-bim-bam-4.59.md").read_text(encoding="utf-8")
    identity_heading, *identity_body = identity.strip().split("\n\n")
    head(identity_heading.removeprefix("# ") + " | Histórico")
    for summary in identity_body:
        add(summary)
    repair = (ROOT / "docs/master-slim-4.58.md").read_text(encoding="utf-8")
    repair_heading, *repair_paragraphs = repair.strip().split("\n\n")
    head(repair_heading.removeprefix("# ") + " | Histórico")
    for evidence_paragraph in repair_paragraphs:
        add(evidence_paragraph)
    edition = (ROOT / "docs/master-gestos-personales-4.57.md").read_text(encoding="utf-8")
    edition_heading, *edition_paragraphs = edition.strip().split("\n\n")
    head(edition_heading.removeprefix("# ") + " | Histórico")
    for evidence_paragraph in edition_paragraphs:
        add(evidence_paragraph)
    gestures = (ROOT / "docs/master-gestos-4.56.md").read_text(encoding="utf-8")
    gestures_heading, *gestures_paragraphs = gestures.strip().split("\n\n")
    head(gestures_heading.removeprefix("# ") + " | Histórico")
    for evidence_paragraph in gestures_paragraphs:
        add(evidence_paragraph)
    alphabet = (ROOT / "docs/master-alfabeto-4.55.md").read_text(encoding="utf-8")
    alphabet_heading, *alphabet_paragraphs = alphabet.strip().split("\n\n")
    head(alphabet_heading.removeprefix("# ") + " | Histórico")
    for evidence_paragraph in alphabet_paragraphs:
        add(evidence_paragraph)
    engine = (ROOT / "docs/master-motores-4.54.md").read_text(encoding="utf-8")
    engine_heading, *engine_paragraphs = engine.strip().split("\n\n")
    head(engine_heading.removeprefix("# ") + " | Histórico")
    for evidence_paragraph in engine_paragraphs:
        add(evidence_paragraph)
    historical = (ROOT / "docs/master-reparacion-4.53.md").read_text(encoding="utf-8")
    historical_heading, *historical_paragraphs = historical.strip().split("\n\n")
    head(historical_heading.removeprefix("# ") + " | Histórico")
    for evidence_paragraph in historical_paragraphs:
        add(evidence_paragraph)
    consolidated = (ROOT / "docs/master-consolidacion-4.52.md").read_text(encoding="utf-8")
    consolidated_heading, *consolidated_paragraphs = consolidated.strip().split("\n\n")
    head(consolidated_heading.removeprefix("# "))
    for evidence_paragraph in consolidated_paragraphs:
        add(evidence_paragraph)
    guided = (ROOT / "docs/master-entrenador-4.51.md").read_text(encoding="utf-8")
    guided_heading, *guided_paragraphs = guided.strip().split("\n\n")
    head(guided_heading.removeprefix("# "))
    for evidence_paragraph in guided_paragraphs:
        add(evidence_paragraph)
    personalized = (ROOT / "docs/master-audio-4.50.md").read_text(encoding="utf-8")
    personalized_heading, *personalized_paragraphs = personalized.strip().split("\n\n")
    head(personalized_heading.removeprefix("# "))
    for evidence_paragraph in personalized_paragraphs:
        add(evidence_paragraph)
    functional = (ROOT / "docs/master-funcional-4.48.md").read_text(encoding="utf-8")
    functional_heading, *functional_paragraphs = functional.strip().split("\n\n")
    head(functional_heading.removeprefix("# "))
    for evidence_paragraph in functional_paragraphs:
        add(evidence_paragraph)
    asl_evidence = (ROOT / "docs/master-deletreo-asl.md").read_text(encoding="utf-8")
    asl_heading, *asl_paragraphs = asl_evidence.strip().split("\n\n")
    head(asl_heading.removeprefix("# "))
    for evidence_paragraph in asl_paragraphs:
        add(evidence_paragraph)
    hearing_evidence = (ROOT / "docs/master-hearing-engine.md").read_text(encoding="utf-8")
    hearing_heading, *hearing_paragraphs = hearing_evidence.strip().split("\n\n")
    head(hearing_heading.removeprefix("# "))
    for evidence_paragraph in hearing_paragraphs:
        add(evidence_paragraph)
    visual_evidence = (ROOT / "docs/master-inteligencia-4.46.md").read_text(encoding="utf-8")
    visual_heading, *visual_paragraphs = visual_evidence.strip().split("\n\n")
    head(visual_heading.removeprefix("# "))
    for evidence_paragraph in visual_paragraphs:
        add(evidence_paragraph)
    expansion_evidence = (ROOT / "docs/master-expansion-4.47.md").read_text(encoding="utf-8")
    expansion_heading, *expansion_paragraphs = expansion_evidence.strip().split("\n\n")
    head(expansion_heading.removeprefix("# "))
    for evidence_paragraph in expansion_paragraphs:
        add(evidence_paragraph)
    head("2 | YA IMPLEMENTADO Y COMPILADO")
    item("ASL 4.44", "Paquete experimental offline de tres señas aisladas: Hola, Sí y No. La clase de rechazo se entrenó con otra seña. El modelo GRU FP16 pesa 79.372 bytes. Usa 20 pasos de coordenadas de ambas manos con referencia de hombros. La inferencia local usa LiteRT, un hilo, umbral 0,85, margen 0,28 y confirmación temporal para evitar emisiones repetidas.")
    item("DICCIONARIO Y COMUNICACIÓN", "Hasta 16 entradas con etiquetas de hasta 240 caracteres, mín. 1 y hasta 6 muestras por entrada. Características y mensajes frecuentes se guardan en un archivo privado excluido de respaldos. Se puede añadir muestras, editar o borrar entradas, o eliminar todos los datos del traductor. El mensaje sigue editable, con alternativas, deshacer, voz local, vista horizontal y confirmación antes del selector de aplicaciones, incluido WhatsApp si está instalado.")
    item("VALIDACIÓN EN HOST", "PopSign oficial. 96 clips y 27 participantes de entrenamiento, 43 y 8 de validación, 82 y 8 de prueba sin intersección de participantes. El GRU FP16 acertó 14/19 Hola, 18/23 No y 20/26 Sí, rechazó 13 de las 68 señas objetivo y produjo tres sustituciones. Rechazó 13/14 de la clase de rechazo y 10/10 de una seña ajena al entrenamiento. Son clips recortados, sin prueba de cámara en vivo.")
    item("VARIANTES Y LICENCIAS", "Se entrenaron y convirtieron TCN, GRU y LSTM con TensorFlow y LiteRT. Se eligió el GRU por el criterio conservador de validación y FP16 por tamaño e igualdad de decisiones en el conjunto medido. PopSign original y pesos derivados bajo CC BY 4.0 con atribución, sin distribuir videos o coordenadas de participantes. MediaPipe y LiteRT se documentan aparte. Datos Kaggle sujetos a acceso. Véase docs/senas-4.44.md.")
    add("El paquete es independiente y puede omitirse al compilar. Se mantienen MediaPipe Holistic y el registrador inerte de la versión anterior. Siguen pendientes el deletreo automático, la traducción de frases, la ampliación del vocabulario y la verificación en modo avión, Galaxy S9+, latencia de extremo a extremo, FPS, PSS, temperatura y batería.")
    item("CAPTURA 4.42", "El botón de altavoz alterna la fuente VOICE_COMMUNICATION con salida de comunicación por altavoz. Usa setCommunicationDevice en Android 12 y posteriores y speakerphone en Android 10 y 11. Reinicia el micrófono dentro de la sesión, entrega PCM sólo a YAMNet y libera efectos, grabador y modo al terminar. Admite PCM de 16 bits cuando la fuente no abre en flotante.")
    item("LABORATORIO 4.42", "Cambia fuente, ganancia automática, supresión de ruido y micrófono preferido si Android lo permite. Informa fuente activa, entrada real, micrófonos expuestos y salida de comunicación. Registra distancia ingresada, RMS, pico, clipping y confirmaciones de la etiqueta en tablas de sesión sin audio.")
    item("TATETÍ", "Partidas en tablero 3×3 neón, de a dos o contra IA fácil, media e imposible. Minimax en la última, marcador local y animación de victoria y empate.")
    item("VIBORITA", "Variante retro verde y negra o neón, deslizamiento y flechas, tres ritmos con dificultad creciente, récord y háptica opcional, pausa y reinicio. Juego offline.")
    add("Los tres juegos activos comparten la escucha voluntaria y las alertas ambientales de AURORA. Se conservan YAMNet, la advertencia permanente y los perfiles del laboratorio. El código del Truco queda en la rama histórica de AURORA 4.41. La APK actual excluye sus clases.")
    add("Pendiente en Galaxy S9+: verificar cambio y restauración de rutas, silencio sin reproducción, efectos ofrecidos por Android, comparación cerca/lejos y vibración y flash durante los tres juegos. La compilación y las pruebas de software no establecen una mejora de alcance.")
    item("HISTÓRICO · TRUCO 4.41", "Cantada del rival arriba en magenta y cantada del usuario abajo en cian. Tantos de envido a 39 sp después de aceptarlo. La mesa conserva todas las cartas jugadas de la mano. La picardía, los faroles y la voz local mantienen su lógica.")
    item("SONIDOS 4.41", "Una sola captura de bloques completos PCM flotante, mono, 16 kHz y marcas por número de muestras. Lectura de las 521 clases, distinción entre voces y eventos simultáneos, umbrales por categoría y advertencia fija en Escuchar sonidos y durante la escucha en los juegos.")
    item("LABORATORIO", "Desde preferencias, mide RMS y pico dBFS, muestras al límite, intervalo de lectura y espectrograma. Compara etiquetas crudas, puntuaciones y descartes 4.40 y 4.41 en vivo o con WAV etiquetado. Enseñar un sonido permite capturar, probar, renombrar y borrar perfiles. Sólo se guardan características voluntarias.")
    head("AUDITORÍA, COMPARACIÓN Y ESPECIALIZACIÓN")
    add("Comparación con YAMNet de la APK y el código Java real. Se separaron 9 WAV de calibración y 18 WAV de comparación ESC-50. Entre los 18, 4.40 encontró la etiqueta esperada en 9, 4.41 en 12 y la variante de ventanas superpuestas en 13. En 4.41 sin superposición se detectaron 1/2 bocinas, 0/2 alarmas de reloj, 2/2 llantos, 2/2 ladridos, 1/2 golpes en puerta, 0/2 roturas, 4/4 sonidos de agua y 2/2 sirenas. Un control sintético de silencio no generó ninguna alerta.")
    add("La superposición queda como opción del laboratorio: recuperó una bocina y un golpe, perdió un ladrido e incrementó la cantidad de inferencias. Los clips tienen una sola etiqueta principal; otras clases quedan sin verificar. No hay tasas de precisión ni falsas alarmas extrapolables. Mediana de inferencia en el host de 1,08 ms para 448 ventanas; la latencia acústica, RAM y batería del teléfono siguen sin medir. La comparación mantiene fijo el audio y no reproduce la discontinuidad del micrófono anterior.")
    add("YAMNet conserva sus pesos. Se evaluaron documentalmente embeddings por transferencia y EfficientAT, y se desarrolló un prototipo de características espectrales locales. Requieren validación con timbres, teléfonos, vidrio, habla, mezclas y negativos representativos antes de un cambio de modelo o de usarlos para alertas. Metodología y fuentes en docs/sonidos-4.41.md.")
    item("HISTÓRICO · 4.40", "Rival de Truco con frases según jugadas, marcador, cantadas, desenlace e intención. Las cantadas se conservan y las cargadas tienen límite y enfriamiento. Subtítulos y voz opcional respetan la escucha ambiental. Cartas de mesa y mano se ajustan al ancho, con dibujos, valores y palos más legibles y una franja separada para el subtítulo.")
    item("IDENTIDAD 4.40", "Bienvenida con el avatar completo, centrado y sin marco, con aparición suave. El contenedor usa el 90% del ancho y deja espacio simétrico para el saludo. Se preservan la introducción de dos segundos, los 32 avatares, el logo y las reglas de cumpleaños. El género elegido tiene borde, iluminación y marca de selección. El nombre para mostrar tiene campo y vista previa, y se reutiliza en perfil, entrada y juegos con respaldo de apodos y nombres previos.")
    add("Las pruebas JVM cubren los contextos, el límite de intervención y anchos representativos de 320, 360 y 411 dp. Compilaron las pruebas de distribución Android. La revisión visual y táctil en un Galaxy S9+ sigue pendiente.")
    item("NUEVO 4.39", "Bloques agrega caída instantánea, pulsación lateral sostenida, sombra y fijación de 450 ms con renovaciones limitadas. El pulso háptico del juego es opcional e independiente de las alertas.")
    item("HISTÓRICO · TRUCO ARGENTINO", "Mesa vectorial, baraja de 40 cartas, uno contra uno a 15 o 30, Flor opcional, envido y sus variantes, Truco y sus escalones, pardas y mazo. Falta envido usa el tramo de malas o buenas. IA offline de tres niveles con cartas propias y públicas. Subtítulos configurables, voz local opcional y exclusión entre voz y micrófono ambiental. No hay red multijugador.")
    item("AUDITORÍA 4.38", "Ampliación de foto o avatar, copia privada de PDF o imagen de CUD con eliminación voluntaria, división en Mostrador y celebración anual de 4 s con globos, confeti y fuegos vectoriales. La entrada original de 2 s y la bienvenida se conservan.")
    add("Pendiente validar en teléfono el micrófono y las alertas físicas de los juegos, importación y borrado de certificados, celebración, rotación, TalkBack y reducción de movimiento. No hay capturas de dispositivo.")
    item("NUEVO 4.38", "La apertura conserva el arte original, con dos segundos de iluminación y barrido en las letras. Saluda con avatar, nombre visible y género de perfil cuando se declaró. Usa la fecha privada del perfil para felicitar el cumpleaños. CUD sigue siendo una declaración opcional local. Mostrador recupera textos al recrearse y libera micrófono y voz al dejar la pantalla.")
    item("JUEGOS 4.38", "Bloques de neón es un juego original en Compose con ritmo fijo, récord local, efectos de líneas, pausa y reinicio. Escuchar reutiliza el monitor YAMNet y muestra los sonidos fuera del tablero; las alertas de vibración y flash conservan la configuración. Pruebas instrumentadas y revisión física pendientes.")
    item("NUEVO 4.37", "La apertura desde el icono muestra AURORA y pasa al inicio automáticamente. El onboarding conserva su decisión anterior. Las alarmas y el temporizador llegan directo a su aviso. El mural vectorial del menú usa grafiti y luz sobre negro. Transcripción muestra el avatar, el texto y un solo control de escucha. Idiomas, traducción, historial y diagnóstico están en Opciones. Se reorganizaron Perfil, Registros, AURORA Voz, SOS, Asistente, Música, Comunicación, Alarmas y Temporizador.")
    add("Pendiente ejecutar en Android las pruebas instrumentadas de apertura, reingreso, lectura, avatar, menús y accesibilidad. No se generaron capturas ni se midió RAM o batería.")
    item("NUEVO 4.36", "Escuchar sonidos en Compose y Material 3, onda basada en el mismo PCM que recibe YAMNet, arte vectorial neón y etiquetas de confianza. La escucha se inicia desde el botón. Se conservan historial, avisos, sensibilidad, diagnóstico y registros. Las animaciones reducen su movimiento según Android y se suspenden fuera de la pantalla activa. Peso y pruebas locales documentados; RAM, batería, latencia, capturas y ejecución física pendientes.")
    item("NUEVO 4.35", "Bienvenida en Compose, personalización local y selector horizontal de 32 avatares originales. El avatar abre el perfil desde el menú. La edición de identidad conserva el perfil y permite cancelar. El catálogo incluye 20 opciones femeninas y 12 masculinas. Pendiente validar las animaciones y la navegación en un Galaxy S9+.")
    item("NUEVO 4.34", "Perfil en Kotlin, Compose y Material 3. Conserva los datos, CUD, foto local, avatares y los motores Java. Incluye animación de retrato vinculada a la escala del sistema, borrador restaurable e importación de foto en segundo plano.")
    item("NUEVO 4.33", "Tarjetas de alarma compactas con ajustes desplegables; configuración general agrupada por categorías; temporizador personalizado de 1 a 1440 minutos. Se conservan funciones y programación anteriores. Pendiente validar disposición visual y funcionamiento físico. Avatares al final.")
    item("NUEVO 4.32", "FFT local 44,1 kHz, graves/medios/agudos, línea de espectro gruesa multicolor y vibración por ataques sobre umbral dBFS configurable. Sin pulsos periódicos artificiales. Ajustes musicales persistentes; sensibilidad, pruebas de notificación e idiomas agrupados en SONIDOS/CONVERSACIÓN. Mural y paleta neón compartidos en menús, lectura horizontal negra conservada. Usuario informa alarma funcional por ahora; no se modifica su lógica. Falta probar música real y respuesta del motor.")
    item("NUEVO 4.31", "Respaldo V3 con los seis ajustes individuales de cada alarma: LED, vibración, sonido, tono, volumen y duración. Importa V1 y V2 conservando el ajuste general de LED; audio desactivado de forma predeterminada. Valida rangos e integridad. Sin cambios de avatar; sin radar.")
    item("NUEVO 4.30", "Recuperación LED limitada a cuatro intentos; diagnóstico de audio y vibración; inicio de música cancelable y prioridad al despertador. El resultado de Android no confirma el funcionamiento físico. Avatares de inicio y perfil se incorporarán en una etapa posterior.")
    item("NUEVO 4.29", "Primer inicio solicita permisos de cámara, micrófono y notificaciones según Android. Guía de alarmas exactas, pantalla completa y batería. Flash individual de alarma prevalece sobre valor inicial general; prueba LED directa y último resultado técnico. No inicia captura al conceder permisos. Ubicación SOS opcional a pedido. Falta confirmar LED físico del S9+.")
    item("NUEVO 4.28", "Inicio urbano con mural fijo, iconos cian y amarillo, diez accesos activos y ajustes. Fondo provisional de baja resolución; validar legibilidad real. El personaje se selecciona en Ajustes.")
    item("ALARMA 4.28", "Servicio de primer plano para efectos independientes de la pantalla, programación registrada, diez sonidos opcionales con vista previa, volumen y duración entre 5 y 180 segundos. Vibración, flash y audio configurables por alarma. Pendiente prueba física.")
    item("MÚSICA 4.28", "Mayor sensibilidad, pulsos de 80 a 180 ms, compatibilidad con motores sin control de amplitud y prueba directa de vibración. Los pulsos no representan melodías literalmente.")
    add("Las notas de versiones anteriores que siguen son antecedentes; el inicio de cuatro nubes fue sustituido por el diseño neón 4.28.")
    item("CONVERSACIÓN", "transcripción en vivo. La traducción es "
         "VOLUNTARIA: se solicita solo al tocar TRADUCIR ÚLTIMA FRASE.")
    item("TRADUCCIONES PEDIDAS", "la cola secuencial admite hasta "
         "64 trabajos solo cuando el usuario pide una traducción. "
         "El original queda guardado aunque no se traduzca.")
    item("HORIZONTAL 4.10", "icono pequeño de celular con flechas "
         "arriba y abajo. Pantalla completamente negra con palabras "
         "blancas grandes y un único botón pequeño de volver, "
         "sin cerrar la sesión. Se detiene y guarda en vertical.")
    item("ONDA ZIGZAG MULTICOLOR", "línea continua luminosa y "
         "multicolor que responde a las muestras PCM REALES del "
         "micrófono YAMNet. Sonidos más fuertes hacen picos "
         "mayores. Sin barras ni medición calibrada de decibelios.")
    item("ESTABILIDAD 4.11", "la voz recupera errores temporales con "
         "pausas de hasta 30 s; los sonidos tienen hasta 5 reconexiones. "
         "Se bloquean resultados de detectores anteriores para no "
         "generar avisos falsos al reconectar.")
    item("MUSICA HAPTICA 4.27",
         "pantalla SENTIR LA MUSICA en COMUNICAR con captura voluntaria "
         "de microfono PCM, potencia de graves de 80/125/180 Hz, "
         "pulsos limitados a 220 ms entre vibraciones y niveles "
         "SUAVE/MEDIO/FUERTE. Detiene microfono y vibrador al salir. "
         "No guarda ni sube audio. Necesita prueba fisica.")
    item("SOS 4.26 - CONTACTO DE CONFIANZA",
         "contacto configurable y guardado localmente, mensaje "
         "editable y confirmacion antes de abrir SMS o compartir. "
         "Ubicacion aproximada optativa y reciente; sin permiso o "
         "dato reciente no se adjunta. NO envia automaticamente, "
         "no garantiza entrega ni reemplaza emergencias. "
         "Pendiente prueba fisica.")
    item("MODO MOSTRADOR 4.25 - DIRECCION CORREGIDA",
         "el usuario escribe en la mitad inferior y su mensaje se ve "
         "girado 180 grados en la mitad superior hacia la persona "
         "de enfrente. Cuando esta responde hablando, el usuario "
         "activa ESCUCHAR RESPUESTA y lee la transcripcion abajo "
         "sin sustituir el mensaje escrito de arriba. TTS opcional "
         "para leer el mensaje del usuario. No guarda conversaciones. "
         "Falta probar en telefono real.")
    item("AURORA VOZ 4.23", "nuevo modulo COMUNICAR: texto en español "
         "a archivo WAV local, frases rapidas, vista previa, "
         "WhatsApp u otra app mediante compartir archivo. "
         "La eleccion de contacto y envio requieren confirmacion "
         "del usuario; no se garantiza compatibilidad de terceros.")
    item("NOTIFICACIONES 4.22", "en SONIDOS, un boton prueba un aviso "
         "al telefono sin microfono ni deteccion, con diagnostico de "
         "permisos, canal y ultimo resultado. El aviso real en "
         "primer plano no depende de la opcion smartwatch.")
    item("PERSONAJES 4.21", "dos variantes vectoriales diferenciadas con "
         "expresiones, detalles violetas y accesorios propios. "
         "La seleccion se recuerda localmente y confirma el cambio. "
         "Sigue pendiente prueba fisica y el acabado grafico final.")
    item("HERO 4.20", "nubes 2x2 en esquinas con mascara urbana "
         "graffiti blanco negro violeta al centro, dos estilos "
         "de personaje seleccionables y persistidos localmente. "
         "Son dibujos vectoriales iniciales, no reproducciones "
         "exactas de las imagenes de referencia.")
    item("HERO 4.19", "inicio negro minimalista con nube blanca central "
         "y cuatro accesos en forma de nube: SONIDOS, CONVERSACION, "
         "ALARMA y COMUNICAR. Las pantallas de cada modulo usan "
         "fondo negro. Falta validar en Galaxy S9+.")
    item("RELOJ 4.18", "notificaciones Android ilustradas mediante "
         "dibujos monocromos de puerta, perro, bocina y otros. "
         "El espejo de notificaciones Wear OS es condicional y "
         "no garantiza dibujo a pantalla completa en cada reloj. "
         "Botón de prueba sin micrófono en CONFIGURACIÓN.")
    item("NUBE 4.17", "mascota grafiti negra con trazos blancos que "
         "reacciona a escucha y voz, con pictogramas de puerta, "
         "perro, bocina, música, conversación, sirena y otros. "
         "Solo se muestran dibujos tras una detección confirmada.")
    item("IDIOMAS 4.16", "selectores de conversación y traducción "
         "para español, inglés, portugués, francés, italiano, alemán, "
         "chino simplificado e hindi. Traducción manual con ML Kit; "
         "Android puede no disponer de todos los modelos de voz.")
    item("FLASH 4.15", "el LED de sonidos confirmados ya no depende de "
         "que Android publique una notificación. Los intentos fallidos "
         "no consumen la espera de 12 s y CONFIGURACIÓN muestra "
         "el último estado técnico del flash.")
    item("VOZ 4.14", "si Android deja de responder sin error, un "
         "temporizador recupera el reconocimiento sin descartar "
         "frases finales. Señala las pausas sin captura y registra "
         "cuántos reinicios hizo; requiere prueba física.")
    item("ALERTAS 4.12", "evita alertas duplicadas perro/ladrido, "
         "puerta/portazo y voz/conversación. Mantiene timbre, golpes "
         "y bocina independientes; confirma dos veces hipótesis genéricas.")
    item("ETIQUETAS 4.12", "evita confundir el instrumento French horn "
         "con bocina y palabras que contienen 'cat' con un gato.")
    item("EVALUACIÓN 4.13", "MODO DE VALIDACIÓN voluntario en "
         "CONFIGURACIÓN permite registrar ACERTÓ, NO COINCIDE "
         "y SONIDO NO DETECTADO, agrupados en ocho tipos, "
         "sin conservar audio ni conversaciones.")
    item("RESULTADOS 4.13", "conteos locales por categoría y "
         "porcentajes SOLO de pruebas marcadas. Permite revisar, "
         "copiar y borrar estadísticas sin afectar alarmas, "
         "conversaciones ni últimos 30 sonidos.")
    item("PRIVACIDAD 4.13", "pruebas desactivadas de fábrica; "
         "no se guardan audios, etiquetas individuales, "
         "nombres ni ubicaciones. Hasta 5 eventos evaluables.")
    item("HISTORIAL BILINGÜE", "el original se registra siempre; las traducciones "
         "que terminan antes de cerrar la conversación también se guardan "
         "en el archivo de sesión con referencia a su texto original.")
    item("CONTROL DE ERRORES", "las respuestas tardías y canceladas no pueden "
         "sobrescribir la traducción más nueva. Hay mensajes visibles de "
         "descarga, espera, tiempo agotado y fallo. El texto original se conserva.")
    item("IDIOMAS", "selector de idioma hablado y destino al principio de la "
         "pantalla, original y traducción contiguos. La primera descarga del "
         "modelo ML Kit puede necesitar Internet.")
    item("SONIDOS", "lista local de las últimas 30 detecciones con hora, "
         "sin nuevos archivos TXT ni PDF de sonidos. El evento 31 sustituye "
         "al más antiguo.")
    item("ALERTAS", "vibración y flash LED optativo para categorías elegidas; "
         "flash apagado de fábrica, requiere permiso y se limita la repetición.")
    item("OTROS", "alarmas y temporizador, respaldo de preferencias V3 compatible "
         "con V1, recuperación del detector YAMNet, y consulta de conversaciones.")
    story.append(Spacer(1,4))
    head("3 | LIMITACIONES QUE SIGUEN ABIERTAS")
    item("VOZ", "Android SpeechRecognizer puede pausar o interrumpir sesiones. "
         "La traducción solo se realiza si la persona la solicita; "
         "no se garantiza escucha continua sin interrupciones.")
    item("COLA", "admite hasta 64 solicitudes para no agotar memoria. Si se "
         "llena, la transcripción original queda guardada, pero la traducción "
         "sobrecargada puede fallar.")
    item("CIERRE", "si una traducción todavía está pendiente cuando la persona "
         "detiene la sesión, la frase original queda guardada. Sólo se guarda "
         "una traducción si termina antes del cierre.")
    item("PRIMER USO", "ML Kit necesita disponer de sus modelos; algunos "
         "servicios de transcripción de Android también requieren red.")
    item("MODO HORIZONTAL", "Android gestiona la orientación sin reiniciar "
         "esta Activity. Volver a vertical conserva la captura. Al salir "
         "de la app se cierra la sesión para proteger privacidad.")
    item("LED", "el servicio de alarma intenta controlar el flash sin abrir la actividad. Android puede restringir la cámara y el servicio; falta validar en S9+ con pantalla bloqueada.")
    item("IDIOMAS PENDIENTES", "probar voz y modelos chino/hindi en "
         "un teléfono real. La interfaz general permanece en español; "
         "suscripción, reloj y mascota final siguen sin implementar.")
    item("SMARTWATCH", "no existe aún una app Wear OS independiente. "
         "Falta ensayar espejo, vibración y presentación de imágenes "
         "en un reloj físico con notificaciones habilitadas.")
    item("DISEÑO 4.23", "se retiraron de la portada el reloj decorativo, "
         "los paneles repetidos de transcripcion y tarjetas. "
         "Las opciones avanzadas siguen en las vistas secundarias.")
    item("PRUEBA REAL", "los porcentajes del nuevo panel reflejan "
         "solo los casos que alguien decida marcar; NO son precisión "
         "científica ni sustituyen ensayos controlados. Falta usar "
         "el S9+ y medir omisiones y falsos positivos con casos reales.")
    head("4 | PRÓXIMOS OBJETIVOS (NO COMPILADOS)")
    item("Continuidad", "investigar un reconocedor de voz local o más "
         "resistente a cortes para conversaciones largas.")
    item("Historial", "mejorar visualización frase a frase y recuperación "
         "de traducciones pendientes, si la prueba real lo justifica.")
    item("Calidad", "medir errores de YAMNet y la demora de ML Kit "
         "con pruebas repetibles y un teléfono real.")
    item("Diseño futuro", "vistas negras y zigzag ya están "
         "programadas. Aún quedan la mascota nube, tipografía "
         "manuscrita flotante e ilustraciones de perros, puertas y bocinas.")
    head("4A | AVANCE ORIENTATIVO POR FUNCION")
    add("Porcentajes de trabajo estimados, NO precision, fiabilidad "
        "ni pruebas de uso: alarmas/temporizador 85%, detector "
        "ambiental 75%, alertas visibles 70%, conversacion 80%, "
        "traduccion voluntaria 75%, AURORA VOZ 80%, "
        "Modo Mostrador 70%, SOS 70%, musica haptica 70%, "
        "preparacion comercial 20%. Validar en dispositivos reales.")
    head("5 | PRUEBA SIGUIENTE EN GALAXY S9+")
    for line in [
        "Instalar BIM BAM 4.63 BETA ARM64. Si Android rechaza la actualización por firma, conservar la instalación existente y sus datos locales.",
        "COMUNICAR > SENTIR LA MUSICA: autorizar microfono; "
        "probar música con graves cercanos y vibración.",
        "MUSICA: elegir SUAVE, MEDIO y FUERTE; verificar "
        "que la vibración se detenga inmediatamente al salir.",
        "MUSICA: probar en silencio, con permiso rechazado y "
        "tras haber activado escucha ambiental en segundo plano.",
        "En COMUNICAR > SOS, probar contacto, mensaje editable "
        "y vista previa antes de abrir SMS; nunca enviar automaticamente.",
        "SOS: probar SIN ubicacion, con ubicacion autorizada y "
        "permiso denegado. Si no hay posicion reciente debe "
        "preparar texto sin coordenadas. No probar con emergencias.",
        "SOS: abrir COMPARTIR EN OTRA APP; elegir contacto "
        "manualmente y confirmar envio desde mensajeria.",
        "MOSTRADOR: escribir abajo y MOSTRAR TEXTO; el mensaje "
        "debe aparecer arriba girado 180 grados, y no en la zona "
        "de transcripcion del usuario.",
        "MOSTRADOR: hablar otra persona tras ESCUCHAR RESPUESTA; "
        "la transcripcion DEBE mostrarse abajo del lado del "
        "usuario, y NO sustituir el mensaje de arriba.",

        "Tocar ESCUCHAR y hablar; verificar transcripcion visible "
        "y que el microfono se detenga al finalizar.",
        "Escribir respuesta, tocar MOSTRAR TEXTO y DECIR EN VOZ "
        "ALTA; probar teclado, permisos y salida segura.",
        "Abrir COMUNICAR y AURORA VOZ; escribir texto y generar WAV.",
        "Escuchar la vista previa, pulsar WHATSAPP, elegir chat "
        "y verificar que aparezca audio adjunto antes de enviarlo.",
        "Probar COMPARTIR OTRA APP y controlar que nunca mande "
        "mensajes sin confirmacion del usuario.",
        "En SONIDOS tocar PROBAR NOTIFICACION EN TELEFONO sin "
        "microfono. Revisar bandeja, permiso y estado del canal.",
        "Solo si llega la prueba, iniciar ESCUCHAR y reproducir "
        "sonidos reales. Verificar categoria y evento confirmado.",
        "En Ajustes cambiar el personaje y comprobar persistencia.",
        "Verificar mural, contraste, iconos neón, desplazamiento y los diez accesos activos.",
        "Probar alarma con pantalla bloqueada, vibración, flash, diez sonidos, volumen y duración; probar detener y posponer.",
        "Tocar SONIDOS, CONVERSACION, ALARMA y COMUNICAR; probar "
        "navegacion de regreso y fondos negros.",
        "Emparejar un Wear OS y habilitar notificaciones de AURORA; "
        "en Configuración probar dibujo de puerta SIN MICRÓFONO.",
        "Verificar imagen, vibración y tamaño en el reloj real. "
        "No confundir aviso visto en teléfono con éxito en reloj.",
        "En SONIDOS comprobar que la nube permanezca quieta con "
        "micrófono detenido y reaccione tras detecciones confirmadas.",
        "En CONVERSACIÓN hablar y detener: la boca deja de moverse. "
        "Probar animaciones reducidas y batería.",
        "En CONVERSACIÓN seleccionar chino simplificado o hindi como "
        "origen; ensayar la transcripción con hablantes reales.",
        "Elegir otro idioma destino y pulsar TRADUCIR ÚLTIMA FRASE. "
        "Verificar descarga del modelo, resultado y errores visibles.",
        "En Configuración tocar PROBAR FLASH LED 5 SEGUNDOS, revisar "
        "permiso Cámara y comprobar que el LED parpadee.",
        "Activar flash para sonidos y tocar PROBAR ALERTA DE SONIDO. "
        "Consultar último estado del flash en Configuración.",
        "Probar alarma de 1 minuto con pantalla bloqueada; registrar "
        "si se abrió la alerta de Android.",
        "En CONVERSACIÓN tocar icono celular/flechas: texto grande "
        "en negro; la flecha pequeña permite volver sin cortar.",
        "Verificar que NO traduce automáticamente. Cuando se quiera, "
        "tocar TRADUCIR ÚLTIMA FRASE y comprobar el resultado.",
        "Desde vertical tocar DETENER y abrir CONVERSACIONES GUARDADAS.",
        "En SONIDOS abrir horizontal: línea zigzag más alta y "
        "brillante cuando hay audio real más fuerte.",
        "Probar cortes temporales de Wi-Fi, sonidos y pausas de voz: "
        "la app debe mostrar reconexión sin inventar detecciones.",
        "Probar fallo persistente del detector: debe avisar que se detuvo.",
        "Probar ladridos repetidos, timbres, portazos y bocinas. "
        "Comprobar que un mismo ruido no genere dos alertas "
        "equivalentes, y que sonidos distintos sigan apareciendo.",
        "Activar MODO DE VALIDACIÓN en CONFIGURACIÓN. Abrir SONIDOS, "
        "marcar 5 aciertos / errores y 2 sonidos omitidos manualmente. "
        "Volver a CONFIGURACIÓN para revisar cifras, copiarlas y "
        "probar BORRAR RESULTADOS sin perder los 30 sonidos.",
        "En CONVERSACIÓN, dejar 45 s en silencio y comprobar que "
        "la reconexión avise sin borrar frases anteriores.",
        "No activar dos versiones AURORA escuchando a la vez.",
    ]:add("- "+line)
    head("6 | REGLA DE ENTREGA")
    add("Un único ZIP de entrega contiene la APK completa ARM64 y este MASTER PDF actualizado. El código fuente se conserva en GitHub.")
    add("Para retomar: usar el repositorio, rama y commit exactos de la "
        "primera página. No declarar estable ninguna función sólo por "
        "haber superado CI.")
    head("7 | COMO CONTINUAR EN OTRO CHAT (COPIAR ESTA INSTRUCCION)")
    add("INSTRUCCION PARA UNA NUEVA CONVERSACION - AURORA")
    for line in [
        "Quiero continuar desarrollando AURORA exactamente desde el estado "
        "documentado en este PDF MASTER adjunto, sin empezar de cero.",
        "Lee integramente este MASTER antes de hacer cambios. "
        "El ZIP de entrega contiene la APK Android ARM64 y este PDF; "
        "el codigo fuente NO esta dentro del ZIP: se conserva en GitHub.",
        "Repositorio GitHub: francoteran-create/despertador-flash-android",
        "Rama de desarrollo: "+branch,
        "Commit de referencia de esta entrega: "+commit,
        "Version de la APK: "+version,
        "Rama estable main: NO MODIFICAR sin autorizacion expresa.",
        "Conectate a GitHub y verifica el codigo, el ultimo commit "
        "de la rama y las pruebas, sin asumir que esta captura "
        "es necesariamente la version mas reciente.",
        "Conserva el trabajo ya programado y las decisiones del MASTER. "
        "No me pidas que repita acuerdos ya documentados.",
        "Prioriza el funcionamiento, la accesibilidad, las pruebas "
        "y la estabilidad. Conservar la estética urbana neón aprobada fuera del piloto de perfil.",
        "AURORA VOZ: texto a WAV local y compartir con WhatsApp u otra "
        "app esta implementado en codigo; falta probarlo en Galaxy S9+.",
        "Modo Mostrador 4.25: el USUARIO escribe abajo y lee abajo "
        "la RESPUESTA transcrita; la persona de ENFRENTE solo ve "
        "arriba el MENSAJE ESCRITO por el usuario girado 180 grados. "
        "No intercambiar los dos destinos. Falta validacion fisica.",
        "SOS 4.26: contacto local, mensaje editable, ubicacion "
        "aproximada optativa y preparacion de SMS o compartir. "
        "Siempre requiere confirmar envio fuera de AURORA.",
        "MUSICA HAPTICA 4.27: captura voluntaria de audio ambiental "
        "con AudioRecord, deteccion de energia/graves, pulsos limitados "
        "y tres niveles de intensidad. Sin archivos de audio, "
        "se detiene al salir; falta prueba fisica.",
        "4.29: conservar el asistente de permisos y el flash individual. Comprobar resultado técnico y parpadeo físico del LED.",
        "4.28: conservar el inicio neón y el servicio de alarma independiente; validar los diez sonidos y música háptica en S9+.",
        "Pendientes prioritarios: confirmar notificaciones y alertas "
        "reales, validar AURORA VOZ, Mostrador, SOS y Musica Haptica "
        "en telefono; fortalecer conversaciones, alarmas y traducciones.",
        "No implementar por ahora avatar interprete, lectura de labios, "
        "videointerpretacion, subtitulos de audio de otras apps, "
        "diccionario de senas ni mapa de accesibilidad. "
        "La traduccion de senas solo se investiga a futuro.",
        "Trabaja sobre la rama identificada, verifica compilaciones "
        "y corrige errores reales antes de afirmar que algo funciona.",
        "Distingue aprobado por pruebas automatizadas de comprobado "
        "en telefono; no inventes porcentajes de precision.",
        "Entrega un unico ZIP con exactamente una APK ARM64 y un "
        "PDF MASTER actualizado. Incluye estado, pendientes, "
        "pruebas, riesgos y nueva referencia "
        "exacta de commit de GitHub.",
        "Empeza verificando GitHub y el MASTER. Continua con la "
        "primera prioridad pendiente y entrega resultados verificables.",
    ]:
        add("- "+line)
    add("IMPORTANTE: este mensaje puede copiarse del PDF en un chat nuevo. "
        "El asistente debe verificar el repositorio; no puede recuperar "
        "automaticamente trabajo que no se haya guardado.")
    def footer(canvas,pdf):
        canvas.saveState()
        w,_=A4
        canvas.setStrokeColor(gold)
        canvas.line(18*mm,14*mm,w-18*mm,14*mm)
        canvas.setFont("Helvetica",7)
        canvas.setFillColor(grey)
        canvas.drawString(18*mm,10*mm,"BIM BAM - 4.63 BETA - Proyecto Cero")
        canvas.drawRightString(w-18*mm,10*mm,"Página "+str(pdf.page))
        canvas.restoreState()
    doc=SimpleDocTemplate(
        str(path),pagesize=A4,leftMargin=19*mm,rightMargin=19*mm,
        topMargin=17*mm,bottomMargin=20*mm,
        title="BIM BAM MASTER 4.63 - Optimization Experience")
    doc.build(story,onFirstPage=footer,onLaterPages=footer)

def test_evidence() -> str:
    python_log = (ROOT / "build/python-tests.log").read_text(encoding="utf-8")
    python_total = re.search(r"^Ran (\d+) tests? in ", python_log, re.MULTILINE)
    if not python_total or not python_log.rstrip().endswith("OK"):
        raise RuntimeError("Falta el resultado exitoso de las pruebas Python")
    reports = list((ROOT / "app/build/test-results/testDebugUnitTest").glob("TEST-*.xml"))
    suites = [ElementTree.parse(report).getroot() for report in reports]
    java_total = sum(int(suite.attrib["tests"]) for suite in suites)
    if not java_total or any(int(suite.get(key, 0)) for suite in suites for key in ("failures", "errors", "skipped")):
        raise RuntimeError("Falta el resultado exitoso de las pruebas Java")
    test_apks = list((ROOT / "app/build/outputs/apk/androidTest/debug").glob("*.apk"))
    if not test_apks:
        raise RuntimeError("Falta compilar el APK de pruebas instrumentadas")
    return (
        f"{python_total[1]} pruebas Python y {java_total} pruebas JVM superadas. "
        "APK ARM64 con firma verificada. APK de pruebas de interfaz compilada."
    )


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--branch", default=None)
    private_variant = parser.add_mutually_exclusive_group()
    private_variant.add_argument("--private-clean", action="store_true",
                                 help="Entrega privada para instalación desde un único APK.")
    private_variant.add_argument("--private-from", type=Path, metavar="APK_ANTERIOR",
                        help="Entrega privada, verificada contra la APK de referencia para la actualización.")
    args = parser.parse_args()
    private = args.private_clean or args.private_from is not None
    if private and os.environ.get("GITHUB_ACTIONS") == "true":
        parser.error("La entrega con audio se genera en un entorno privado.")
    commit = git("rev-parse", "HEAD")
    branch = args.branch or git("rev-parse", "--abbrev-ref", "HEAD")
    version_text = (ROOT / "app/build.gradle").read_text(encoding="utf-8")
    version = re.search(r"versionName\s+'([^']+)'", version_text)
    if not version or version[1] != "4.63-bim-bam-beta":
        raise RuntimeError("Versión de entrega inesperada")
    built = list((ROOT / "app/build/outputs/apk/debug").glob("*.apk"))
    if len(built) != 1 or built[0].stat().st_size < 10_000_000:
        raise RuntimeError("Se necesita una APK ARM64 completa")
    update = None
    if args.private_from:
        reference = json.loads((ROOT / "docs/apk-baseline-4.63.json").read_text())
        with args.private_from.open("rb") as apk:
            if hashlib.file_digest(apk, "sha256").hexdigest() != reference["sha256"]:
                raise RuntimeError("La referencia de actualización debe ser la APK estable 106 exacta.")
        update = verify_update(built[0], args.private_from)
    if update:
        signer, package, old_version, new_version = update
    elif private:
        signer, package, new_version = verify_clean_install_package(built[0])
    else:
        signer = verify_expected_signer(built[0])
    with ZipFile(built[0]) as apk:
        abis = {name.split("/")[1] for name in apk.namelist() if re.fullmatch(r"lib/[^/]+/[^/]+\.so", name)}
        if abis != {"arm64-v8a"}:
            raise RuntimeError("La entrega debe contener exclusivamente bibliotecas ARM64.")
        private_assets = {name for name in apk.namelist() if name.endswith(".mp3") or name.startswith("assets/private/")}
        if private:
            audio = "assets/private/opening.mp3"
            if private_assets != {audio} or apk.getinfo(audio).compress_type != 0 or (
                hashlib.sha256(apk.read(audio)).hexdigest()
                != "e4f11df975906375bc8f31ce9ccaa8b1e264c2ec7f824cac55acc947858d4b53"
            ):
                raise RuntimeError("La APK privada debe contener el MP3 original sin modificar.")
        elif private_assets:
            raise RuntimeError("La APK pública contiene audio reservado para pruebas privadas")
        dex_files = [apk.read(name) for name in apk.namelist() if re.fullmatch(r"classes[0-9]*\.dex", name)]
        if not dex_files or any(b"Lcom/despertadorflash/Truco" in dex for dex in dex_files):
            raise RuntimeError("La APK activa debe excluir las clases de Truco")
        model = apk.getinfo("assets/sign/holistic_landmarker.task")
        model_digest = "e2dab61191e2dcd0a15f943d8e3ed1dce13c82dfa597b9dd39f562975a50c3f8"
        if model.compress_type != 0 or hashlib.sha256(apk.read(model)).hexdigest() != model_digest:
            raise RuntimeError("Modelo de señas ausente, comprimido o distinto del artefacto auditado")
        if "assets/sign/hand_landmarker.task" in apk.namelist():
            raise RuntimeError("El modelo independiente debe compartir sus pesos idénticos con Gesture Recognizer")
        hand_task = (
            apk.read("assets/sign/hand_model_prefix.bin")
            + shared_weights(apk.read("assets/gestures/gesture_recognizer.task"))
            + apk.read("assets/sign/hand_model_suffix.bin")
        )
        if hashlib.sha256(hand_task).hexdigest() != "fbc2a30080c3c557093b5ddfc334698132eb341044ccee322ccf8bcf3607cde1":
            raise RuntimeError("El Hand Landmarker reconstruido difiere del original auditado")
        if any(b"Lcom/despertadorflash/AvatarPilotActivity" in dex for dex in dex_files):
            raise RuntimeError("La entrega incluye el piloto de avatares")
        if hashlib.sha256(apk.read("assets/yamnet.tflite")).hexdigest() != "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf":
            raise RuntimeError("YAMNet no coincide con el modelo original de 521 categorías")
        if any(b"Lcom/google/mediapipe/tasks/core/logging/RemoteLoggingClient;" in dex for dex in dex_files):
            raise RuntimeError("La APK incluye el cliente remoto de MediaPipe")
        apk.getinfo("assets/sign/APACHE-2.0.txt")
        apk.getinfo("assets/sign/NOTICE.txt")
        ase = "assets/sign/packages/ase/"
        source_ase = ROOT / "app/src/sign-packages/assets/sign/packages/ase"
        descriptor = json.loads(apk.read(ase + "manifest.json"))
        if (descriptor.get("schema") != 1 or descriptor.get("language") != "ase"
                or descriptor.get("license") != "CC-BY-4.0" or set(descriptor.get("labels", [])) != {"hello", "no", "yes", "other"}):
            raise RuntimeError("El manifiesto del paquete ASL es inválido")
        if hashlib.sha256(apk.read(ase + "model.tflite")).hexdigest() != descriptor["sha256"]:
            raise RuntimeError("Los pesos ASL no coinciden con su manifiesto")
        for item in ("manifest.json", "model.tflite", "NOTICE.txt"):
            if apk.read(ase + item) != (source_ase / item).read_bytes():
                raise RuntimeError(f"El paquete ASL contiene un archivo inesperado: {item}")
        for engine in (b"TatetiBoard", b"SnakeGame", b"NeonBlocks"):
            symbol = b"Lcom/despertadorflash/" + engine + b";"
            if not any(symbol in dex for dex in dex_files):
                raise RuntimeError(f"Falta un motor de Juegos en la APK: {engine!r}")
        prefix = "assets/neon/"
        branding = dict(
            line.split("=", 1)
            for line in (ROOT / "config/branding.properties").read_text(encoding="utf-8").splitlines()
            if line.strip() and not line.lstrip().startswith("#")
        )
        logo = branding["logoAsset"]
        catalog_name = branding["artCatalog"]
        evidence_file = ROOT / "config/branding-assets.json"
        if not evidence_file.is_file():
            raise RuntimeError("Falta importar el archivo original aprobado de BIM BAM")
        brand_assets = json.loads(evidence_file.read_text(encoding="utf-8"))
        if (int(branding["logoWidth"]) != brand_assets["width"]
                or int(branding["logoHeight"]) != brand_assets["height"]
                or hashlib.sha256(apk.read(prefix + logo)).hexdigest() != brand_assets["asset_sha256"]):
            raise RuntimeError("El logo empaquetado difiere del arte aprobado")
        if not any(
            hashlib.sha256(apk.read(entry)).hexdigest() == brand_assets["launcher_sha256"]
            for entry in apk.infolist() if entry.filename.startswith("res/") and entry.filename.endswith(".webp")
        ):
            raise RuntimeError("El icono de instalación difiere del derivado aprobado")
        apk.getinfo("assets/sign/reference/asl250_es.tsv")
        portraits = json.loads(apk.read(prefix + catalog_name))
        assets = {portrait["archivo"] for portrait in portraits}
        ids = {portrait["id"] for portrait in portraits}
        genders = {portrait["genero"] for portrait in portraits}
        if len(portraits) != 32 or len(assets) != 32 or len(ids) != 32 or genders != {"hombre", "mujer"}:
            raise RuntimeError("El catálogo de avatares HD está incompleto")
        expected = assets | {logo, catalog_name}
        packaged = {name.removeprefix(prefix) for name in apk.namelist() if name.startswith(prefix) and not name.endswith("/")}
        if packaged != expected or any("/referencias/" in name or name.endswith("ABRIR_DEMO.html") for name in apk.namelist()):
            raise RuntimeError("La APK debe llevar exactamente los derivados, el logo y el catálogo, sin maquetas")
        if any(not re.fullmatch(r"[a-f0-9]{64}", portrait.get("legacy_id_sha256", "")) for portrait in portraits):
            raise RuntimeError("Falta un identificador para migrar un avatar anterior")
        if len({portrait["legacy_id_sha256"] for portrait in portraits}) != 32:
            raise RuntimeError("La migración de avatares contiene identificadores repetidos")
        for name in expected:
            if apk.read(prefix + name) != (ROOT / "app/src/main/assets/neon" / name).read_bytes():
                raise RuntimeError("Los bytes empaquetados no coinciden con el original: " + name)
    derivatives = json.loads((ROOT / "scripts/avatar-derivatives.json").read_text(encoding="utf-8"))
    derived = derivatives["avatars"]
    if set(derived) != {Path(asset).name for asset in assets}:
        raise RuntimeError("Los derivados no coinciden con los 32 identificadores del catálogo")
    with ZipFile(built[0]) as apk:
        for asset in assets:
            content = apk.read("assets/neon/" + asset)
            info = derived[Path(asset).name]
            if len(content) != info["bytes"] or hashlib.sha256(content).hexdigest() != info["sha256"]:
                raise RuntimeError("Derivado inesperado en el APK: " + asset)
    evidence = test_evidence()
    if args.private_clean:
        evidence += (
            " APK completa ARM64 para instalación individual, con integridad ZIP, alineación de 4 KiB "
            "y firma verificadas para API 29. La instalación limpia y la apertura en un Galaxy S9+ "
            "con Android 10 quedan pendientes."
        )
    if update:
        evidence += (
            f" Comparación estática de actualización {old_version} a {new_version} contra la APK "
            "estable exacta. Coinciden el paquete y el certificado. La instalación sobre 106 y la "
            "conservación de datos quedan pendientes en el Galaxy S9+."
        )

    OUT.mkdir(exist_ok=True)
    suffix = f"PRIVADA_ARM64_{new_version}" if private else "ARM64"
    target = OUT / f"BIM_BAM_4_63_{suffix}.zip"
    apk_name = f"BIM_BAM_4_63_{suffix}.apk"
    with TemporaryDirectory(dir=OUT) as directory:
        staging = Path(directory)
        pdf = staging / "BIM_BAM_4_63_MASTER.pdf"
        create_master(pdf, commit, branch, version[1], built[0], evidence, signer, private)
        if not pdf.read_bytes().startswith(b"%PDF-"):
            raise RuntimeError("El MASTER no es un PDF válido")
        report = staging / "BIM_BAM_4_63_OPTIMIZACION.md"
        report_text = comparison(built[0], private=private)
        if private:
            report_text += "\n" + (ROOT / "docs/optimizacion-4.63.md").read_text(encoding="utf-8")
        report.write_text(report_text, encoding="utf-8")
        staged_zip = staging / target.name
        files = [(built[0], apk_name), (pdf, pdf.name), (report, report.name)]
        if args.private_from:
            inventory = staging / "BIM_BAM_4_63_INVENTARIO_APK.csv"
            write_entry_comparison(inventory, args.private_from, built[0])
            files.append((inventory, inventory.name))
        if private:
            tests = staging / "BIM_BAM_4_63_INFORME_PRUEBAS.md"
            with built[0].open("rb") as apk:
                apk_digest = hashlib.file_digest(apk, "sha256").hexdigest()
            tests.write_text(
                "# Informe de pruebas de BIM BAM 4.63 privada\n\n"
                f"- Commit `{commit}`\n"
                f"- SHA-256 APK `{apk_digest}`\n"
                f"- SHA-256 del certificado `{signer}`\n"
                f"- Paquete `{package}`. Código de versión {new_version}. ABI `arm64-v8a`.\n"
                "- MP3 de apertura verificado byte por byte dentro de la APK.\n"
                f"\n{evidence}\n\n"
                + (ROOT / "docs/pruebas-4.63.md").read_text(encoding="utf-8"),
                encoding="utf-8",
            )
            files.append((tests, tests.name))
            for name in ("docs/migracion-bim-bam-4.62.md", "scripts/migrate_bim_bam.py"):
                extra = ROOT / name
                files.append((extra, extra.name))
        with ZipFile(staged_zip, "w", ZIP_DEFLATED, compresslevel=3) as bundle:
            for path, name in files:
                bundle.write(path, name)
        with ZipFile(staged_zip) as bundle:
            if bundle.namelist() != [name for _, name in files] or bundle.testzip() is not None:
                raise RuntimeError("El ZIP de entrega no superó la verificación")
        if private:
            staged_apk = staging / apk_name
            staged_apk.write_bytes(built[0].read_bytes())
            staged_apk.replace(OUT / apk_name)
        staged_zip.replace(target)
    print("Entrega verificada:", target)
    print("Commit:", commit)


if __name__ == "__main__":
    main()
