# Pruebas de aceptación en Galaxy S9+ con Android 10

1. Verificar un respaldo de los datos. Conservar instalada la 106 y abrir la APK 108. Aceptar Actualizar. Con ADB, el equivalente es `adb install -r BIM_BAM_4_63_PRIVADA_ARM64_108.apk`.
2. Confirmar que el perfil, una alarma, un ajuste y las señas personales se conservaron. Verificar la pista de apertura sin red.
3. Crear una alarma descartable, editarla y desactivarla. Cancelar el primer intento de eliminación y confirmar el segundo. Crear otra en el espacio liberado y revisar sus valores iniciales.
4. Verificar el avatar, el orden del menú, TalkBack y los textos con fuente grande. En señas, comprobar BETA y el aviso con el reconocimiento y el diccionario intactos.
5. Habilitar una orden de volumen. Mantener un gesto hasta confirmar y comprobar que ejecuta una vez. Bajar la mano y repetir. Probar dos manos, apagar el interruptor, bloquear la pantalla y cambiar de actividad. Verificar el indicador de cámara y la liberación de la captura. Probar linterna con ambas cámaras y una alarma concurrente.
6. Registrar minutos de uso, temperatura, batería y cualquier mensaje de Android. La validación estática de paquete, certificado y versionCode no sustituye esta prueba.
