# BIM BAM 4.62 privada · Base estable 106

El propietario confirmó el 9 de diciembre de 2026 que la compilación privada 106 se instaló correctamente en un Samsung Galaxy S9+ con Android 10. Esta evidencia corresponde a instalación limpia. La actualización conservando datos requiere la prueba 106 → 107.

- Repositorio `francoteran-create/despertador-flash-android`
- Restauración `bim-bam-4.62-106`, commit `0375e005ba54c0a1d698ce3f7a4ae183dd9cc442`
- Paquete `com.despertadorflash.beta427`, versión 106, SDK mínimo 24, ABI `arm64-v8a`
- SHA-256 APK `5ccba76e522570e134197468777f9084a64d6c011357ef966180c7bad52c2525`
- SHA-256 certificado `4f115913a45b8f85a4f9fc635975bd901cff0155e3b64a174989b277f1f93092`

Gradle genera una APK autónoma con `abiFilters 'arm64-v8a'`, sin splits. Empaqueta las nueve bibliotecas JNI con DEFLATE y el manifiesto permite extraerlas al instalar. Los bytes de las bibliotecas coinciden con la reconstrucción de 4.61. La pista privada original se incorpora localmente como `assets/private/opening.mp3` y se guarda sin compresión dentro de la APK. Se conserva el certificado aprobado y la APK conserva su alineación y firma v2 verificables en API 29. Estos cambios describen el instalador confirmado. La causa exacta del rechazo de la 4.62 anterior sigue sin confirmarse.

El almacén original y su respaldo binario se conservan con acceso restringido en Cloud. El repositorio contiene la huella pública. La clave, su copia y el archivo de audio privado se administran fuera de los artefactos y commits de esta base.

## Entrega y prueba 106 → 107

1. Conservar la 106 instalada. Registrar el perfil, una alarma y un ajuste de prueba. Crear y verificar un respaldo de los datos antes de probar.
2. Abrir la APK 107 desde el teléfono y aceptar la actualización. Con ADB en un equipo conectado, usar `adb install -r BIM_BAM_4_62_PRIVADA_ARM64_107.apk`. Evitar desinstalar, borrar datos o permitir un downgrade.
3. Comprobar que el paquete muestra `versionCode=107`, verificar que el perfil, la alarma y el ajuste se conservan y comprobar la apertura con música privada. Registrar el resultado y cualquier error exacto.
4. Si Android rechaza la actualización, conservar la 106 instalada y registrar el diagnóstico. La etiqueta de restauración recupera el código fuente. Una instalación de la 106 sobre la 107 requeriría un procedimiento de recuperación con respaldo de datos.

El empaquetador privado verifica firma aprobada, paquete, SDK, manifiesto autónomo, extracción y compresión de bibliotecas ARM64, integridad y alineación del ZIP, y el hash de la música. Para una actualización también exige el mismo certificado y un código de versión estrictamente superior al de la APK de referencia. La entrega genera la APK individual y un ZIP con los mismos bytes y el MASTER PDF.
