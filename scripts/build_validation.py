"""Verify the isolated ARM64 preview and prepare exactly two files for one Actions ZIP."""
from hashlib import sha256
from pathlib import Path
import re
import shutil
import subprocess
from zipfile import ZipFile, ZIP_DEFLATED

from reportlab.lib.colors import HexColor
from reportlab.lib.pagesizes import A4
from reportlab.pdfgen.canvas import Canvas

from apk_signing import approved_certificate, certificate, package_metadata, tool
from build_delivery import git, test_evidence

APP_ID = "com.despertadorflash.beta427.validation"
NAME = "BIM_BAM_Prueba_4.64_109"
OUT = Path("build/validation")


def verify(apk):
    if package_metadata(apk) != (APP_ID, 109, 24):
        raise ValueError("Paquete, versión o compatibilidad inesperados")
    signer = certificate(apk)
    if signer == approved_certificate():
        raise ValueError("La prueba no debe usar la clave de distribución")
    badging = subprocess.check_output([tool("aapt"), "dump", "badging", apk], text=True)
    if "application-label:'BIM BAM Prueba'" not in badging or "versionName='4.64-prueba'" not in badging:
        raise ValueError("Identidad de prueba incorrecta")
    manifest = subprocess.check_output([tool("aapt"), "dump", "xmltree", apk, "AndroidManifest.xml"], text=True)
    if APP_ID + ".photos" not in manifest or "LipReadingPreviewActivity" not in manifest:
        raise ValueError("Faltan rutas propias de la prueba")
    if re.search(r"^\s*(?:E: uses-split\b|A: (?:split=|android:(?:isSplitRequired|testOnly)\([^)]*\)=\(type 0x12\)0xffffffff))", manifest, re.M):
        raise ValueError("Se requiere una APK autónoma instalable")
    if not re.search(r"android:extractNativeLibs\([^)]*\)=\(type 0x12\)0xffffffff", manifest):
        raise ValueError("Falta extracción de bibliotecas nativas")
    subprocess.run([tool("zipalign"), "-c", "-P", "4", "4", apk], check=True)
    with ZipFile(apk) as z:
        libs = [e for e in z.infolist() if e.filename.startswith("lib/") and e.filename.endswith(".so")]
        if not libs or any(not e.filename.startswith("lib/arm64-v8a/") or e.compress_type != ZIP_DEFLATED for e in libs):
            raise ValueError("Se requieren bibliotecas ARM64 comprimidas")
        if z.testzip() or any(p.lower().endswith((".mp3", ".jks", ".keystore")) or p.startswith("assets/private/") for p in z.namelist()):
            raise ValueError("Archivo dañado o contenido privado")
        if sha256(z.read("assets/yamnet.tflite")).hexdigest() != "4d8b4a53282dc83ef04e3e7dbc4fbc98082e34e44ed798e16c3a0cdd4c584faf":
            raise ValueError("YAMNet inesperado")
    return signer


def master(path, commit, evidence, signer, digest, size):
    pdf = Canvas(str(path), pagesize=A4)
    pdf.setTitle("BIM BAM Prueba 4.64 | MASTER de validación")
    w, h = A4
    ink, slate, teal = "#111C33", "#344560", "#006B71"

    def line(y, msg, font="Helvetica", pts=11, color=ink, x=38):
        if pdf.stringWidth(msg, font, pts) > w - x - 34:
            raise ValueError("Texto fuera del margen: " + msg)
        pdf.setFont(font, pts)
        pdf.setFillColor(HexColor(color))
        pdf.drawString(x, h - y, msg)

    pdf.setFillColor(HexColor(ink))
    pdf.rect(0, h-115, w, 115, stroke=0, fill=1)
    line(31, "BIM BAM    /    MASTER DE VALIDACIÓN                                  ANDROID    ·    ARM64", "Helvetica-Bold", 10, "#6BFCED")
    line(75, "BIM BAM Prueba", "Helvetica-Bold", 32, "#FFFFFF")
    line(98, "4.64   /   Compilación 109     ·     Instalación independiente     ·     Sin música privada", color="#E5F0FF")
    line(151, "Conservá tu aplicación habitual", "Helvetica-Bold", 18)
    line(173, "Extraé el ZIP y abrí la APK. Android debe ofrecer Instalar. Si aparece Actualizar, cancelá.")
    line(190, "La prueba tiene su propio ícono y sus propios datos. No hace falta desinstalar la otra versión.")
    line(207, "Usá alarmas de prueba. El reconocimiento ambiental es aproximado y puede equivocarse.")
    sections = [
        ("01   Detección de sonidos", [
            "Entrá en Mis sonidos y buscá Prueba rápida del entorno. Elegí un sonido y hacelo al",
            "empezar la cuenta. Probá primero en silencio y después con ruido. Revisá el resultado",
            "y el nivel de señal. La prueba rápida no guarda audio ni envía alertas."]),
        ("02   Transcripción", [
            "En Opciones de transcripción, elegí Probar voz en español. Pedile a alguien que lea",
            "la frase cuando aparezca. Compará qué palabras se omitieron, cambiaron o agregaron.",
            "La prueba no se guarda en el historial. Android puede usar Internet para reconocer voz."]),
        ("03   Lectura de labios   /   Próximamente", [
            "El ícono abre una explicación sobre subtítulos en vivo, ayuda con ruido y lectura sin",
            "sonido. Esta vista es informativa y no activa la cámara ni el micrófono."]),
    ]
    for i, (title, lines) in enumerate(sections):
        y = 248 + 96 * i
        line(y, title, "Helvetica-Bold", 14, teal)
        for j, msg in enumerate(lines):
            line(y+21+16*j, msg)
    line(529, "Qué se verificó", "Helvetica-Bold", 15)
    line(551, evidence.split(". ")[0] + ". Se compiló la APK de pruebas de interfaz.")
    line(568, "Firma de desarrollo verificada para Android 10. No sirve para actualizar la edición privada.")
    line(585, "Pendiente en Galaxy S9+ ARM64: instalación, micrófono, alertas, batería y accesibilidad.")
    pdf.setFillColor(HexColor("#EFF4FA"))
    pdf.roundRect(28, h-788, w-56, 175, 9, stroke=0, fill=1)
    line(638, "Identificación de la compilación", "Helvetica-Bold", 13, ink, 42)
    line(660, f"{APP_ID}    /    {size:,} bytes", "Courier", 10, slate, 42)
    for i,(key, value) in enumerate([("Commit en GitHub", commit), ("SHA-256 de la APK", digest), ("SHA-256 del certificado de prueba", signer)]):
        line(681+37*i, key, "Helvetica-Bold", 9, teal, 42)
        line(695+37*i, value, "Courier", 10, ink, 42)
    line(819, "PROYECTO CERO    /    BIM BAM                                          EDICIÓN DE PRUEBA    ·    1 / 1", "Helvetica-Bold", 9, slate)
    pdf.save()


if __name__ == "__main__":
    apk, = Path("app/build/outputs/apk/debug").glob("*.apk")
    signer = verify(apk)
    digest = sha256(apk.read_bytes()).hexdigest()
    evidence = test_evidence()
    print(evidence, "bytes", apk.stat().st_size, "SHA-256", digest, "cert", signer)
    OUT.mkdir(parents=True, exist_ok=False)
    master(OUT / (NAME + "_MASTER.pdf"), git("rev-parse", "HEAD"), evidence, signer, digest, apk.stat().st_size)
    shutil.copyfile(apk, OUT / (NAME + ".apk"))
