# MCP para administrar el servidor (APK-pesca)

Servidor MCP (Streamable HTTP) que permite a Claude en claude.ai administrar el LXC como conector custom. Tiene **cinco herramientas de solo lectura** y **una herramienta `shell` que ejecuta cualquier comando como root** (decisión expresa del dueño). La herramienta `shell` se anuncia como destructiva (no es de solo lectura), de modo que claude.ai pide confirmación según los permisos que el dueño configure para ella.

> **Riesgo asumido:** quien controle la sesión de Claude conectada a este conector tiene root en el LXC. La autorización por aprobación por comando (sección siguiente) y la revocación inmediata son las barreras. Si ya no se necesita la shell: `sudo systemctl disable --now app-pesca-mcp-shell` (la herramienta responde «ayudante root no disponible» y el resto sigue funcionando).

- URL del conector: `https://<dominio>/mcp` (el dominio real está en el borde y en `/etc/app-pesca-mcp/mcp.env`, no en este repo público).
- Código: `server/src/mcp/` (se compila con el resto de `server/`). Servicio: `app-pesca-mcp.service`, usuario propio `app-pesca-mcp` sin root, puerto `8082` en la IP de servicios del LXC (nunca en la de administración).
- Estado y credenciales: `/var/lib/app-pesca-mcp/` (tokens y clientes, permisos 0600) y `/etc/app-pesca-mcp/mcp.env` (root, 0600). Nada de esto está en git.

## Cómo funciona la seguridad

1. **OAuth 2.1** con el SDK oficial del MCP (`@modelcontextprotocol/sdk`): descubrimiento en `/.well-known/oauth-authorization-server` y `/.well-known/oauth-protected-resource`, registro dinámico de clientes y PKCE (S256). Los endpoints están bajo `/mcp/oauth/`.
2. **Sin clave: aprobación por comando.** Al conectar, la pantalla de autorización muestra un **código corto** (6 caracteres, p. ej. `K7M-4QP`) y queda esperando; no hay ningún campo que escribir. El dueño, en una terminal del servidor, corre `infra/mcp-config.sh aprobar`, ve las solicitudes pendientes (código, cliente, IP, hora) y escribe el código que ve en pantalla. Solo entonces el servidor emite el código OAuth y la pantalla continúa sola hacia claude.ai. No existe contraseña que filtrar, adivinar ni rotar: aprobar exige una sesión de administración en el servidor.
   - **Solicitudes:** vencen a los 10 minutos, se aprueban una sola vez y no puede haber más de 3 pendientes (al llegar una cuarta se descarta la más antigua). Máximo 5 solicitudes por IP cada 10 minutos (429).
   - **El código solo identifica la solicitud**: no autentica a nadie. Quien pide acceso desde Internet obtiene su propio código y queda esperando; sin aprobación en el servidor no pasa nada. Antes de aprobar, verifica que el código coincide con el de **tu** pantalla.
   - `aprobar` se niega a correr sin terminal interactiva (así la aprobación la da una persona, no un script ni una herramienta automática). El nombre del cliente que se lista viene de quien pide acceso: se sanea (sin secuencias de escape) y no se debe usar para decidir.
   - La pantalla lleva CSP estricta (un único script autorizado por hash, que solo consulta si ya se aprobó), sin caché y sin marcos.
3. El registro dinámico solo acepta `redirect_uri` de `claude.ai` y `claude.com`.
4. Tokens de acceso de 1 hora y de renovación de 30 días con rotación. En disco solo se guarda su hash SHA-256. El código de autorización es de un solo uso y se quema si la verificación PKCE falla. Las solicitudes pendientes guardan en disco solo metadatos (código, nombre del cliente, IP, hora; permisos 0600); lo sensible (PKCE, redirect) vive en memoria.
5. Sin token válido, `/mcp` responde **401 sin cuerpo** (solo la cabecera `WWW-Authenticate` que el protocolo exige para descubrir el OAuth).
6. Límites de tasa por IP: `/mcp` 120/min, OAuth entre 10/hora (registro) y 30/min. Validación de la cabecera `Host`.
7. Cada llamada a una herramienta y cada petición HTTP se registra en el journal (método, ruta sin query, estado, tiempo, herramienta y parámetros cortos; en las solicitudes de acceso, la IP y el resultado). Nunca se registran tokens, códigos ni cabeceras.
8. **Cómo se aísla la shell:** el servicio MCP (expuesto a Internet) sigue **sin privilegios y con sandbox**. Los comandos los ejecuta un ayudante aparte, `app-pesca-mcp-shell.service` (`server/src/mcp/rootd.ts`), que corre como root pero **solo escucha en un socket Unix** (`/run/app-pesca-shell/shell.sock`, grupo `app-pesca-mcp`, 0660) y no abre puertos de red. Un comando por conexión, `bash -c` sin terminal ni stdin, máximo 2 simultáneos, tiempo máximo 120 s (30 por defecto; se mata todo el grupo de procesos), salida recortada a ~60 000 caracteres. La salida que vuelve a Claude se filtra para enmascarar tokens, JWT, contraseñas en URLs y direcciones de la red de administración (no es una garantía contra todo secreto: un comando puede imprimir lo que sea).
9. **Registro de la shell:** cada comando queda en el journal dos veces: en `app-pesca-mcp` (`evt":"tool"` con `tool":"shell"`, el cliente, los primeros 300 caracteres del comando ya filtrados, código de salida y duración) y en `app-pesca-mcp-shell` (`comando_inicio`/`comando_fin`, hasta 400 caracteres del comando). Revísalo con `journalctl -u app-pesca-mcp-shell`. No escribas secretos en los comandos: se registran.
10. El servicio corre con sandbox de systemd (sistema de archivos de solo lectura, sin capacidades, sin privilegios nuevos). Solo es miembro del grupo `systemd-journal` para leer logs.

## Herramientas (las cinco primeras de solo lectura; `shell` no)

| Herramienta | Qué devuelve |
|---|---|
| `estado` | hostname, uptime, carga, memoria, disco, servicios y temporizadores systemd de una lista cerrada, último resultado de cada job, avisos pendientes |
| `logs(servicio, lineas)` | últimas líneas (máx. 500) del journal de un servicio de la lista cerrada: `api`, `files`, `sync`, `updates`, `backup`, `job-normativa`, `job-mareas-validacion`, `job-datos-verificar`, `job-avisos`, `mcp`, `postgresql` |
| `jobs_listar` | estado guardado de cada job y disparo de sus temporizadores |
| `datos_listar(ruta)` | archivos y carpetas bajo `/datos` |
| `datos_leer(ruta, desde, bytes)` | archivo `.json`, `.md` o `.txt` bajo `/datos` (hasta 100 000 bytes por llamada), con su sha256 |
| **`shell(comando, timeout_s)`** | **NO es de solo lectura.** Ejecuta un comando de bash como root y devuelve salida (stdout+stderr), código de salida y duración. Ver «Cómo se aísla la shell» |

Salvaguardas de las herramientas de lectura: `logs` redacta tokens, contraseñas, JWT, URLs con contraseña y direcciones de la red de administración; `datos_*` rechaza `..`, rutas absolutas, archivos ocultos, enlaces simbólicos que salgan de `/datos` y cualquier archivo que no sea texto. Esas cinco no reciben comandos ni texto libre; solo `shell` lo hace.

## Puesta en marcha

1. **Servidor** (una vez): la sincronización instala las unidades; para la shell, `sudo systemctl enable --now app-pesca-mcp-shell`. `sudo bash infra/install-mcp.sh` crea el usuario y `/etc/app-pesca-mcp/mcp.env` con marcadores. Completar en ese archivo `MCP_HOST` (IP de servicios) y `MCP_PUBLIC_URL` (`https://<dominio>`), y arrancar con `sudo systemctl enable --now app-pesca-mcp`.
2. **No hay clave que generar.** La autorización se aprueba por comando al conectar (paso 4).
3. **Borde (Caddy)**: rutear al puerto 8082 del LXC, antes de las otras rutas del dominio:

   ```caddyfile
   @mcp path /mcp /mcp/* /.well-known/oauth-authorization-server /.well-known/oauth-protected-resource /.well-known/oauth-protected-resource/*
   handle @mcp {
       reverse_proxy <IP-servicios-LXC>:8082
   }
   ```

   El túnel de Cloudflare ya apunta al Caddy del borde: no hace falta tocarlo. Desactivar la caché para estas rutas si hubiera una regla general.
4. **Agregar el conector en claude.ai**: *Ajustes → Conectores → Agregar conector personalizado*, URL `https://<dominio>/mcp`, sin ID ni secreto de cliente (el registro es dinámico). Al conectar se abre una pantalla con un **código corto**. Sin cerrarla, en tu terminal:

   ```powershell
   ssh -t apk-pesca "sudo bash /srv/app-pesca/deploy/infra/mcp-config.sh aprobar"
   ```

   El comando lista las solicitudes pendientes; escribe el código que ves en la pantalla. La pantalla continúa sola y el conector queda conectado. Con un conector ya autorizado no se vuelve a pedir hasta que se revoque o venza la renovación (30 días con uso).

## Credenciales

No hay contraseña: el acceso son los tokens del conector (1 h de acceso, 30 días de renovación con rotación). Para invalidarlos: `sudo bash /srv/app-pesca/deploy/infra/mcp-config.sh revocar` (efecto inmediato; el conector tendrá que pedir aprobación de nuevo). Rechazar solicitudes pendientes: `mcp-config.sh rechazar [CODIGO]` (sin código, todas).

## Revocar el acceso (de más suave a más duro)

1. Quitar el conector en claude.ai (Ajustes → Conectores). Luego `mcp-config.sh revocar` para invalidar los tokens que hayan quedado en el servidor.
2. `cli.js olvidar-clientes`: revoca los tokens y borra los clientes registrados; claude.ai tendría que registrarse de nuevo.
3. Quitar del Caddy del borde el bloque `@mcp` (el servicio deja de ser alcanzable desde Internet).
4. `sudo systemctl disable --now app-pesca-mcp app-pesca-mcp-shell`.

## Operación

- Estado: `systemctl status app-pesca-mcp app-pesca-mcp-shell`; logs: `journalctl -u app-pesca-mcp`. Cada línea es JSON (`evt`: `inicio`, `http`, `tool`, `solicitud_creada`, `solicitud_aprobada`, `solicitud_limitada`, `cliente_registrado`).
- Se redespliega solo con el resto de `server/` (la sincronización hace `try-restart` si el servicio está en marcha).
- Administración: `sudo bash infra/mcp-config.sh aprobar | rechazar [CODIGO] | revocar | estado`. CLI de bajo nivel (usuario del servicio): `node dist/mcp/cli.js estado | pendientes | aprobar <cod> | rechazar [cod] | revocar-todo | revocar-cliente <client_id> | olvidar-clientes`.
- Límite conocido: el servidor MCP es sin estado (sin sesiones ni stream GET); alcanza para las herramientas de consulta.
