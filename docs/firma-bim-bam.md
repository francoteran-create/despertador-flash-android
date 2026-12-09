# Firma de actualización de BIM BAM

La distribución usa el paquete `com.despertadorflash.beta427`. Android 10 comprueba la identidad del firmante al instalar una actualización. Para elegir la clave, verificá el certificado de la APK instalada o de la copia exacta que se usó para instalarla. Compará su SHA-256 con la del certificado en el almacén existente. La clave privada no se puede recuperar a partir del certificado incluido en la APK. Conservá la instalación y sus datos mientras se verifica la coincidencia.

## Certificados identificados

| Compilación | SHA-256 del certificado |
| --- | --- |
| 4.60 GitHub Actions | `4ef60c4aa35fd5e6f75a880161bdba73a8a8d8d0d8a40817b8860111c707aa31` |
| 4.61 GitHub Actions | `ff3652c063823f62f3bdeeec2f0226ae8c2ad9e114e9d763114abfffc2bb11e8` |
| 4.62 GitHub Actions | `97b19eb82164d9560945998f93d7c9535f976cf5d0906bd738809275c8f3c298` |
| 4.61 local y 4.62 privada de Cloud | `4f115913a45b8f85a4f9fc635975bd901cff0155e3b64a174989b277f1f93092` |

Las tres descargas públicas se verificaron con apksigner para API 29. El almacén localizado en Cloud corresponde a la firma local. [Auditoría de los artefactos públicos](https://github.com/francoteran-create/despertador-flash-android/actions/runs/48174458763)

La ejecución de la 4.61 pública usó el firmado de desarrollo de Gradle en un runner alojado por GitHub y solo subió el ZIP. El almacén de ese runner no está en la entrega y no se encontró un respaldo correspondiente a su certificado. La clave conservada en Cloud se importó a un almacén dedicado con una contraseña nueva y el mismo certificado local. Es la firma de destino de la migración.

## GitHub Actions

La huella pública del certificado autorizado está fijada en `config/bim-bam-signer.sha256`. Usá los secretos del entorno `bim-bam-distribution` para `BIM_BAM_KEYSTORE_B64`, `BIM_BAM_KEYSTORE_PASSWORD`, `BIM_BAM_KEY_ALIAS` y `BIM_BAM_KEY_PASSWORD`. El primero contiene el almacén existente codificado en Base64.

El flujo de entrega se ejecuta por despacho manual. Verifica el certificado del almacén antes de compilar, elimina su copia temporal al terminar y vuelve a verificar el certificado de la APK para Android 10 antes de crear y publicar el ZIP. Si falta la firma aprobada, la entrega falla.

El propietario puede crear el entorno en el repositorio, en **Settings → Environments → New environment**. Nombralo `bim-bam-distribution`. En **Deployment branches and tags**, elegí **Selected branches and tags** y agregá la rama revisada `bim-bam-4.62-firma`. A partir de ahí, para que Cloud pueda cargar los secretos, vinculá un token de GitHub de acceso granular al repositorio con **Environments: Read and write** como secreto de Cloud `BIM_BAM_GITHUB_ADMIN_TOKEN`. Si la misma credencial también debe crear el entorno, GitHub pide **Administration: Read and write** para ese paso. El token se crea en el perfil de GitHub, en **Settings → Developer settings → Personal access tokens → Fine-grained tokens**. Mantené el almacén y las contraseñas fuera del repositorio y del chat.

Una sesión de confianza con ese permiso puede cargar los valores por la entrada estándar de `gh secret set --env bim-bam-distribution`. Tras configurar el entorno, ejecutá el flujo desde una rama autorizada y verificá la huella en el MASTER de la entrega. Los binarios públicos siguen excluyendo el audio de apertura.

## Variante privada local

Configurá `BIM_BAM_KEYSTORE` con la ruta del almacén existente y `BIM_BAM_KEYSTORE_PASSWORD`, `BIM_BAM_KEY_ALIAS` y `BIM_BAM_KEY_PASSWORD` en la sesión privada. Usá una copia de trabajo separada para la variante con música.

```sh
gradle --no-daemon :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest \
  -PprivateOpeningAudioDir=/ruta/privada/assets
python3 scripts/build_delivery.py --private-from /ruta/a/la/apk-anterior.apk
```

El directorio de assets debe contener `private/opening.mp3` con el audio original. Ejecutá también la suite Python indicada en AGENTS y guardá su salida en `build/python-tests.log`. El empaquetado coteja la pista original, el certificado de ambas APK, el identificador de paquete y los códigos de versión. La prueba física de actualización queda para un dispositivo de prueba con la instalación de referencia.
