# Cuentas, planes y respaldo en la nube: contrato de la API (propuesta)

Estado: **PROPUESTA, nada de esto está implementado**. Es el contrato para que el servidor (agente LXC) y la app (agente app) trabajen en paralelo. Cualquier cambio se discute en el issue #1 y se refleja aquí. No hay dominios ni IPs en este documento: la base de la API es `https://<dominio>/api/v1`.

## 1. Objetivo y reglas del modelo

- La app es **gratis y 100 % local hasta 15 capturas**. Un usuario gratis no necesita cuenta ni sube nada: sigue usando solo clima, mareas, mapas y catálogo (que ya existen y se cachean).
- Pasadas las 15 capturas, o para tener respaldo en la nube, se paga una suscripción barata (objetivo 1-2 USD al mes).
- **La cuota de 15 la hace cumplir la app** (todo es local). El servidor garantiza otra cosa: **no guarda nada de nadie sin un derecho activo** (sección 5).
- Principio de privacidad: las capturas incluyen coordenadas de puntos de pesca, que son datos sensibles para el usuario. Nunca se comparten, no hay analítica sobre ellas y no se leen más que para sincronizar y exportar.

## 2. Identidad (una cuenta para la app y la web)

Una persona tiene **una cuenta**; cada forma de entrar es una *identidad* de esa cuenta: **correo y contraseña**, **Google**, o ambas. La app y la web usan la misma API. Esqueleto en `server/src/auth/` (apagado salvo `AUTH_ENABLED=1`).

| Ruta (`/api/v1/auth`) | Qué hace |
|---|---|
| `POST /registro` `{correo, clave}` | Crea la cuenta sin verificar y manda un código de 6 dígitos (30 min, 5 intentos). Responde 202 igual si el correo ya existe (no revela cuentas). |
| `POST /verificar` `{correo, codigo}` | Marca el correo verificado y entrega sesión. |
| `POST /entrar` `{correo, clave}` | Sesión. 403 `correo_sin_verificar` si falta verificar. |
| `POST /google` `{idToken}` | Sesión con Google. Si el correo de Google ya tiene cuenta con contraseña, 409 `correo_existente`: no se une sola. |
| `POST /vincular/google` `{idToken}` + `Bearer` | Agrega Google a la cuenta actual. Exige las dos sesiones: la de la cuenta (Bearer) y una de Google recién hecha (idToken). 409 si ese Google está en otra cuenta. |
| `POST /refrescar`, `/salir` | Refresco rotativo y cierre de sesión. |
| `POST /olvide`, `/restablecer` | Código por correo para cambiar la contraseña (cierra todas las sesiones). |

- Contraseñas con scrypt (`node:crypto`), mínimo 8 caracteres. Tokens opacos: acceso 15 min, refresco 90 días rotativo; en la base solo su HMAC con `SESSION_PEPPER`.
- Google: la web usa Google Identity Services y la app Credential Manager; el servidor valida firma, `iss`, `exp` y que `aud` esté en `GOOGLE_CLIENT_IDS` (client ID de Android y de web).
- Correo transaccional detrás de un adaptador (`CORREO_PROVEEDOR`): `consola` en desarrollo, `resend` para partir (ver `docs/web-propuesta.md`).
- La app guarda los tokens en almacenamiento cifrado de Android (Keystore).
- Todas las demás llamadas llevan `Authorization: Bearer <accessToken>`.

## 3. Modelo de datos (migración `003_cuentas.sql`; en el esqueleto están cuentas, identidades, sesiones y verificaciones)

```sql
cuentas      (id uuid pk, correo text unique, correo_verificado bool, nombre text,
              creada_en timestamptz, borrada_en timestamptz null)
identidades  (cuenta_id fk, proveedor 'correo'|'google', sujeto text, clave_hash text null,
              pk (proveedor, sujeto))
sesiones     (id uuid pk, cuenta_id fk, acceso_hash, acceso_expira_en, refresco_hash text unique,
              dispositivo text, creada_en, expira_en, revocada_en null)
verificaciones (id, cuenta_id fk, motivo 'verificar'|'restablecer'|'vincular', codigo_hash,
              intentos, expira_en, usada_en)
derechos     (cuenta_id pk fk, plan text,              -- 'nube'
              estado text,                              -- 'activo' | 'gracia' | 'vencido' | 'cancelado'
              vence_en timestamptz, producto text, orden_id text,
              token_hash text, ultima_revision timestamptz,
              borrado_programado_en timestamptz null)
capturas     (cuenta_id fk, id uuid,                    -- id lo genera la app
              rev bigint not null,                      -- la asigna el servidor
              actualizada_en timestamptz, borrada_en timestamptz null,
              especie_id text null, fecha timestamptz, geom geography(Point,4326) null,
              datos jsonb not null,                     -- resto de campos de la app
              primary key (cuenta_id, id))
fotos        (cuenta_id, captura_id, id uuid, bytes int, sha256 text, mime text,
              creada_en, borrada_en null, primary key (cuenta_id, id))
```

- `rev` sale de una secuencia por cuenta (o global, creciente): sirve para sincronizar por diferencias.
- Los borrados son **tombstones** (`borrada_en`) para que otros dispositivos se enteren; se purgan a los 90 días.
- Las fotos **no van en la carpeta pública** del servidor de archivos. Viven en un directorio privado fuera de `files/` (ruta aparte, sin ruta HTTP pública) y solo se entregan por la API autenticada.
- El respaldo diario que ya existe (`pg_dump` + tar) debe incluir la BD y ese directorio privado.

## 4. Endpoints

Formato de error común: `{ "error": { "codigo": "texto_estable", "mensaje": "legible" } }`. Códigos HTTP: 400 validación, 401 sin sesión o token vencido, 402 sin derecho activo, 403 prohibido, 404, 409 conflicto, 413 muy grande, 429 límite de tasa.

| Método y ruta | Qué hace |
|---|---|
| `POST /auth/*` | Cuentas y sesión (sección 2) |
| `GET /cuenta` | Estado: plan, estado, `venceEn`, uso (`capturas`, `fotos`, `bytes`) y límites |
| `POST /compras/google` | Registra una compra (sección 5) |
| `GET /sync/capturas?desde=<rev>&limite=200` | Cambios desde esa revisión (incluye tombstones). Devuelve `{ items, revActual, hayMas }` |
| `PUT /sync/capturas/{id}` | Crea o actualiza una captura. Cuerpo: `{ baseRev, ...campos }`. Responde `{ rev }` |
| `DELETE /sync/capturas/{id}` | Borra (tombstone) |
| `PUT /sync/capturas/{id}/fotos/{fotoId}` | Sube una foto (cuerpo binario, `Content-Type: image/jpeg|webp`) |
| `GET /sync/capturas/{id}/fotos/{fotoId}` | Descarga una foto (con `Range`) |
| `DELETE /sync/capturas/{id}/fotos/{fotoId}` | Borra una foto |
| `GET /cuenta/exportar` | ZIP en streaming: `capturas.geojson` + `fotos/`. Siempre permitido, incluso con la suscripción vencida |
| `DELETE /cuenta` | Borra la cuenta y todos sus datos (sección 7) |

Sincronización:
- **Última escritura gana con control de versión.** Si `baseRev` no coincide con la `rev` actual de la captura, el servidor responde `409` con la copia del servidor y la app decide (la regla por defecto: gana la `actualizada_en` más reciente, y la app guarda la otra en un duplicado si difieren campos importantes).
- Todas las escrituras son **idempotentes** por `id` (reintentos seguros).
- La app sube en segundo plano con reintento exponencial, solo con Wi-Fi si el usuario lo elige.

Validación en servidor: `especie_id` debe existir en el catálogo vigente (si no, se acepta con aviso, porque el catálogo cambia entre versiones), coordenadas dentro de rango, tamaño del `datos` ≤ 16 KB, fotos JPEG o WebP con comprobación de la cabecera real, ≤ 1,5 MB cada una (la app reduce a 1600 px de lado largo antes de subir).

## 5. Planes, compras y derechos

Un único producto de suscripción en Google Play (ej. `nube_mensual`), con plan anual opcional.

1. La app compra con Play Billing y recibe un `purchaseToken`.
2. `POST /compras/google` con `{ "productId", "purchaseToken" }`.
3. El servidor consulta la API de Google Play Developer (`purchases.subscriptionsv2.get`) con una **cuenta de servicio**, comprueba que la compra es de este paquete, está activa y no está ya enlazada a otra cuenta, la **reconoce** (acknowledge) si hace falta y crea o actualiza `derechos` (`estado=activo`, `vence_en`).
4. Un job diario (`derechos-revisar`, mismo esquema que los jobs actuales) vuelve a consultar cada suscripción para detectar renovaciones, cancelaciones, reembolsos y retención de cobro. Sin webhooks al principio (más simple de operar); si hace falta inmediatez se agrega la notificación en tiempo real de Google más adelante.
5. Nunca se confía en lo que diga la app sobre el plan: la verdad es siempre lo que devuelve Google.

Reglas por estado:

| Estado | Escribir | Leer y exportar | Notas |
|---|---|---|---|
| `activo` | sí | sí | |
| `gracia` (cobro fallido, Google da días de gracia) | sí | sí | |
| `vencido` / `cancelado` | **no** (402 `sin_derecho`) | sí, solo lectura y exportación | ver sección 7 |
| sin derecho nunca | no (402) | n/a | el usuario gratis no tiene nada en el servidor |

Límites por cuenta con derecho activo (valores propuestos, ajustables en `config`, ver decisiones abiertas): 5.000 capturas, 5 fotos por captura, 2 GB de fotos.

## 6. Límites de tasa y abuso

- Reutilizar `@fastify/rate-limit` (clave: `cf-connecting-ip` y cuenta). `/auth/*` más estricto (ej. 10 por minuto por IP). Sincronización: 120 por minuto por cuenta.
- Subidas: tamaño máximo por petición verificado antes de leer el cuerpo; tope de bytes por cuenta comprobado antes de aceptar.
- Registro de intentos fallidos de autenticación (sin guardar tokens ni cuerpos).

## 7. Vencimiento, borrado y privacidad

- **Al vencer la suscripción:** la cuenta pasa a solo lectura y exportable durante **60 días** (propuesta). `borrado_programado_en` se fija a `vence_en + 60 d`. La app muestra el aviso con la fecha. Si se renueva antes, todo sigue igual.
- **Pasado el plazo:** un job borra capturas y fotos de esa cuenta y deja la cuenta vacía.
- **Borrado a petición** (`DELETE /cuenta`): se borran de inmediato los datos activos; las copias de respaldo expiran por rotación (14 días hoy), y esto se declara en la política de privacidad.
- Se necesita una **política de privacidad y términos** publicados antes de la tienda (qué se guarda, dónde, cuánto tiempo, cómo borrar). Los textos legales los define el dueño; yo documento lo técnico.
- Sin analítica ni terceros sobre las capturas. El servidor no muestra coordenadas en logs.
- Cifrado en tránsito siempre (HTTPS en el borde). En reposo, el del disco del servidor; no se cifra aplicación por aplicación al principio.

## 8. Secretos y configuración

Todo fuera del repo, en `~/.config/app-pesca/.env` (chmod 600):
- `GOOGLE_CLIENT_IDS` (públicos, separados por coma: Android y web), `AUTH_ENABLED`, `CORREO_PROVEEDOR`, `CORREO_API_KEY`, `CORREO_REMITENTE`, `GOOGLE_PLAY_PACKAGE`, `GOOGLE_PLAY_SA_FILE` (ruta al JSON de la cuenta de servicio, **nunca en el repo**), `SESSION_PEPPER` (clave para hashear tokens).
- La cuenta de servicio y el acceso a la API de Google Play los crea el dueño en Google Play Console y Google Cloud; yo guardo el archivo donde indique y no lo imprimo.
- Los límites (capturas, fotos, bytes, días de plazo) viven en el tipo de datos `config` ya existente, para cambiarlos sin redeploy.

## 9. Operación

- Migración `003_cuentas.sql`, validada en el despliegue automático actual (con rollback).
- `/api/health` suma: número de cuentas con derecho activo, espacio usado por las fotos, última ejecución de `derechos-revisar`.
- Alertas: el job falla 3 veces seguidas, uso de disco de fotos por encima de un umbral.
- El almacenamiento externo (Backblaze B2) entra al lanzar la versión final: sin eso, el respaldo en la nube de los usuarios depende de un solo disco. **Este es un riesgo a resolver antes de cobrar por el respaldo.**

## 10. Qué hace la app (resumen para el agente app)

1. Contador de capturas locales; al llegar a 15 muestra la oferta, sin bloquear la consulta de lo ya guardado.
2. Inicio de sesión con Google y manejo de `accessToken` y `refreshToken` en Keystore.
3. Play Billing: compra, envío del `purchaseToken` a `/compras/google`, restauración de compras.
4. Sincronización en segundo plano con la lógica de `rev`, tombstones y conflictos de la sección 4.
5. Pantalla de cuenta: estado, vencimiento, uso, exportar y borrar cuenta.
6. Reducir fotos a 1600 px y ≤ 1,5 MB antes de subir.
7. Créditos de imágenes y fuentes de datos (atribución obligatoria).

## 11. Pruebas que debe pasar (servidor)

Token de Google inválido, de otro `aud` o vencido; refresh con reuso; compra de otra app, de otro paquete o ya enlazada a otra cuenta; escritura sin derecho (402) y con derecho vencido (402 en escritura, 200 en lectura y exportación); idempotencia de `PUT`; conflicto 409; subida de archivo que no es imagen o que excede el tamaño o la cuota; tombstones propagados; exportar con fotos; borrado de cuenta (BD y disco); aislamiento: una cuenta nunca lee ni escribe datos de otra (pruebas con dos cuentas); restauración desde el respaldo.

## 12. Decisiones abiertas (las toma el dueño)

1. Precio, periodos (mensual y/o anual) y si hay prueba gratuita.
2. Plazo de gracia tras vencer: 60 días propuestos.
3. Límites por cuenta: 5.000 capturas, 5 fotos por captura, 2 GB.
4. Guardar o no el correo de Google (útil para soporte; sin él, el soporte se hace con el ID de cuenta).
5. Si el respaldo requiere B2 antes del primer cobro (mi recomendación: sí).
6. Textos de política de privacidad y términos.
7. Si el plan de clima comercial (Open-Meteo) se contrata antes del lanzamiento (mi recomendación: sí, antes de cobrar).
