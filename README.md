# Calderilla

App Android nativa (Kotlin, Jetpack Compose, Room) para anotar gastos diarios. Sin cuentas ni servidores.

- **Anotar:** importe y toque en la categoría; ese toque guarda. También desde el widget, el botón de ajustes rápidos y la pulsación larga en el icono.
- **Gastos:** desliza un gasto a la izquierda para editarlo, archivarlo o eliminarlo. Lo archivado sale de la lista, pero sigue contando en los totales.
- **Comparar:** cada categoría frente al mes anterior; el mes en curso, frente a los mismos días. Al tocar una categoría se ven sus últimos 6 o 12 meses.
- **Presupuestos y gastos fijos:** en Ajustes, un límite mensual por categoría y gastos que se anotan solos.
- **Buscar:** por nota, categoría o importe en todos los meses, desde la lupa de Gastos.
- **Widget:** según su tamaño muestra el total de hoy, el del mes, las categorías más usadas y los presupuestos. Los importes se pueden ocultar.
- **Copia de seguridad:** un archivo JSON sin cifrar con todo lo anotado. Restaurar une la copia con lo que haya, sin pisar lo más reciente.
- **Tu nombre:** en Ajustes, para que los demás móviles vean quién anotó cada gasto.
- **Sincronizar:** dos móviles se vinculan con un código QR y se pasan los gastos directamente, cifrados con AES-256-GCM: por la red local (TCP, mDNS) o por Bluetooth (BLE L2CAP, Android 10 o posterior), que también sirve si una VPN bloquea la red local. Con la app cerrada (Android 12 o posterior) lo hacen solos por Bluetooth al estar cerca: cada móvil se anuncia, y solo busca al otro el que tiene algo pendiente de enviar.
- **Conflictos:** gana la edición más reciente de cada gasto; los borrados también se propagan.

## Instalar

Descarga el APK de la última release en el móvil, ábrelo y acepta instalar apps de origen desconocido. Requiere Android 8 o posterior; la sincronización por Bluetooth, Android 10.

## Compilar

Requiere JDK 21 y el SDK de Android (`sdk.dir` en `local.properties`).

    ./gradlew assembleRelease testDebugUnitTest lintDebug

El APK queda en `app/build/outputs/apk/release/`. Se firma con `~/.android/debug.keystore`: conserva ese archivo, porque Android solo actualiza la app si la firma coincide.

## Dónde está cada cosa

- `data/`: base de datos, importes y exportación CSV
- `sync/`: protocolo cifrado, red local, Bluetooth y vinculación
- `ui/`: pantallas
- `quick/`: widget, ajustes rápidos y panel para anotar
