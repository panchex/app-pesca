# Inicio de sesión con Google: puesta en marcha

Lo implementado: la app pide un ID token de Google (Credential Manager), el servidor lo valida (firma de
Google, `aud` = ID de cliente web, emisor, vencimiento) y entrega un token de sesión opaco de 30 días
(en la base solo se guarda su hash). Roles `admin`, `mod` y `user`. Código: `server/src/google.ts`,
`server/src/cuentas.ts`, `server/migrations/003_cuentas.sql`, `core/.../cuenta/CuentaApi.kt`,
`app/.../platform/Cuentas.kt`.

## 1. Lo que crea el dueño en Google Cloud (una vez)

Los ID de cliente son públicos (no son secretos). No hace falta ningún "client secret".

1. Entrar a <https://console.cloud.google.com/> y crear un proyecto (por ejemplo `app-pesca`).
2. **Google Auth Platform › Branding** (antes "Pantalla de consentimiento de OAuth"): tipo **Externo**,
   nombre de la app, correo de soporte y correo de contacto. Guardar.
3. **Audience**: con la app en **Testing** solo entran los correos que se agreguen como usuarios de prueba
   (agregar el propio). Para que entre cualquiera, **Publish app**: con los permisos básicos
   (`openid`, `email`, `profile`) Google no pide verificación.
4. **Clients › Create client › Web application**. Nombre: `app-pesca servidor`. Sin orígenes ni URI de
   redirección. Copiar el **Client ID** (`…apps.googleusercontent.com`). Este es el que usan la app y el servidor.
5. **Clients › Create client › Android**, para la versión de prueba:
   - Package name: `cl.apppesca.app.debug`
   - SHA-1: `32:10:60:E3:04:1D:E0:CE:2D:A1:D4:04:BF:14:FB:4A:4C:E4:47:B4`
     (llave de prueba del repo, `config/debug-test.keystore`; se comprueba con
     `keytool -list -v -keystore config/debug-test.keystore -storepass android`).
   - Este cliente no se copia a ninguna parte: Google lo usa para reconocer la app firmada.
6. Para la versión estable, otro cliente **Android** con package `cl.apppesca.app` y el SHA-1 de la llave
   de release: `keytool -list -v -keystore <release.jks> -alias <alias>`. Puede esperar.

## 2. Servidor (en el `.env` del LXC, nunca en el repo)

```bash
GOOGLE_CLIENT_IDS=<Client ID web del paso 4>
ADMIN_EMAILS=<correo de Google del dueño>      # entra como admin; varios separados por coma
```

Luego `systemctl restart app-pesca-api`. Sin `GOOGLE_CLIENT_IDS`, `/api/v1/auth/google` responde 503
`sin_configurar` y la app lo dice.

## 3. App

No hace falta recompilar: la app pide el ID de cliente web a `GET /api/v1/auth/config`. Si se define la
variable de Actions `GOOGLE_WEB_CLIENT_ID`, el APK lo trae dentro y no lo pide.

En la app: **Más › Cuenta › Entrar con Google**.

## 4. Roles

- `user`: sus solicitudes de ficha y sus capturas subidas.
- `mod`: además ve y resuelve todas las solicitudes, y ve y borra capturas de cualquiera.
- `admin`: además cambia roles en **Más › Cuenta › Usuarios y roles** (no puede cambiar el propio).
  Un correo de `ADMIN_EMAILS` vuelve a ser admin cada vez que entra.

## 5. Privacidad

- Una captura subida lleva especie, largo, peso, fecha y foto. **No** lleva spot, coordenadas ni notas.
- La foto se guarda sin EXIF/XMP (la app ya la reescribe sin metadatos y el servidor quita los segmentos
  APP1 a APP15 por si acaso) en `/var/lib/app-pesca/capturas` (StateDirectory de systemd), sin ruta pública;
  solo sale por la API con sesión, a su dueño o a un mod/admin.
- Pendiente: sumar `/var/lib/app-pesca` al respaldo diario (`infra/backup.sh`).

## 6. API

Bajo `/api/v1`, con `Authorization: Bearer <token>` salvo las dos primeras:

| Método y ruta | Rol | Qué hace |
|---|---|---|
| `GET /auth/config` | - | `{ googleClientId }` (null si no está configurado) |
| `POST /auth/google` `{ idToken, dispositivo? }` | - | `{ token, expiraEn, cuenta }` (10 por minuto por IP) |
| `POST /auth/salir` | user | Anula la sesión |
| `GET /cuenta` | user | `{ id, email, nombre, rol }` |
| `POST /fichas/solicitudes` `{ especie, nota? }` | user | Pide una ficha (máx. 20 pendientes por cuenta) |
| `GET /fichas/solicitudes[?todas=1]` | user / mod | Las propias, o todas para mod y admin |
| `PATCH /fichas/solicitudes/{id}` `{ estado }` | mod | `pendiente`, `hecha` o `descartada` |
| `POST /capturas` `{ id(uuid), especie?, largoCm?, pesoG?, fecha }` | user | Crea o actualiza (idempotente) |
| `PUT /capturas/{id}/foto` (image/jpeg, ≤ 1,6 MB) | dueño | Guarda la foto sin metadatos |
| `GET /capturas[?todas=1]`, `GET /capturas/{id}/foto` | user / mod | Propias, o todas para mod y admin |
| `DELETE /capturas/{id}` | dueño / mod | Borra captura y foto |
| `GET /admin/cuentas`, `PUT /admin/cuentas/{id}/rol` `{ rol }` | admin | Usuarios y roles |

Errores: `{ "error": { "codigo", "mensaje" } }`. Pruebas: `cd server && npm test` (sin base) y, con una
base vacía y desechable, `DATABASE_URL=… node test/cuentas.mjs`.

## 7. Catálogo de especies reiniciado (playa y roca)

`tools/especies/playa-roca.json` tiene la selección (por validar por el dueño). En el LXC:

```bash
python3 tools/especies/reiniciar_catalogo.py <catálogo vigente verificado>.json --out especies-playa-roca.json
```

Deja solo esas especies, cruzadas por nombre científico con el catálogo verificado (la que no esté, no
entra), con las fichas vacías. Después se publica y aprueba como cualquier versión de `especies`.
