"""
Simulador del Arduino UNO R4 WiFi de la Unidad 1 (sensor de llama en A0, LED en el pin 13).

Responde igual que el programa de la placa, para probar la app FireAlert sin tener el Arduino:
  - GET /sensor     -> JSON con valor, unidad, estado, modo y led
  - GET /led/on     -> modo manual, LED encendido   (responde la pagina HTML)
  - GET /led/off    -> modo manual, LED apagado     (responde la pagina HTML)
  - GET /mode/auto  -> vuelve al modo automatico     (responde la pagina HTML)
  - otra ruta       -> la pagina HTML
Umbral igual que la placa: lectura menor a 500 = llama detectada.

Uso (solo necesita Python 3, sin instalar nada mas):
    python arduino_simulado.py          -> puerto 8080
    python arduino_simulado.py 8081     -> otro puerto
Mientras corre, escribe en esta ventana:
    llama   -> el sensor "ve" una llama (lectura cerca de 250)
    normal  -> sin llama (lectura cerca de 880)
    un numero entre 0 y 1023 -> esa lectura
    salir
"""
import http.server
import random
import socket
import sys
import threading

FLAME_THRESHOLD = 500   # igual que el programa de la placa

candado = threading.Lock()
estado = {"base": 880, "automaticMode": True, "manualLedOn": False}


def read_sensor():
    """Como analogRead(A0): la lectura base mas un poco de ruido, entre 0 y 1023."""
    return max(0, min(1023, estado["base"] + random.randint(-15, 15)))


def flame_detected(value):
    return value < FLAME_THRESHOLD


class Placa(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def do_GET(self):
        request_line = self.requestline + " "
        with candado:
            sensor_value = read_sensor()
            if "GET /led/on " in request_line:
                estado["automaticMode"] = False
                estado["manualLedOn"] = True
            elif "GET /led/off " in request_line:
                estado["automaticMode"] = False
                estado["manualLedOn"] = False
            elif "GET /mode/auto " in request_line:
                estado["automaticMode"] = True
            auto = estado["automaticMode"]
            led_on = flame_detected(sensor_value) if auto else estado["manualLedOn"]

        status = "llama_detectada" if flame_detected(sensor_value) else "sin_llama"
        led_state = "encendido" if led_on else "apagado"
        modo = "automatico" if auto else "manual"

        if "GET /sensor " in request_line:
            tipo = "application/json; charset=utf-8"
            cuerpo = ('{"valor":%d,"unidad":"cuentas ADC (0-1023)","estado":"%s","modo":"%s","led":"%s"}'
                      % (sensor_value, status, modo, led_state))
        else:
            tipo = "text/html; charset=utf-8"
            cuerpo = ("<!doctype html><html lang='es'><head><meta charset='utf-8'>"
                      "<meta name='viewport' content='width=device-width, initial-scale=1'>"
                      "<title>Estación IoT - Sensor de Llama</title></head><body>"
                      "<h1>Estación IoT: Monitoreo de Llama (simulador)</h1>"
                      "<p><strong>Lectura Sensor:</strong> %d cuentas ADC (0-1023)</p>"
                      "<p><strong>Estado Detección:</strong> %s</p>"
                      "<p><strong>Estado Actuador (LED):</strong> %s | <strong>Modo:</strong> %s</p>"
                      "<hr><h3>Acciones Remotas:</h3>"
                      "<p><a href='/led/on'><button>Encender LED (Manual)</button></a></p>"
                      "<p><a href='/led/off'><button>Apagar LED (Manual)</button></a></p>"
                      "<p><a href='/mode/auto'><button>Volver a Modo Automático</button></a></p>"
                      "<p><a href='/sensor'>Consultar Datos JSON: /sensor</a></p>"
                      "<script>setTimeout(()=>location.reload(),4000)</script>"
                      "</body></html>" % (sensor_value, status, led_state, modo))
        datos = cuerpo.encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", tipo)
        self.send_header("Connection", "close")
        self.send_header("Content-Length", str(len(datos)))
        self.end_headers()
        self.wfile.write(datos)
        self.close_connection = True
        print("Peticion %s desde %s -> lectura=%d estado=%s modo=%s led=%s"
              % (self.path, self.client_address[0], sensor_value, status, modo, led_state), flush=True)

    def log_message(self, formato, *args):
        pass   # ya se muestra una linea por peticion, como el Monitor Serie


def ip_local():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))   # no envia nada: solo elige la tarjeta de red
        return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"
    finally:
        s.close()


def main():
    puerto = int(sys.argv[1]) if len(sys.argv) > 1 else 8080
    servidor = http.server.ThreadingHTTPServer(("0.0.0.0", puerto), Placa)
    threading.Thread(target=servidor.serve_forever, daemon=True).start()
    print("=========================================")
    print("Simulador del Arduino UNO R4 WiFi (sensor de llama)")
    print("En la app escribe:  %s:%d   (telefono en la misma red Wi-Fi)" % (ip_local(), puerto))
    print("Emulador de Android Studio:  10.0.2.2:%d" % puerto)
    print("Comandos: llama | normal | numero 0-1023 | salir")
    print("=========================================")
    while True:
        try:
            orden = input().strip().lower()
        except (EOFError, KeyboardInterrupt):
            break
        if orden == "salir":
            break
        with candado:
            if orden == "llama":
                estado["base"] = 250
            elif orden == "normal":
                estado["base"] = 880
            elif orden.isdigit() and 0 <= int(orden) <= 1023:
                estado["base"] = int(orden)
            else:
                print("No entendi. Usa: llama | normal | numero 0-1023 | salir")
                continue
        print("Lectura base ahora: %d" % estado["base"])
    servidor.shutdown()


if __name__ == "__main__":
    main()
