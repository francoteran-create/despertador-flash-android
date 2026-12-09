# Migración a la firma persistente de BIM BAM 4.62

Este procedimiento es para la **4.61 pública de GitHub Actions**. Si tu 4.61 se compiló en Cloud y Android acepta actualizarla, instalá la 4.62 encima. La variante privada de esta entrega usa el paquete `com.despertadorflash.beta427` y el certificado SHA-256 `4f115913a45b8f85a4f9fc635975bd901cff0155e3b64a174989b277f1f93092`.

## 1. Respaldá la 4.61 sin desinstalarla

En una computadora de confianza, instalá Android Platform Tools y Python 3.11 o posterior. Extraé el ZIP. Conectá por USB el Galaxy S9+ en el perfil principal, habilitá la depuración USB y aceptá la autorización del dispositivo. Antes de copiar, guardá cualquier conversación en curso y detené la escucha. Hacé el respaldo cuando puedas interrumpir temporalmente las alarmas de BIM BAM.

```sh
adb devices
python3 migrate_bim_bam.py backup respaldo-bim-bam
python3 migrate_bim_bam.py verify respaldo-bim-bam
```

El respaldo local conserva las preferencias, alarmas, perfil, registros de transcripción, sonidos personales, gestos, diccionarios y archivos privados de la app. También conserva la APK anterior para poder volver a instalarla. El script comprueba que el respaldo contiene archivos y verifica sus sumas de integridad. Guardá una segunda copia privada y corré `verify` sobre ella. El respaldo puede contener conversaciones u otros datos sensibles.

**Si falla `run-as`, la copia de la APK anterior, o la verificación, conservá la instalación actual y detené el procedimiento.** Como respaldo adicional, los Registros y Ajustes permiten exportar desde la propia app, con un alcance más acotado.

Si pausás el proceso antes de desinstalar, volvé a abrir la 4.61 y reactivá las alarmas programadas.

## 2. Instalá y restaurá

Solo después de verificar las dos copias, desinstalá la 4.61 pública e instalá la APK privada incluida. El cambio de certificado requiere este reemplazo una sola vez. Dejá cerrada la nueva instalación hasta restaurar.

```sh
python3 migrate_bim_bam.py restore respaldo-bim-bam --apk BIM_BAM_4_62_PRIVADA_ARM64.apk
```

El script comprueba que es el mismo teléfono y que la APK instalada coincide con la indicada. Verifica la copia temporal antes de incorporarla y coteja los archivos restaurados con el respaldo. Si ya encuentra datos en la nueva instalación, los conserva y detiene la restauración.

## 3. Comprobá tus datos y reactivá permisos

Abrí BIM BAM y revisá Registros, Ajustes, tu perfil, Diccionario y Mis sonidos. Volvé a conceder los permisos del sistema que uses y, si habías elegido una carpeta de exportación, volvé a seleccionarla. Desactivá y reactivá cada alarma guardada para programarla en Android y probá un aviso. Las autorizaciones Android, la escucha en curso, temporizadores y avisos pendientes requieren activarse nuevamente. Los archivos que ya exportaste a Documentos u otra carpeta externa siguen en esa carpeta. Conservá el respaldo hasta comprobar la migración.

Si necesitás volver a la versión anterior, conservá las copias antes de quitar la nueva instalación. Instalá `anterior-base.apk` del respaldo y ejecutá `restore` indicando esa misma APK. Si hay APK divididas en el respaldo, instalalas juntas con `adb install-multiple`. El script verifica por separado la restauración.

El respaldo y la recuperación se probaron con la 4.61 oficial en un emulador Android 11 compatible con ARM64. La prueba completa de migración a la 4.62 en un Galaxy S9+ con Android 10 sigue pendiente.
