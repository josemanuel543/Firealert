# FireAlert: app Android para la Estación IoT de llama (Arduino UNO R4 WiFi)

**Evaluación 2 (Unidades 2 y 3): Aplicación Android + hardware microcontrolador**
Asignatura: Aplicaciones Móviles para IoT (TI3V42), INACAP.

Continúo el problema de la Unidad 1 ("Estación IoT Segura"): un **Arduino UNO R4 WiFi** con un
**sensor de llama infrarrojo en A0** y un **LED indicador en el pin 13**. Con una lectura menor a
500 se considera que hay llama y, en modo automático, se enciende el LED. Por Wi-Fi se puede
encender, apagar y volver a automático.

En esta etapa agrego **FireAlert**, la app Android que monitorea el sensor y controla el LED a
distancia, con login y las medidas de seguridad de la Unidad 3. **La app usa el programa de la placa
de la Unidad 1 tal como está**, sin cambiarlo. Para probarla sin tener la placa incluyo un
**simulador** (`simulador/arduino_simulado.py`) que responde exactamente igual que el Arduino.

---

## 1. Problema y funcionalidades

**Problema:** quien vigila la zona no puede estar al lado del sensor. Necesita ver desde el celular
si hay llama, recibir una alarma cuando aparece y poder actuar a distancia.

| # | Funcionalidad | Dónde está |
|---|---|---|
| 1 | Login con usuario y contraseña (SQLite local, contraseña con hash PBKDF2) | `ui/LoginActivity.kt`, `datos/BaseDatos.kt` |
| 2 | Conexión al Arduino por Wi-Fi escribiendo su IP | `ui/PanelViewModel.kt`, `red/ArduinoApi.kt` |
| 3 | Estado cada 3 s: **SEGURO** (verde), **¡PELIGRO!** (rojo) o **SIN CONEXIÓN** (gris), con la lectura, el LED y el modo | `PanelActivity.TarjetaEstado()` |
| 4 | Control remoto: Encender LED, Apagar LED, Volver a automático | `red/Protocolo.kt` (`Comando`) |
| 5 | Alarma sonora y notificación cuando aparece una llama | `PanelActivity.avisarLlama()` |
| 6 | Reconexión automática y cola de comandos hechos sin conexión | `PanelViewModel.cicloDeConexion()` |
| 7 | Historial local de lecturas y registro de eventos | `BaseDatos.kt` |
| 8 | Simulador del Arduino para probar sin la placa | `simulador/arduino_simulado.py` |

## 2. Herramientas y por qué las elegí

| Herramienta | Por qué |
|---|---|
| **Android Studio + Kotlin** | Lenguaje oficial recomendado por Android y el que usamos en clase. |
| **Jetpack Compose (Material 3)** | Interfaz declarativa con estados reactivos (`mutableStateOf`), igual que el laboratorio de la Unidad 2. |
| **minSdk 24 (Android 7.0)** | El mismo mínimo del laboratorio "Arduino R4 WiFi + Android Studio"; cubre casi todos los equipos actuales. |
| **HttpURLConnection + corrutinas (`Dispatchers.IO`)** | Mismo enfoque que `ArduinoApi.kt` de clase: no bloquea la pantalla y no necesita librerías externas. |
| **ViewModel** | Separa la lógica de la pantalla (semana 7 y arquitectura MVVM de la semana 8). |
| **SQLite** | Opción de la pauta para el login local; además guarda lecturas, cola de comandos y eventos. |
| **Android Keystore (AES-256-GCM)** | Guarda cifrada la dirección del Arduino (cifrado AES de datos sensibles, semana 7). |
| **Arduino UNO R4 WiFi + WiFiS3** | La placa de la Unidad 1; trae Wi-Fi integrado y sirve HTTP en el puerto 80. |
| **Python 3 (solo el simulador)** | Usa solo la librería estándar (`http.server`): se ejecuta sin instalar nada más. |

## 3. Método de comunicación inalámbrica: Wi-Fi

Criterios de las semanas 6 y 8 (distancia, energía, estabilidad):

| Criterio | Bluetooth (HC-05 / BLE) | **Wi-Fi (elegido)** |
|---|---|---|
| Distancia | Corta, menos de 30 m, punto a punto | Toda la cobertura de la red local; con un gateway, acceso remoto |
| Consumo | Más bajo (BLE) | Mayor; por eso la app consulta cada 3 s y solo con el panel abierto |
| Estabilidad | Un solo teléfono emparejado | Varios usuarios a la vez, TCP con reintentos |
| Integración | Protocolo propio | HTTP + rutas REST, como el programa de la Unidad 1 |

**¿Y MQTT?** MQTT también va sobre Wi-Fi y es liviano, pero necesita un broker (un servidor
intermedio) siempre encendido. Para un laboratorio en red local agrega una pieza más que puede fallar,
y la placa de la Unidad 1 ya responde HTTP directo; por eso lo dejo como mejora si el sistema crece.

Elegí **Wi-Fi** porque una alarma de llama tiene que verse desde más lejos que una pieza, desde más
de un teléfono (la pauta pide al menos dos equipos), y la placa de la Unidad 1 ya sirve HTTP por Wi-Fi.

## 4. Arquitectura y API (contrato entre la app y el Arduino)

```
[Sensor de llama A0 + LED pin 13]  <->  [Arduino UNO R4 WiFi, HTTP :80]  <-- Wi-Fi -->  [App FireAlert]
                                         (o el simulador en el PC, :8080)                 SQLite: usuarios,
                                                                                          lecturas, cola, eventos
```

Son las rutas del programa de la Unidad 1:

| Petición | Respuesta | Qué hace la app |
|---|---|---|
| `GET /sensor` | `{"valor":875,"unidad":"cuentas ADC (0-1023)","estado":"sin_llama","modo":"automatico","led":"apagado"}` | Valida cada campo y muestra SEGURO o ¡PELIGRO! |
| `GET /led/on` | Página HTML (modo pasa a manual, LED encendido) | Después lee `/sensor` y confirma `modo=manual` y `led=encendido` |
| `GET /led/off` | Página HTML (modo manual, LED apagado) | Confirma `modo=manual` y `led=apagado` |
| `GET /mode/auto` | Página HTML (vuelve al umbral) | Confirma `modo=automatico` |

`estado` vale `llama_detectada` (lectura < 500) o `sin_llama`. Si la placa responde otra cosa (por
ejemplo, otro programa que no tiene `/sensor`), la app lo rechaza como respuesta inválida.

**Envío y recepción (semana 6):** la app manda comandos y recibe lecturas. El simulador muestra cada
petición en la consola, como el Monitor Serie:

```
Peticion /led/on desde 192.168.1.34 -> lectura=894 estado=sin_llama modo=manual led=encendido
```

**Monitor Serial:** la placa escribe por el puerto serial (115200 baudios) que se está conectando,
su IP y si pierde el Wi-Fi y reintenta; así se sabe qué dirección poner en la app. El simulador hace
lo mismo en su ventana y además muestra cada petición que le llega de la app.

## 5. Mockup de la interfaz

![Mockup de FireAlert](docs/mockup.png)

Con los colores de FireAlert (fondo azul noche):

1. **Login:** FireAlert, usuario, contraseña (y repetir contraseña la primera vez), Ingresar / Crear cuenta.
2. **Panel en SEGURO:** "Hola, usuario" + Cerrar sesión; tarjeta grande verde con la lectura, el LED y
   el modo; dirección y Conectar; botones Encender / Apagar / Volver a automático; historial y
   registro de eventos; aviso de prototipo académico.
3. **Panel en ¡PELIGRO!:** la tarjeta pasa a rojo, suena la alarma y llega una notificación.
   Sin conexión, la tarjeta queda gris (SIN CONEXIÓN).

## 6. Seguridad (familia ISO/IEC 27000, semanas 7 y 8)

| Control (ISO 27002 / tríada CIA) | Cómo lo aplico | Código |
|---|---|---|
| Autenticación de usuarios | Login con usuario y contraseña; política de 8+ caracteres con letras y números | `LoginActivity.kt` |
| Credenciales protegidas | Contraseña guardada como hash PBKDF2-HMAC-SHA256 con sal aleatoria; nunca en texto plano | `HashClave.kt` |
| Control de acceso | Bloqueo de 60 s tras 5 intentos fallidos; al panel solo se entra desde el login | `BaseDatos.verificar()` |
| Sesión con tiempo límite | La app vuelve al login tras 5 minutos sin uso | `PanelViewModel` |
| Lista blanca de comandos | La app solo puede pedir `/led/on`, `/led/off` y `/mode/auto`; no hay texto libre, y lo que sale de la base de datos se vuelve a revisar | `Comando` en `Protocolo.kt` |
| Validación de entradas | IP (y puerto) validados: no se puede escribir una ruta en el campo; usuario con caracteres permitidos | `Validador.kt` |
| Integridad de los datos recibidos | Cada respuesta se valida: lectura 0..1023, `estado`, `modo` y `led` solo con sus valores permitidos; máximo 8 KB | `Protocolo.kt`, `ArduinoApi.kt` |
| Confirmación de comandos | Después de cada comando la app lee el estado y revisa que se haya aplicado | `ArduinoApi.enviar()` |
| Límite de frecuencia | Máximo un comando por segundo desde la app | `PanelViewModel.comando()` |
| Confidencialidad de datos guardados | Dirección del Arduino cifrada con AES-256-GCM en el Android Keystore; `allowBackup=false` | `AlmacenSeguro.kt`, Manifest |
| Disponibilidad | Timeouts de 3 s, reconexión automática con espera creciente | `PanelViewModel` |
| Permisos mínimos | Solo `INTERNET`, `ACCESS_NETWORK_STATE` y `POST_NOTIFICATIONS`; el de notificaciones se pide al usuario en tiempo de ejecución (Android 13+) y si lo niega la app sigue funcionando con la alarma sonora. No pide ubicación, Bluetooth ni cámara | `AndroidManifest.xml`, `PanelActivity.kt` |
| Registro de eventos (auditoría) | Login, bloqueos, comandos, llamas detectadas y reconexiones quedan en la tabla `eventos` | `BaseDatos.registrarEvento()` |

**Brechas que siguen en la placa y cómo se cerrarían:** el programa de la Unidad 1 no pide
autenticación y usa HTTP sin cifrar, así que cualquier equipo de la misma red podría mandar
`/led/on`. La app no puede corregir eso sola. Los siguientes pasos en el Arduino son los mismos que
propone el análisis de la Unidad 1 y la semana 7: un **token** (`/auth`) antes de aceptar comandos,
las credenciales del Wi-Fi en `arduino_secrets.h` fuera del repositorio, y en producción **HTTPS** a
través de un gateway con `cleartextTrafficPermitted="false"` y una red separada para los
dispositivos IoT. Hoy `network_security_config.xml` permite HTTP solo porque es un laboratorio en red local.

## 7. Almacenamiento temporal y sincronización

- La app guarda las lecturas en SQLite cuando algo cambia (llama, LED o modo) o cada 30 s, y deja
  solo las últimas 500.
- Los comandos hechos sin conexión quedan en una cola. Al reconectar se envían primero; los que
  llevan más de 60 s se descartan para no mover el actuador tarde.
- Si el Arduino no aplica un comando, queda marcado como "no confirmado" en el registro.
- **En el microcontrolador:** el programa de la Unidad 1 guarda en memoria solo el estado actual
  (última lectura, modo y LED), no un historial. Sin conexión no pierde la función principal: sigue en
  modo automático y enciende el LED si hay llama. El historial lo guarda la app.

## 8. Consumo energético

- La app consulta cada 3 s **solo mientras el panel está en pantalla**; en segundo plano deja de
  consultar y al cerrarla se cancelan las corrutinas del ViewModel.
- Sin conexión espera cada vez más entre reintentos (2, 4, 8... hasta 30 s) para no gastar batería ni red.
- La respuesta de `/sensor` es un JSON corto (menos de 130 bytes) y las lecturas no se guardan cada 3 s
  sino solo cuando cambian o cada 30 s.

## 9. Protección de datos personales

- Solo guardo el nombre de usuario y el hash de la contraseña; no pido correo, teléfono ni ubicación.
- Minimización: lecturas limitadas a 500 y eventos a 300; lo más antiguo se borra.
- Los datos quedan en el teléfono (sin nube) y no entran en copias de seguridad (`allowBackup=false`).

## 10. Plan de contingencia

| Falla | Qué pasa | Qué hago |
|---|---|---|
| Se cae el Wi-Fi | El Arduino sigue en modo automático y enciende el LED si hay llama; la app muestra "reconectando..." | La app reintenta sola y envía la cola al volver |
| Arduino se reinicia | Vuelve a modo automático | La app se reconecta sola y muestra el estado real |
| Comando no aplicado | La app lo detecta al leer el estado | Queda "no confirmado" en el registro; se vuelve a enviar desde el panel |
| Teléfono sin batería o perdido | El Arduino sigue funcionando solo (modo automático) | Otro teléfono con la app entra con su propia cuenta |
| No hay placa disponible | | Se usa el simulador en el PC, con las mismas rutas y respuestas |

## 11. Compatibilidad

- `minSdk 24` a `targetSdk 35`: Android 7.0 a Android 15. El permiso de notificaciones se pide solo
  en Android 13 o superior.
- La app es 100 % Kotlin, sin librerías nativas: funciona en arm64-v8a, armeabi-v7a, x86 y x86_64.
- Para la demo la instalo en **dos teléfonos** conectados a la misma red Wi-Fi que el Arduino (o que el PC con el simulador).

## 12. Pruebas

**Pruebas automáticas (21, todas pasan):** `./gradlew testDebugUnitTest`

| Archivo | Qué prueba |
|---|---|
| `ArduinoApiTest` | La app contra un Arduino simulado con la misma lógica del programa de la Unidad 1: lectura sin llama, llama en automático enciende el LED, flujo completo (encender, apagar, llama en manual, volver a automático), comando no aplicado, placa con otro programa, timeout y error de red |
| `ProtocoloTest` | JSON correcto, lectura fuera de rango, valores desconocidos, JSON incompleto, página HTML, confirmación de comandos y lista blanca |
| `HashClaveTest` | Hash correcto/incorrecto, sal distinta da hash distinto, política de contraseña |
| `ValidadorTest` | IP, IP con puerto y usuario (incluye intentos de inyección) |

**Pruebas con el simulador o la placa:**

| Caso | Esperado |
|---|---|
| Conectar con la IP correcta | "Wi-Fi: conectado" y tarjeta verde SEGURO |
| Escribir `llama` en el simulador (o acercar una llama al sensor) | Tarjeta roja ¡PELIGRO!, alarma sonora, notificación y LED encendido en automático |
| Encender / Apagar LED | El LED cambia y el modo pasa a manual |
| Volver a automático | El LED vuelve a seguir al sensor |
| IP equivocada | Timeout a los 3 s y reintentos |
| Cerrar el simulador con la app abierta | "reconectando..."; al volver a abrirlo se reconecta sola |
| Pulsar Encender sin conexión | Queda en cola y se envía al reconectar |
| 5 minutos sin usar la app | Vuelve al login |

## 13. Cómo ejecutarlo

**Simulador (sin placa)**
1. En el PC: `python simulador/arduino_simulado.py` (Python 3). Si Windows pregunta por el
   firewall, permitir el acceso en redes privadas.
2. La consola muestra la dirección para la app, por ejemplo `192.168.1.20:8080`
   (en el emulador de Android Studio: `10.0.2.2:8080`).
3. Escribir `llama` o `normal` en la consola para cambiar lo que "ve" el sensor.

**Placa real:** cargar el programa de la Unidad 1 en el Arduino UNO R4 WiFi y usar la IP que muestra
el Monitor Serie (115200), sin puerto.

**App**
1. Abrir la carpeta del proyecto en Android Studio y esperar la sincronización de Gradle.
2. Ejecutar en el teléfono (misma red Wi-Fi que la placa o el PC del simulador).
3. Crear la cuenta la primera vez, ingresar, escribir la dirección y pulsar **Conectar**.

*FireAlert es un prototipo académico. No reemplaza alarmas ni detectores de incendio certificados.*
