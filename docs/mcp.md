# MCP de solo lectura para auditar el servidor (APK-pesca)

Servidor MCP (Streamable HTTP) que permite a Claude en claude.ai **leer** el estado del LXC como conector custom. No escribe, no reinicia, no despliega y no ejecuta comandos libres.

- URL del conector: `https://<dominio>/mcp` (el dominio real está en el borde y en `/etc/app-pesca-mcp/mcp.env`, no en este repo público).
- Código: `server/src/mcp/` (se compila con el resto de `server/`). Servicio: `app-pesca-mcp.service`, usuario propio `app-pesca-mcp` sin root, puerto `8082` en la IP de servicios del LXC (nunca en la de administración).
- Estado y credenciales: `/var/lib/app-pesca-mcp/` (tokens y clientes, permisos 0600) y `/etc/app-pesca-mcp/mcp.env` (root, 0600). Nada de esto está en git.

## Cómo funciona la seguridad

1. **OAuth 2.1** con el SDK oficial del MCP (`@modelcontextprotocol/sdk`): descubrimiento en `/.well-known/oauth-authorization-server` y `/.well-known/oauth-protected-resource`, registro dinámico de clientes y PKCE (S256). Los endpoints están bajo `/mcp/oauth/`.
2. **La pantalla de autorización pide una clave larga** (32 caracteres aleatorios, 192 bits) generada en el servidor con `infra/mcp-config.sh clave`. En el servidor solo queda su hash **scrypt** (N=32768, r=8, p=1, sal aleatoria) en `/etc/app-pesca-mcp/mcp.env`; la comparación es en tiempo constante. No hay cuentas ni login de terceros.
   - **Intentos fallidos:** 5 por solicitud (después hay que reiniciar la conexión desde Claude); 5 por IP en 15 minutos bloquean esa IP (429); 20 en total en una hora bloquean el login para todos (frena ataques repartidos). Si te bloqueas tú, espera el tiempo indicado.
   - La pantalla lleva CSP estricta, sin caché y sin marcos. Sin clave configurada, nadie entra (503).
3. El registro dinámico solo acepta `redirect_uri` de `claude.ai` y `claude.com`.
4. Tokens de acceso de 1 hora y de renovación de 30 días con rotación. En disco solo se guarda su hash SHA-256. El código de autorización es de un solo uso y se quema si la verificación PKCE falla.
5. Sin token válido, `/mcp` responde **401 sin cuerpo** (solo la cabecera `WWW-Authenticate` que el protocolo exige para descubrir el OAuth).
6. Límites de tasa por IP: `/mcp` 120/min, OAuth entre 10/hora (registro) y 30/min. Validación de la cabecera `Host`.
7. Cada llamada a una herramienta y cada petición HTTP se registra en el journal (método, ruta sin query, estado, tiempo, herramienta y parámetros cortos; en los login, la IP y el resultado). Nunca se registran claves, tokens, códigos ni cabeceras.
8. El servicio corre con sandbox de systemd (sistema de archivos de solo lectura, sin capacidades, sin privilegios nuevos). Solo es miembro del grupo `systemd-journal` para leer logs.

## Herramientas (todas de solo lectura)

| Herramienta | Qué devuelve |
|---|---|
| `estado` | hostname, uptime, carga, memoria, disco, servicios y temporizadores systemd de una lista cerrada, último resultado de cada job, avisos pendientes |
| `logs(servicio, lineas)` | últimas líneas (máx. 500) del journal de un servicio de la lista cerrada: `api`, `files`, `sync`, `updates`, `backup`, `job-normativa`, `job-mareas-validacion`, `job-datos-verificar`, `job-avisos`, `mcp`, `postgresql` |
| `jobs_listar` | estado guardado de cada job y disparo de sus temporizadores |
| `datos_listar(ruta)` | archivos y carpetas bajo `/datos` |
| `datos_leer(ruta, desde, bytes)` | archivo `.json`, `.md` o `.txt` bajo `/datos` (hasta 100 000 bytes por llamada), con su sha256 |

Salvaguardas: `logs` redacta tokens, contraseñas, JWT, URLs con contraseña y direcciones de la red de administración; `datos_*` rechaza `..`, rutas absolutas, archivos ocultos, enlaces simbólicos que salgan de `/datos` y cualquier archivo que no sea texto. No hay ninguna herramienta que reciba comandos ni texto libre.

## Puesta en marcha

1. **Servidor** (una vez): `sudo bash infra/install-mcp.sh` crea el usuario y `/etc/app-pesca-mcp/mcp.env` con marcadores. Completar en ese archivo `MCP_HOST` (IP de servicios) y `MCP_PUBLIC_URL` (`https://<dominio>`), y arrancar con `sudo systemctl enable --now app-pesca-mcp`.
2. **Generar la clave de acceso**, en una terminal interactiva (el comando se niega a correr sin terminal, para que la clave no pase por logs ni por herramientas automáticas):

   ```powershell
   ssh -t apk-pesca "sudo bash /srv/app-pesca/deploy/infra/mcp-config.sh clave"
   ```

   La clave se muestra **una sola vez** en esa terminal: guárdala en tu gestor de contraseñas. En el servidor solo queda su hash.
3. **Borde (Caddy)**: rutear al puerto 8082 del LXC, antes de las otras rutas del dominio:

   ```caddyfile
   @mcp path /mcp /mcp/* /.well-known/oauth-authorization-server /.well-known/oauth-protected-resource /.well-known/oauth-protected-resource/*
   handle @mcp {
       reverse_proxy <IP-servicios-LXC>:8082
   }
   ```

   El túnel de Cloudflare ya apunta al Caddy del borde: no hace falta tocarlo. Desactivar la caché para estas rutas si hubiera una regla general.
4. **Agregar el conector en claude.ai**: *Ajustes → Conectores → Agregar conector personalizado*, URL `https://<dominio>/mcp`, sin ID ni secreto de cliente (el registro es dinámico). Al conectar se abre la pantalla de autorización: ingresar la clave.

## Rotar credenciales

| Qué | Cómo |
|---|---|
| Clave de acceso | Volver a correr `ssh -t apk-pesca "sudo bash /srv/app-pesca/deploy/infra/mcp-config.sh clave"`: genera una clave nueva, reemplaza el hash, reinicia el servicio y **revoca todos los tokens** (claude.ai tendrá que volver a autorizar con la clave nueva). Rotarla si sospechas que se filtró, o cada cierto tiempo |
| Tokens del conector (sin cambiar la clave) | `sudo -u app-pesca-mcp env MCP_STATE_DIR=/var/lib/app-pesca-mcp node /srv/app-pesca/deploy/server/dist/mcp/cli.js revocar-todo` (efecto inmediato) |

## Revocar el acceso (de más suave a más duro)

1. Quitar el conector en claude.ai (Ajustes → Conectores). Luego `cli.js revocar-todo` para invalidar los tokens que hayan quedado en el servidor.
2. `cli.js olvidar-clientes`: revoca los tokens y borra los clientes registrados; claude.ai tendría que registrarse de nuevo.
3. Quitar del Caddy del borde el bloque `@mcp` (el servicio deja de ser alcanzable desde Internet).
4. `sudo systemctl disable --now app-pesca-mcp`.
5. Para cerrar del todo: además de lo anterior, rotar la clave (`mcp-config.sh clave`) para que la anterior deje de valer.

## Operación

- Estado: `systemctl status app-pesca-mcp`; logs: `journalctl -u app-pesca-mcp`. Cada línea es JSON (`evt`: `inicio`, `http`, `tool`, `login_ok`, `login_fallido`, `login_bloqueado`, `cliente_registrado`).
- Se redespliega solo con el resto de `server/` (la sincronización hace `try-restart` si el servicio está en marcha).
- CLI: `node dist/mcp/cli.js estado | revocar-todo | revocar-cliente <client_id> | olvidar-clientes`.
- Límite conocido: el servidor MCP es sin estado (sin sesiones ni stream GET); alcanza para las herramientas de consulta.
