# MCP de solo lectura para auditar el servidor (APK-pesca)

Servidor MCP (Streamable HTTP) que permite a Claude en claude.ai **leer** el estado del LXC como conector custom. No escribe, no reinicia, no despliega y no ejecuta comandos libres.

- URL del conector: `https://<dominio>/mcp` (el dominio real está en el borde y en `/etc/app-pesca-mcp/mcp.env`, no en este repo público).
- Código: `server/src/mcp/` (se compila con el resto de `server/`). Servicio: `app-pesca-mcp.service`, usuario propio `app-pesca-mcp` sin root, puerto `8082` en la IP de servicios del LXC (nunca en la de administración).
- Estado y credenciales: `/var/lib/app-pesca-mcp/` (tokens y clientes, permisos 0600) y `/etc/app-pesca-mcp/mcp.env` (root, 0600). Nada de esto está en git.

## Cómo funciona la seguridad

1. **OAuth 2.1** con el SDK oficial del MCP (`@modelcontextprotocol/sdk`): descubrimiento en `/.well-known/oauth-authorization-server` y `/.well-known/oauth-protected-resource`, registro dinámico de clientes y PKCE (S256). Los endpoints están bajo `/mcp/oauth/`.
2. **El login se delega en Google** (`google-auth-library`). Solo entra la cuenta fijada en la configuración: se valida el ID token (firma, audiencia, nonce), `email_verified = true`, el `sub` de Google fijado y el correo esperado. Cualquier otra cuenta recibe "No autorizado".
3. El registro dinámico solo acepta `redirect_uri` de `claude.ai` y `claude.com`.
4. Tokens de acceso de 1 hora y de renovación de 30 días con rotación. En disco solo se guarda su hash SHA-256.
5. Sin token válido, `/mcp` responde **401 sin cuerpo** (solo la cabecera `WWW-Authenticate` que el protocolo exige para descubrir el OAuth).
6. Límites de tasa por IP: `/mcp` 120/min, OAuth entre 10/hora (registro) y 30/min. Validación de la cabecera `Host`.
7. Cada llamada a una herramienta y cada petición HTTP se registra en el journal (método, ruta sin query, estado, tiempo, herramienta y parámetros cortos). Nunca se registran tokens, códigos ni cabeceras.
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

1. **Servidor** (una vez): `sudo bash infra/install-mcp.sh` crea el usuario y `/etc/app-pesca-mcp/mcp.env` con marcadores. Completar en ese archivo `MCP_HOST` (IP de servicios), `MCP_PUBLIC_URL` (`https://<dominio>`) y `MCP_ALLOWED_EMAIL`.
2. **Cliente OAuth en Google Cloud Console** (lo crea el dueño; Google exige tener la verificación en 2 pasos activada en la cuenta):
   - Proyecto → *APIs y servicios* → *Pantalla de consentimiento de OAuth*: tipo **Externo**, estado **Prueba**, y agregar tu cuenta como **usuario de prueba** (así Google tampoco deja entrar a nadie más). Alcances: solo `openid` y `email`.
   - *Credenciales* → *Crear credenciales* → *ID de cliente de OAuth* → tipo **Aplicación web**. URI de redireccionamiento autorizado: `https://<dominio>/mcp/oauth/google/callback`.
   - Guardar el ID y el secreto en el servidor sin pasarlos por chat: `sudo bash infra/mcp-config.sh google` (el secreto no se muestra al escribirlo).
3. **Borde (Caddy)**: rutear al puerto 8082 del LXC, antes de las otras rutas del dominio:

   ```caddyfile
   @mcp path /mcp /mcp/* /.well-known/oauth-authorization-server /.well-known/oauth-protected-resource /.well-known/oauth-protected-resource/*
   handle @mcp {
       reverse_proxy <IP-servicios-LXC>:8082
   }
   ```

   El túnel de Cloudflare ya apunta al Caddy del borde: no hace falta tocar el túnel. Desactivar la caché para estas rutas si hubiera una regla general.
4. **Fijar el `sub`**: abrir una vez el conector (paso siguiente) con tu cuenta. El primer login se rechaza a propósito y deja el `sub` en `/var/lib/app-pesca-mcp/ultimo-intento.json`. Verificarlo y fijarlo con `sudo bash infra/mcp-config.sh fijar-sub` (pide confirmación y comprueba que el correo coincide). Desde ahí, solo esa cuenta entra.
5. **Agregar el conector en claude.ai**: *Ajustes → Conectores → Agregar conector personalizado*, URL `https://<dominio>/mcp`, sin ID ni secreto de cliente (el registro es dinámico). Iniciar sesión con Google cuando lo pida.

## Rotar credenciales

| Qué | Cómo |
|---|---|
| Secreto del cliente de Google | En Google Cloud Console crear un secreto nuevo, `sudo bash infra/mcp-config.sh google` con el nuevo, comprobar que el login funciona y borrar el secreto viejo en la consola |
| Tokens del conector | `sudo -u app-pesca-mcp env MCP_STATE_DIR=/var/lib/app-pesca-mcp node /srv/app-pesca/deploy/server/dist/mcp/cli.js revocar-todo` (el efecto es inmediato; claude.ai tendrá que volver a iniciar sesión) |
| Cuenta autorizada | Cambiar `MCP_ALLOWED_EMAIL` y `MCP_ALLOWED_GOOGLE_SUB` en `/etc/app-pesca-mcp/mcp.env` (el `sub` se vuelve a fijar con el flujo del paso 4) y `systemctl restart app-pesca-mcp` |

## Revocar el acceso (de más suave a más duro)

1. Quitar el conector en claude.ai (Ajustes → Conectores). Luego `cli.js revocar-todo` para invalidar los tokens que hayan quedado en el servidor.
2. `cli.js olvidar-clientes`: revoca los tokens y borra los clientes registrados; claude.ai tendría que registrarse de nuevo.
3. Quitar del Caddy del borde el bloque `@mcp` (el servicio deja de ser alcanzable desde Internet).
4. `sudo systemctl disable --now app-pesca-mcp`.
5. En Google: eliminar el cliente OAuth en la consola y, si quieres, quitar el acceso en <https://myaccount.google.com/permissions>.

## Operación

- Estado: `systemctl status app-pesca-mcp`; logs: `journalctl -u app-pesca-mcp`. Cada línea es JSON (`evt`: `inicio`, `http`, `tool`, `login_ok`, `login_denegado`, `cliente_registrado`).
- Se redespliega solo con el resto de `server/` (la sincronización hace `try-restart` si el servicio está en marcha).
- CLI: `node dist/mcp/cli.js estado | revocar-todo | revocar-cliente <client_id> | olvidar-clientes | ultimo-intento`.
- Límite conocido: el servidor MCP es sin estado (sin sesiones ni stream GET); alcanza para las herramientas de consulta.
