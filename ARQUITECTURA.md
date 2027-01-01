# Vigía Móvil: arquitectura

**Estado: versión 0.3.1.** Probada en un teléfono con Android 14, sin root. App para uso personal, instalada desde
un PC y no desde Play Store.

## En pocas líneas

- App nativa en Kotlin y Compose, **sin permiso de internet** y **sin servicio permanente**.
- Lee el historial que Android ya guarda, al abrirla y cada pocas horas, y lo conserva en una base SQLite
  dentro del teléfono.
- Un paso único desde el PC, por cable USB, permite saber qué app usó la cámara, el micrófono y la
  ubicación. **Comprobado en el teléfono.**

## Qué se puede ver y qué no

"Comprobado" significa que la app de prueba lo leyó en el teléfono. "Por probar" significa deducido de la
documentación o del código de Android.

### Con solo instalar la app
- Apps instaladas, sus permisos y desde dónde se instaló cada una.
- Protección: servicios de accesibilidad, administradores y teclados activos, bloqueo de pantalla y fecha del
  parche de seguridad. Los accesos especiales (mostrar sobre otras apps, todos los archivos, instalar apps),
  por probar.
- Conexiones del teléfono: redes activas, IP, DNS, rutas, DNS privado y si hay VPN.
- Batería (nivel, temperatura, corriente y ciclos si el teléfono los informa), memoria total y libre, estado
  térmico general y velocidad de red total.
- Que la cámara o el micrófono están en uso, **sin saber qué app** y solo con Vigía abierta en pantalla.

### Activando "Acceso de uso" en Ajustes
- Qué apps se usaron y cuándo, y cuándo arrancaron sus servicios visibles en segundo plano.
- Datos de red por app, en tramos de 2 horas.
- Espacio que ocupa cada app.

### Con el paso desde el PC (comprobado)
`adb shell pm grant` de `DUMP`, `PACKAGE_USAGE_STATS` y `BATTERY_STATS`. No hace falta `GET_APP_OPS_STATS`.
La app lee todo desde su propio proceso, con APIs públicas y sin Shizuku.

| Dato | Lo que se lee |
|---|---|
| Línea de tiempo de cámara, micrófono y ubicación | 7 días, con hora al minuto |
| Último acceso de cada app a fotos, contactos, portapapeles y demás | Separado por primer y segundo plano, hay fechas de hace más de un año |
| Informes de cámara y de grabación de audio (qué app abrió qué) | Se leen |
| Memoria por app | Actual e historial de unas 24 horas |
| Tiempo de CPU, batería estimada en mAh, cierres de apps | Se leen |
| Temperaturas en grados | Se leen |

No se pudo: recuentos de accesos por tramos de tiempo (exige `READ_DEVICE_CONFIG`), el informe del servicio de
ubicación (no hace falta, la línea de tiempo cubre la ubicación), y `meminfo` y `cpuinfo`.

### Solo con Shizuku (app auxiliar con permisos de consola)
- Conexiones abiertas por app, con IP y puerto, sin VPN. No ve dominios y pierde las muy cortas.
- Cerrar apps a la fuerza y quitar permisos sin salir de Vigía.
- Bloquear la red de una app: existe en versiones posteriores de Android 14, por probar.

### Con una VPN local
- Cada conexión de cada app, con dominio cuando es visible. **Android solo admite una VPN a la vez:**
  apagaría otra VPN, como un bloqueador de anuncios.

### Imposible o descartado
- **Historial del navegador.** Android no lo entrega. Una VPN vería como mucho dominios. Un servicio de
  accesibilidad podría leer la barra de direcciones, pero también todo lo demás en pantalla, contraseñas
  incluidas: lo descarto.
- Contenido de lo que envían o reciben las apps.
- Qué foto o archivo concreto abrió una app.
- La hora de **cada** acceso a fotos, contactos o portapapeles, y cuántos hubo: solo queda el último por estado.
- Accesos indirectos a nombre de quien los pidió: si una app abre la cámara del sistema o el selector de
  fotos, figura esa otra app. La ubicación puede figurar como Google Play.
- Cerrar otras apps sin Shizuku. Sí se puede abrir su pantalla de Ajustes para detenerlas a mano.
- Porcentaje de CPU total por vía oficial. No lo mostraremos inventado.
- Historial continuo de CPU, memoria y temperatura sin un servicio permanente. Habrá muestras cada pocas
  horas y datos en vivo mientras mires la pantalla.

## Depuración del teléfono

- El camino elegido usa solo el cable: la depuración inalámbrica no hace falta.
- Conviene apagar la depuración USB al terminar de instalar. Los permisos siguen tras reiniciar; falta comprobarlo
  con la depuración apagada.

## Caminos considerados

| Camino | Qué gana | Qué cuesta |
|---|---|---|
| A. Solo permisos normales y acceso de uso | Simple, sin PC | No dice quién usó cámara, micrófono ni ubicación, que es el centro del proyecto |
| **B. A más el paso por USB (elegido)** | Quién y cuándo para cámara, micrófono y ubicación; consumo por app; sin internet ni servicio permanente | Hay que repetir el paso si desinstalas. Son permisos potentes |
| C. B más Shizuku | Conexiones en vivo, cerrar apps, quitar permisos | Otra app, depuración activa, hay que arrancarlo tras reiniciar, poco mantenimiento |
| D. B más VPN propia | Dominios por app | Apaga otra VPN, necesita permiso de internet, más batería y bastante código de red |

**Elegido: B**, confirmado por la prueba. Shizuku queda para funciones opcionales posteriores.

## Stack

| Pieza | Elección | Por qué |
|---|---|---|
| Lenguaje | Kotlin 2.5.0 | Ninguna medición pide Rust o C++ |
| Pantallas | Jetpack Compose y Material 3, con ViewModel | Lo habitual en Android |
| Android | `minSdk` 34, `targetSdk` 36, `compileSdk` 37.1 | Solo podemos probar en Android 14 |
| Compilación | AGP 9.5.3, Gradle 9.6.0, JDK 21 | Versiones estables al empezar |
| Lectura del sistema | APIs del SDK y `Debug.dumpService` | Públicas, sin trucos para saltar restricciones |
| Base de datos | SQLite del sistema, sin Room | Menos peso; la lógica se prueba aparte |
| Recolección | `JobScheduler` del sistema | Sin dependencias ni proceso residente |
| Objetos | `AppContainer` a mano | Sin Hilt ni Koin |
| Librerías | Solo AndroidX, Compose y corrutinas; JUnit para pruebas | Sin analítica ni código de terceros |
| Entrega | R8, versión no depurable | Arranque, tamaño y seguridad. Sin perfil de arranque propio: lo medido no lo pide |

## Módulos

```
:app ──depende de──▶ :core (Kotlin puro, sin Android)
 ├── ui/        pantallas y ViewModels
 ├── data/      una fuente por nivel de permiso, repositorios, SQLite
 ├── collect/   la tarea periódica
 └── AppContainer
```

`:core` contiene los modelos, los lectores de la salida de `dumpsys`, la eliminación de duplicados, los
resúmenes y las reglas de alerta. Todo eso se prueba con JUnit sobre muestras con el formato real de los
informes, con nombres de apps inventados. Si un formato no
se reconoce, la app dice "no disponible" en vez de adivinar.

```
Android ya guarda: uso de apps, red por app, accesos a cámara, micrófono y ubicación
        │  se lee al abrir y cada pocas horas
        ▼
data/ (fuentes) ──▶ :core (interpreta, quita duplicados, alerta) ──▶ SQLite ──▶ pantallas
Batería, memoria y velocidad en vivo: solo con la pantalla visible
```

Pantallas: Resumen, Apps, Sensibles (línea de tiempo), Red, Equipo, Protección y Alertas.

## Decisiones

### Sin servicio permanente
Lo que el teléfono guarda por su cuenta: 9 días de eventos de uso, 104 de red por app, 7 de cámara, micrófono
y ubicación, y unas 24 horas de memoria por app. Leerlo cada 6 horas gasta mucha menos batería que vigilar.
La tarea sobrevive a los reinicios. "Cada 6 horas" es un objetivo, no una garantía: si no abres Vigía en 8
días, Android [puede limitarla a una vez al día](https://developer.android.com/topic/performance/appstandby).
Para evitarlo conviene dejar su batería "Sin restricciones" y desactivar "Pausar actividad si no se usa".
Los huecos se mostrarán como huecos, no como "sin actividad". La memoria es lo primero que tendría huecos.

### Los informes del sistema se leen sin alterarlos
Se leen con `Debug.dumpService`. Nunca se usa `--checkin` ni otra opción que borre o reinicie estadísticas.
Leer el informe de accesos tarda menos de 1 segundo (920 KB). Se procesa línea a línea según llega, sin
guardarlo entero en memoria.

### Los informes lentos se comparten
Quien pide un informe que ya se está leyendo espera ese resultado, y los de memoria y batería se reutilizan
durante 1 minuto. Por qué: cancelar una corrutina no detiene un `dumpsys`, así que pulsar "Actualizar" varias
veces o abrir varias apps lanzaba copias a la vez.

### Sin permiso de internet
La app no puede abrir conexiones propias, y la compilación falla si el permiso aparece en el manifiesto final.
El manifiesto pasa por esa comprobación antes de empaquetarse, así que tampoco `installRelease` ni
`bundleRelease` la saltan. Esto no impide que un dato salga compartiéndolo con otra app, así que Vigía no lo
hará sin que se lo pidan. Con Shizuku la garantía ya no se comprueba solo mirando el manifiesto.

### Cada dato dice de dónde viene
La interfaz distingue lo medido de lo deducido y explica qué falta activar cuando un dato no está
disponible. Un acceso a la cámara nunca se atribuye a una app por adivinanza.

### Las alertas avisan, no bloquean
No son en tiempo real: pueden llegar horas después. Casos: app nueva con permisos sensibles, acceso en segundo
plano (según el estado que Android anota en cada acceso), permiso de cámara o micrófono que recibe una app que
ya estaba, y accesibilidad o administrador nuevos. Para el de permisos se recuerda, en `state`, qué apps tenían
cámara o micrófono en la lectura anterior y cuáles estaban instaladas: una que ya estaba y recibe su primer
permiso sensible se avisa como "recibió permiso", no como app nueva. No va en la copia, como el resto de
referencias de la instalación.

El acceso en segundo plano no avisa si la app venía con el teléfono (los servicios de Google usan la ubicación
continuamente y taparían todo lo demás) ni si tenía un servicio activo, como una navegación. Para que eso no
quede oculto, la pantalla de Alertas lo dice, Resumen cuenta aparte lo de las apps del sistema y las filas
marcan "con un servicio activo, sin estar en pantalla".

### El historial dice hasta dónde está completo
Android guarda cada acceso de cámara, micrófono y ubicación solo 7 días; de antes, y de los demás recursos,
solo el último de cada app. Lo anterior a la primera lectura (menos esos 7 días) y los huecos entre lecturas se
marcan "sin historial completo", y ahí las filas dicen "Último acceso conocido" o "Al menos N accesos". Dos
operaciones de un recurso en el mismo minuto (ubicación exacta y aproximada) cuentan como un acceso, y un
intento rechazado no cuenta como acceso.

### Lectura de informes: ante la duda, "no disponible"
Los lectores de `:core` recorren cada informe una vez, línea a línea. Si no reconocen ni un dato (otro formato,
texto vacío o falta de permiso) devuelven "no disponible", nunca una lista vacía que parezca "sin actividad".
Un estado o una marca de acceso desconocidos se ignoran en vez de atribuirlos por adivinanza. Al quitar
duplicados (misma app, operación y minuto) gana la hora exacta y, a igualdad, el acceso en segundo plano,
para no ocultarlo.

### Recolectar y guardar: una vez, entero o nada
La app abierta y la tarea periódica comparten un solo recolector, que nunca corre dos veces a la vez, y todo lo
de una recolección se escribe en una transacción: si se corta, la siguiente repite y no se pierde ningún aviso.
Un informe que no termina en 20 segundos se descarta, porque a medias parecería completo. La primera vez se
guarda el historial pero no se avisa de lo que ya estaba. "App nueva" es la instalada después de esa primera
vez, y se avisa cuando recibe un permiso sensible (recién instalada no tiene ninguno). La última recolección
cuenta como hueco si ya pasaron más de 7 días. Los accesos de más de 90 días no se guardan, tampoco el "último
acceso" antiguo que Android aún recuerda. La lista de apps se lee con una sola llamada y se guarda en memoria.

### Los permisos potentes se protegen
`DUMP`, `PACKAGE_USAGE_STATS` y `BATTERY_STATS` dan acceso amplio a información del sistema. Por eso: sin
internet, sin componentes expuestos salvo la pantalla de inicio y los de AndroidX protegidos por permiso de
sistema, sin ejecutar órdenes que vengan de fuera, y de `dumpsys` se guarda solo lo necesario (nunca
coordenadas). La clave de firma se tiene que conservar: si cambia, hay que desinstalar y se pierde el
historial. Hoy la versión de uso se firma con la clave de depuración del PC que compila (`~/.android/debug.keystore`):
**conviene guardar una copia**. Pasar a una clave propia está pendiente de decidir. Como una app puede ponerse
el nombre de otra, las alertas y la línea de tiempo muestran también el nombre del paquete.

### Pantallas: sin librería de navegación ni de iconos
La pila es una lista de textos guardada con la actividad, con `BackHandler` desactivado en Resumen para que el
gesto de "atrás" siga funcionando. Los pocos iconos son vectores propios. Así no entran dependencias nuevas.
Vigía lee el historial al abrirse o al volver a ella si pasaron 10 minutos o cambiaron los permisos, nunca en
bucle. Solo se repite, y con la pantalla visible, lo que es de ahora: la muestra barata de Equipo cada 3
segundos, "Ahora mismo" y las apps en marcha cada 5, y la velocidad de red cada 2.
Además, cada pantalla relee lo suyo al volver a ella, para no dar por actual lo de antes; los informes lentos
de Equipo solo si tienen más de un minuto, y muestran cuándo se leyeron.
Ordenar las apps por último acceso mira los últimos 30 días y solo cuando se pide, para no cargar en memoria
todo el historial. Donde no hay lectura se dice "sin datos" o "no disponible", nunca un cero.

### Historial protegido por el cifrado del teléfono
El almacenamiento privado ya está cifrado y otras apps no lo leen. No uso SQLCipher: añade librería nativa,
memoria y batería, y no protege contra código que corra como la propia app. Sin copias de seguridad
automáticas. Se guardan 90 días. Desinstalar o perder el teléfono borra el historial, salvo lo que esté en una
copia exportada.

### Copia del historial: a mano, cifrada con contraseña
Desde Resumen se exporta y se restaura con el selector de archivos del sistema, sin permiso de almacenamiento.
Va todo lo que es historial (accesos, lecturas, alertas, muestras del teléfono y por app). La referencia para
detectar apps, accesibilidad y administradores nuevos no va: es de cada instalación, y restaurarla en otro
teléfono provocaría avisos de todo.

- **Formato** (`:core`, `backup/`): "VIGIABAK", versión, sal de 16 bytes, vector de 12 y el contenido binario
  (versión 1, o 2 si trae avisos de permiso recibido, que la 0.1 no entiende: así dice "formato desconocido" y no
  "archivo dañado") cifrado con AES-256-GCM, que autentica también esa cabecera. La clave sale de la contraseña con
  PBKDF2-HMAC-SHA256 y 600 000 vueltas, lo que
  [recomienda OWASP](https://cheatsheetseries.owasp.org/cheatsheets/Password_Storage_Cheat_Sheet.html)
  (consultado el 24 de diciembre). Las vueltas van fijadas por la versión, no en el archivo, para que un archivo
  ajeno no pueda pedir horas de cálculo. Sin comprimir ni librerías: `DataOutputStream`.
- **El archivo es de fiar solo hasta cierto punto:** tope de 32 MB, cada cantidad y longitud se comprueba antes
  de reservar memoria, y una versión desconocida se rechaza. Con GCM no se distingue una contraseña mala de un
  archivo alterado, y así se dice.
- **Restaurar solo añade,** en una transacción. Ante una fila con la misma clave gana la que ya estaba. No
  entra lo de más de 90 días (la siguiente lectura lo borraría) ni nada fechado en el futuro, que ocuparía el
  sitio de un registro real. De las alertas solo entran las que traen la clave que Vigía les habría puesto, y
  se guardan con un prefijo (`copy|`) para que no callen los avisos de este teléfono. No genera avisos.
- **Las lecturas de una copia no cuentan como hechas aquí** (`collection.restored`): ni para "Última lectura",
  ni para los huecos, ni para decidir de qué avisar. Vigía no sabe de qué teléfono es una copia, así que
  prefiere marcar "sin historial completo" de más, también tras reinstalar, que dar por leído lo que no leyó.
- **Nada de fuera elige el archivo.** Android entrega los datos extra con los que se abre la actividad como
  estado inicial de los ViewModel, y la actividad es visible para otras apps: se borran al crearla, y solo se
  aceptan direcciones `content://`.
- **Primero el archivo y después la contraseña,** para que ninguna contraseña tenga que esperar mientras está
  el selector, aunque Android cierre la app entretanto. No se guarda y se borra de memoria tras usarla (el
  campo de texto puede dejar copias hasta que Android las recoja). Si se abandona una exportación sin tocar
  "Cancelar" ni "atrás" (cerrando la app, por ejemplo), puede quedar un archivo vacío; la tarjeta de la
  contraseña avisa de que la copia todavía no está guardada.
- **Límites:** no hay copia automática. Con la copia de otro teléfono, sus muestras se
  mezclan con las de este (la pantalla lo avisa), y lo que pasara allí después de la copia no está y puede no
  aparecer como hueco. La contraseña es la única protección si el archivo sale del teléfono: cuanto más larga,
  mejor.

### El estado del teléfono se anota en cada lectura
Cada recolección guarda una muestra de batería, temperatura de la batería, memoria en uso y almacenamiento, y
Equipo la resume por día. No pide permisos ni cuesta casi nada. Son muestras cada varias horas, no un registro
continuo, y la pantalla lo dice.

La muestra incluye la conexión: si la red era Wi-Fi o móvil, o no había ninguna, y si había VPN y DNS privado.
Sin direcciones IP ni nombres de red. Equipo dice en cuántas lecturas del día se vio cada cosa, nunca cuánto
tiempo. Las muestras anteriores quedan "sin dato". En segundo plano Android puede no decirle a una app cuál es la
red en uso: si no la dice y aun así hay alguna con internet, no se anota nada, para no llamarlo "sin conexión".

### Memoria y batería por app: como mucho una muestra cada 12 horas
Android solo guarda la memoria de unas 24 horas y la batería desde la última carga, así que Vigía las anota en
`app_day`, una fila por día y app. Sus dos informes gastan CPU: solo se piden si el último intento de esta
instalación tiene 12 horas o más (salga bien o no), a la vez, después de guardar y avisar lo demás, y
comparten lectura con las pantallas, que no los esperan para mostrar lo recién guardado. Dos muestras de un día
se juntan con el valor mayor de cada dato y la hora más nueva. La batería es el acumulado desde la última carga
completa en el momento de leer, no lo gastado ese día (restar muestras daría cifras falsas si hubo una carga en
medio), y la pantalla lo dice. Con identidad compartida la fila va a nombre del paquete principal, con la misma
regla que las listas de Equipo. Una app desinstalada conserva sus filas.

### Los datos por día no se guardan
Android ya guarda el tráfico, así que se le pide al abrir la pantalla: el de una app, por UID, dentro de su
Historial; el de todo el teléfono, en Red, para los últimos 30 días, en otro hilo y solo con la pantalla visible.
Cada tramo de unas 2 horas cuenta para el día en que cae su mitad, sin pasar de ahora. La consulta por app
solo devuelve tramos que caben enteros en lo pedido (visto en el código de Android 14, falta en el teléfono):
por eso se pide con un día de margen, para no perder el tramo en curso. Un día sin un solo byte anotado se muestra
como "Sin registro", no como cero: no se puede distinguir entre no haber tráfico, teléfono apagado y registro
borrado. De una app desinstalada Android ya no da sus datos.

### La base de datos solo se amplía
La versión 3 añade columnas a `device` y la tabla `app_day`; la 4, la columna `restored` a `collection`. Desde
la 1, la 2 o la 3 no se toca ninguna fila; probado en el PC ejecutando las mismas sentencias en SQLite, falta en
el teléfono.

### Lo que Android responde distinto a lo esperado
`AppOpsManager.permissionToOp` devuelve `null` para "Acceso de uso" (visto en este teléfono), así que esa
operación se nombra a mano. En Protección, las apps que venían con el teléfono con poderes especiales van
plegadas para que no tapen a las instaladas.

### Lo que pasa ahora se lee de tres informes, solo con la pantalla visible
Procesos (`activity processes`), operaciones en curso (`appops`) y conexiones de sensores (`sensorservice`). No
se guardan. El de sensores no se pide nunca sin `DUMP`, porque Android recuerda la negativa hasta reiniciar.
- **Una lista incompleta no se entrega.** Si el informe de procesos se corta o un registro no se entiende, o no
  están todas las conexiones de sensores que anuncia, es "no disponible". En `appops` se exige que siga después
  de los UID: cortado, diría que nadie usa la cámara.
- **La antigüedad de la memoria es un mínimo:** Android la cuenta sin el tiempo que el teléfono pasó dormido.
- **Identidad compartida:** una fila por UID, y al ordenar las instaladas el valor del grupo va solo al paquete
  principal, para no contarlo varias veces.
- **Velocidad de red:** la documentación no dice si el total de Android descuenta el túnel de una VPN. Falta
  compararlo en el teléfono con una VPN encendida; en la prueba no había VPN.

### "En marcha" y "con sensores" dicen solo lo que Android demuestra
- **Estado 5 de Android** ("servicio en primer plano por un enlace del sistema") y 3 no prueban que la app tenga
  un servicio propio: en las capturas, las apps que salían así no tenían ninguno. Se muestran como "Activa
  por el sistema u otra app".
- **Una conexión de sensor "active" no es una app recibiendo datos:** Android no se los entrega a las apps
  inactivas. Se descartan las que el informe de accesos da por en caché (en las capturas, todas llevaban menos
  de un minuto en segundo plano o estaban inactivas; no cuesta otro informe) y todo si los sensores están
  apagados por privacidad. Como puede quedar alguna inactiva, la tarjeta dice "con sensores activados".
- **Los sensores no retienen lo demás:** se esperan 2 segundos como mucho. Un `dumpsys` atascado no se repite
  hasta que Android lo suelta.

### Las vistas en vivo gastan solo mientras se miran
Se releen con `repeatOnLifecycle`, así que paran al salir o apagar la pantalla; las tarjetas "Ahora mismo" y de
velocidad paran además al desplazarlas fuera. La espera empieza cuando termina la lectura y nunca hay dos a la
vez (`Live`): un `dumpsys` no se puede cortar, así que el que está en marcha termina y su resultado se guarda.
Al volver, un "Ahora mismo" de hace más de 10 segundos no se enseña mientras se relee. La lista en marcha se
conserva hasta 1 minuto para no perder el sitio, y al refrescarse se queda por posición: siguiendo a la fila de
arriba, la pantalla saltaría sola cada vez que esa app cambiara de puesto. Lo que llega mientras se desplaza
espera a que se suelte, y la lista de instaladas hace lo mismo cuando llega la medida. De la memoria se pide solo
la RAM: el almacenamiento libre obliga a Android a recorrer todas las apps.

### Las pantallas no dicen más de lo que se sabe
- **Ahora mismo:** cámara, micrófono y ubicación salen siempre; los sensores, solo si se ve alguno, porque su
  informe puede fallar sin que el resto falle. De cada uno se dice la clase (movimiento, proximidad…), no su
  nombre de fábrica; los propios del fabricante salen como "Otro sensor". "Pidiendo la ubicación", no "leyendo el GPS". Las apps del
  sistema se cuentan aparte y se pueden desplegar.
- **Sin abrir en 30 días**, y no "sin usar": Android anota cuándo una app estuvo en pantalla, y un teclado, un
  widget o un servicio trabajan sin salir. No cuentan las instaladas hace menos de 30 días, y si no se puede leer
  no se enseña ninguna lista.
- **Medidas para ordenar:** se piden al elegirlas y se reutilizan 1 minuto. Sin entrada es "sin dato", nunca cero.
- **Detener y desinstalar:** Vigía no puede detener otra app, abre su información de Android. Desinstalar lo
  confirma Android, y no se ofrece en las apps que venían con el teléfono ni en Vigía.
- La vista elegida en Apps, el orden y el filtro se conservan mientras Vigía siga abierta; al arrancarla de cero
  empieza en "En marcha".

- **Filas cortas, salvedades arriba:** en las listas cada fila lleva el dato y poco más; lo que hay que saber
  para leerlo va una sola vez en una nota sobre la lista.

### Versiones y GitHub
Se trabaja en `main`. Cada versión que llega al teléfono lleva su etiqueta `vX.Y.Z`, ese mismo número en
`versionName`, un `versionCode` mayor que el anterior y una entrada en [CHANGELOG.md](CHANGELOG.md). Nunca se
suben claves, copias exportadas del historial (`*.vigia`) ni bases de datos.

### Sin permiso de fotos
El objetivo es saber quién accede, y eso sale de los registros de accesos, no de leer la galería.

### Sin botón de "limpiar memoria"
Android impide a una app cerrar otras desde Android 14, y cerrar procesos empeora el rendimiento.

## Consumo medido (24 de diciembre, versión con R8, en el teléfono de pruebas)

| Qué | Medido | Meta |
|---|---|---|
| Tamaño del APK | 2,58 MB | menos de 3 MB |
| Arranque en frío | 167 a 195 ms en 5 intentos (487 ms la primera vez tras instalar) | |
| Recolección periódica, con la app cerrada | cerca de 0,8 s de CPU y 30 MB de memoria; termina en menos de 1 s | pocos segundos |
| Memoria con la app abierta | 82 MB en Resumen; 107 MB en la vista más pesada (30 días con apps del sistema) | |
| Desplazamiento en esa vista | 4 de 366 cuadros con retraso | |

La CPU de la recolección es la del proceso de Vigía; no incluye lo que Android gasta en generar el informe.
Se repitió con los historiales nuevos (3 veces): 0,75 a 0,77 s y 30 MB. Cada 12 horas la recolección pide además
los informes de memoria y batería; generarlos le cuesta a Android unos 0,24 s y 0,32 s (medido desde la consola),
y el trabajo extra de Vigía al leerlos está sin medir. El APK pesa 2,58 MB; 0,13 MB son el campo de contraseña de
Compose (`SecureTextField`), que evita tener la contraseña en un `String` que no se puede borrar.
Una muestra de los accesos de cámara y micrófono de ese día coincide con el informe del sistema.

Gasto de batería (0.3.1, estimación de Android, no medida de corriente), en unas 7 horas, 5 de ellas sin cable:
0,008 mAh (0,8 s de CPU), con una lectura periódica y sin abrir la app. A cuatro lecturas al día serían unos
0,03 mAh, cerca del 0,001 % de la batería (extrapolado). No incluye el gasto de Android al generar los informes ni
las vistas en vivo. Sin servicio permanente y con los datos en vivo detenidos al salir de la pantalla.

### Vistas en vivo del paso 1 (25 de diciembre)

APK de uso: 2,63 MB. CPU gastada por minuto con la pantalla a la vista. La columna de Android resta lo que
`system_server` gasta igual con una pantalla quieta de Vigía:

| Vista | Vigía | Android, de más |
|---|---|---|
| Resumen, con "Ahora mismo" | 0,8 s | 1,8 s |
| Apps, "En marcha" | 1,7 s | 1,6 s |
| Red, con la velocidad | 1,6 s | 0,4 s |
| Pantalla quieta (referencia) | 0,1 a 0,2 s | |

La peor suma unos 3,4 s por minuto, cerca del 6 % de un núcleo. Con Vigía fuera de la pantalla, 0 ms
en 30 s. Memoria del proceso: 74 MB. Son medidas sueltas de 60 s con el teléfono enchufado, no de batería.

## Etapas

0. **Prueba de viabilidad:** hecha.
1. **Base** (apps, permisos, protección, conexiones, uso, red por app, almacenamiento, batería y memoria) y
2. **Auditoría** (línea de tiempo de cámara, micrófono y ubicación, otros accesos, consumo por app y alertas):
   hechas en la versión 0.1.
3. **Conexiones por app** (opcional, se decide después).

Pendiente de las etapas 1 y 2:
- Comprobar que los permisos sobreviven a apagar la depuración USB. Al reinicio sobreviven (30 de diciembre,
  0.3.1): los tres del PC, los avisos, el de Shizuku y la lectura periódica, con el historial completo. El servicio
  de Shizuku hay que iniciarlo otra vez.
- Probado en el teléfono: la actualización de la base, las muestras por app, los datos por día, y guardar y
  restaurar una copia en el mismo teléfono, sin duplicados.
- Copia tras reinstalar: probada en "Vigía prueba" el 30 de diciembre (registros iguales uno a uno a los
  originales; contraseña mala rechazada). Falta con una carpeta en la nube y con 90 días completos.
- Los accesos restaurados de una copia cuentan como ya vistos: si Android los vuelve a entregar, no avisan (visto
  en el código, sin probar).
- Plazo configurable y resúmenes diarios de más de 90 días.
- Cargar la línea de tiempo por tramos, para que 30 días con apps del sistema use menos memoria.
- Clave de firma propia (hoy es la de depuración del PC).
- Probar modo claro y letra grande. La alerta real se probó el 30 de diciembre en "Vigía prueba": app nueva con
  permisos sensibles, ubicación en segundo plano y permiso de cámara recibido llegaron como aviso, sin repetirse.
  Faltan las de accesibilidad y administrador nuevos, que piden cambiar ajustes de seguridad.

## Qué falta para que sea un administrador de tareas (25 de diciembre)

**Paso 1, sin instalar nada más: hecho y probado en el teléfono el 25 de diciembre.**

- Apps en marcha, con estado, memoria, procesos y servicios. El total de procesos coincidió con el del informe de
  Android leído desde la consola.
- "Ahora mismo" en Resumen: cámara, micrófono, ubicación y sensores.
- Apps instaladas ordenadas por memoria, batería, datos, espacio o tiempo en pantalla, y filtro de las que no se
  abren hace 30 días.
- "Ajustes" abre la información de la app, con "Forzar detención". "Desinstalar" muestra la confirmación de
  Android (se canceló; no se desinstaló nada).
- Velocidad de red, aviso cuando una app que ya estaba recibe cámara o micrófono, y en Permisos el riesgo de que
  Android espacie la lectura.

Falta comprobar en el teléfono: la cámara y el micrófono en vivo (no había ninguna app usándolos), un aviso real
de permiso y la velocidad con una VPN encendida (la prueba se hizo sin VPN activa).

- **Solo con Shizuku:** cerrar y restringir apps, quitar permisos, conexiones abiertas por app, y CPU y memoria
  en vivo. Hecho en el paso 2, más abajo. Desactivar apps no se hizo.
- **Ni así:** historial del navegador, contenido que envían las apps y borrar la caché de otra app.
- **Visto en el teléfono:** Android puso a Vigía en el grupo "poco usada" y la lectura periódica quedó para cada
  dos días.

## Paso 2: control con Shizuku (30 de diciembre)

**Hecho y probado en el teléfono el 30 de diciembre. La 0.3.0 se instaló sobre la Vigía de uso, con el historial
intacto.** Cerrar apps, quitar permisos sensibles, restringir en segundo plano, conexiones abiertas por app,
procesador y memoria en vivo, y darse los tres permisos sin PC.

La 0.3.1 (tres correcciones menores) se instaló sobre la de uso el mismo día. En el teléfono, el informe
`procstats` anota todos los procesos aislados con el UID de una app, y la memoria por app dio las mismas
cifras que con la 0.3.0.

Comprobado con apps de desecho: cada orden y su efecto, el grupo completo al quitar un permiso, "todos los
archivos", quitar una restricción a una app de VPN, el aviso de accesibilidad y el gasto de una WebView atribuido
a la app que la abre. Sin probar: los avisos de teclado y de asistente y quitar fotos
a una app antigua.

Pendiente, menor:
- Quitarle a Vigía el permiso dentro de Shizuku la detiene, y la lectura periódica no vuelve hasta abrirla.
- Una app que incluye una VPN, como algún navegador, queda sin ningún control.

- **Un servicio aparte.** Shizuku arranca `ControlService` en un proceso con la identidad `shell`. La
  recolección periódica no lo usa.
- **Órdenes cerradas.** El servicio no admite texto libre: cada orden es una lista de argumentos definida en
  `:core` (`control/Commands.kt`), con el paquete y el permiso comprobados, y sin intérprete de órdenes. Además
  de las órdenes sobre apps hay una de lectura sin datos variables, `dumpsys activity processes`.
- **Lo que no se toca:** apps que venían con el teléfono, apps de VPN (para no cortar la VPN), Shizuku y
  Vigía en cualquiera de sus variantes. Cerrar, quitar permisos y restringir piden confirmación, y cerrar avisa
  si la app tiene un servicio de accesibilidad o un teclado activado, o es el asistente. No se conceden permisos a
  otras apps. En una app de VPN solo se puede quitar una restricción puesta antes.
- **Quitar un recurso quita todo su grupo** (`control/Guards.kt`): dejando otro concedido, Android lo devolvería
  sin preguntar. El acceso a todos los archivos se quita con AppOps.
- **Al salir de Vigía se cierra el proceso de consola.**
- **Conexiones:** se leen de `/proc/net/{tcp,tcp6,udp,udp6}`, solo las establecidas y los puertos a la escucha.
  Visto en el teléfono.
- **Procesos aislados:** se atribuyen a la app que los pidió según `dumpsys activity processes`, nunca por su
  nombre, que lo elige cada app. Si Android no lo dice, quedan aparte y se vuelve a preguntar, cada vez más de
  tarde en tarde. La memoria media usa el UID del informe `procstats`, que en un aislado ya es el de la app
  ([código de Android 14](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/am/ProcessProfileRecord.java)).
- **Procesador:** dos muestras de `/proc/stat` y `/proc/<pid>/stat`. La memoria es la residente (RSS), que cuenta
  entera la compartida: no coincide con la media PSS de las otras pantallas.
- **Internet:** el manifiesto de Vigía sigue sin el permiso y la compilación lo sigue comprobando, pero el
  proceso `shell` sí puede usar la red. Que no lo haga depende del código del servicio, no del manifiesto.
- **Nuevo componente expuesto:** `ShizukuProvider`, protegido con un permiso que solo tiene el sistema.
- **Dependencia nueva:** `dev.rikka.shizuku` 13.1.5 (licencia MIT), la primera que no es de Google o JetBrains.

## Fuentes principales

- [Estadísticas de uso](https://developer.android.com/reference/android/app/usage/UsageStatsManager) y
  [de red por app](https://developer.android.com/reference/android/app/usage/NetworkStatsManager)
- [Registro de accesos de 7 días](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/appop/DiscreteRegistry.java)
  y [recuentos por tramos](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/appop/HistoricalRegistry.java)
- [Qué permisos exige leer esos registros](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android14-release/services/core/java/com/android/server/appop/AppOpsService.java)
- [Conexiones de otras apps, bloqueadas desde Android 10](https://developer.android.com/about/versions/10/privacy/changes)
- [VpnService](https://developer.android.com/reference/android/net/VpnService)
- [Cambios de Android 14](https://developer.android.com/about/versions/14/behavior-changes-all)
- [Atribución de consultas DNS a la app](https://android.googlesource.com/platform/packages/modules/DnsResolver/+/refs/heads/android14-release/resolv_private.h)
- [Shizuku](https://github.com/RikkaApps/Shizuku/releases)
