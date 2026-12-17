# Web de la app de pesca: propuesta y v1

Estado: v1 en `web/` (portada, campanita, mapa de spots públicos y panel en **modo demostración**).
Las cuentas reales y la sincronización con la app todavía no existen: el panel guarda en el navegador.

## 1. Qué hay en la v1

- **Portada** con tema día/noche (sigue al sistema; botón para forzarlo). Arriba, una animación SVG propia:
  un viejo pescador en una roca frente a un volcán y un lago saca un pescado grande. Sin video ni librerías;
  respeta "reducir movimiento" (queda quieta en el salto).
- **Campanita** arriba a la derecha, visible sin cuenta, titila si hay avisos nuevos. Muestra solo avisos públicos
  (por ejemplo "Premio mejor pesca del mes: trucha café"): el pez y nada más, ni pescador ni spot.
- **Mapa de spots públicos** (solo lectura) más abajo, con filtros Mar/Lago/Río y una nota clara:
  los spots van sin nombre, solo con tipo de pesca y zona, y se pueden elegir; los spots privados de cada usuario nunca salen.
- **Ingresar** arriba a la izquierda: Google o correo y contraseña (por ahora es una demostración, no crea cuentas).
- **Panel** con las secciones de la app: Resumen, Mapa (tocar para crear, tocar para editar, arrastrar para mover),
  Spots, Capturas, Equipos, Sorteos ("Próximamente") y Cuenta (con el flujo de vincular Google explicado).

## 2. Arquitectura y tecnologías

| Pieza | Elección | Por qué |
|---|---|---|
| Empaquetado | Vite 6 | Build estático rápido, sin servidor de Node en producción. |
| UI | Preact 10 + TypeScript | API de React en ~4 KB; tipos espejo de `core/model/Models.kt`. |
| Mapa | MapLibre GL JS 5 | Mismo motor que MapLibre Native de la app; mismos estilos y teselas. |
| Teselas | OpenFreeMap (estilo `liberty`), como la app | Sin clave ni cuenta. Respaldo propio: contorno de regiones de Chile (`public/base/chile-regiones.geojson`, desde `chile-zonas.json`, OSM ODbL). |
| Tipografía | Figtree autoalojada (`@fontsource`) | Nada se pide a Google Fonts. |
| Estado | Señal mínima propia (`src/signal.ts`) | No hace falta Redux ni similar. |
| Rutas | Hash (`#panel`, `#mapa`, ...) | Funciona como archivos estáticos sin reglas de reescritura. |

Sin analítica, sin publicidad, sin cookies de terceros (reglas del repo).

### Despliegue propuesto (no aplicado)

1. `infra/sync.sh` construye `web/` (`npm ci && npm run build`) cuando cambie `web/**` y copia `web/dist` a `FILES_ROOT/web`.
2. `server/src/files.ts` sirve `FILES_ROOT/web` en `/` como último recurso (después de `/mapas`, `/datos`, etc.).
3. En el Caddy del borde, una ruta final `handle { reverse_proxy <lxc>:8081 }` después de `/api`, `/mcp` y las rutas de archivos.
   **No está aplicado**: el borde no se tocó.

Así la web sale en el mismo dominio que el MCP sin CORS y, cuando haya dominio propio, basta otra entrada en el borde.

## 3. Mapa de datos (lo que la web lee hoy)

| Fuente | Ruta | Estado hoy | Uso en la web |
|---|---|---|---|
| Datos versionados | `/datos/<tipo>/index.json` → `vigente` | Tipos: config, especies, guias, mareas-estaciones, mareas-puntos, normativa, spots-base | — |
| Especies | `/datos/especies` | Versión vigente con estado real | Lista de especies del formulario de capturas; si no responde, `data/species/catalog.json` del repo. |
| Spots web | `/datos/spots-web` (**nuevo tipo propuesto**) | No existe | Mapa público; mientras no haya, usa `public/ejemplos/spots-publicos.json` (EJEMPLO, NO REAL). |
| Avisos públicos | `/datos/avisos-publicos` (**nuevo tipo propuesto**) | No existe | Campanita; mientras no exista, `public/ejemplos/avisos.json` (EJEMPLO). |
| Clima y mareas | `/api/clima`, `/api/mareas` | Funcionan | Aún no se usan en la web. |
| Cuentas | `/api/v1/auth/*` | Solo propuesta (`docs/server-cuentas.md`) | El panel queda en modo demostración. |

### Campos nuevos propuestos

- En cada spot de `spots-base`: `publico: boolean`. Del base se genera el tipo `spots-web` solo con los públicos y
  solo con `id, publico, lat, lon, waterType, fishingType, region`, **sin nombre** (decisión del dueño 2026-12-17: la portada es descriptiva).
  La web lee únicamente `spots-web`: así no depende de bajar el archivo completo. Ojo: `spots-base` ya es público para la app,
  así que los nombres de la app se pueden leer desde ahí igual.
- Tipo `avisos-publicos`: `{ items: [{ id, tipo: "premio"|"aviso", titulo, texto?, fecha }] }`.
  Es la réplica de las notificaciones de la app marcadas como públicas. Un premio lleva solo la especie.

### Modelo del panel

Los tipos de `web/src/types.ts` usan los mismos nombres de campo que `core/model/Models.kt`
(`Spot`, `Catch`, `Lure` con `kind` senuelo/cana/carrete/linea/conjunto, `FishingType`), para que la
sincronización futura sea copiar JSON sin traducir.

## 4. Cuentas: una sola para la app y la web

Se amplía `docs/server-cuentas.md` (hoy solo Google). Todo vive una vez en la API del LXC; app y web la usan igual.

- **Métodos**: correo y contraseña, o Google. Una persona tiene una cuenta; los métodos son *identidades* de esa cuenta.
- **Tablas**: `cuentas` (id, correo, correo_verificado, creada), `identidades` (cuenta_id, proveedor `correo|google`,
  sujeto, hash de contraseña con scrypt para `correo`), `sesiones` (token opaco de acceso 15 min, refresco rotativo 90 días, guardado como hash),
  `verificaciones` (código o enlace de un solo uso para correo y restablecer contraseña).
- **Google**: la web usa Google Identity Services y la app Credential Manager; ambas mandan el *ID token* y el servidor
  lo verifica aceptando los dos client ID (web y Android).
- **Vincular Google a una cuenta de correo**: se pide sesión en ambas. Con la sesión de correo abierta, la persona
  inicia sesión con Google; si ese Google no tiene cuenta, se agrega como identidad. Si ya tiene otra cuenta, no se fusiona
  sola: se avisa y se ofrece fusionar después de iniciar sesión también en esa cuenta.
- **Mismo correo**: si alguien entra con Google y ya existe una cuenta de correo verificado con ese mismo correo,
  no se vincula automáticamente (evita tomar cuentas ajenas); se pide la contraseña una vez.
- Endpoints: `POST /api/v1/auth/registro`, `/verificar`, `/entrar`, `/google`, `/vincular/google`, `/refrescar`, `/salir`,
  `/olvide`, `/restablecer`. Detalle en el PR de servidor.

### Proveedor de correo para verificar registros

Datos de planes gratis revisados el 2026-12-16 (hackceleration.com/labs/free/transactional-email):

| Proveedor | Gratis | Siguiente plan | Comentario |
|---|---|---|---|
| **Resend** | 100/día, 3.000/mes | 20 USD/mes por 50.000 | API simple, dominio propio con DNS; **recomendado para partir**. |
| Brevo | 300/día | 9 USD/mes por 5.000 | Más cupo gratis, pero agrega su marca y la cuenta requiere aprobación. |
| Amazon SES | Sin cupo gratis (0,10 USD por 1.000) | — | El más barato a escala; parte en modo sandbox. Opción cuando haya volumen. |
| Postmark | 100/mes | 15 USD/mes por 10.000 | Muy buena entrega, poco cupo gratis. |
| Mailgun | 100/día | 15 USD/mes | Similar a Resend. |

Detrás de un adaptador (`server/src/auth/correo.ts`), como toda fuente externa: cambiar de proveedor es cambiar una variable.

## 5. Privacidad: punto a decidir

La regla del repo dice que el punto real de un spot nunca sale del teléfono. Un panel web que muestre y edite
los spots de la persona con su ubicación real choca con eso. Opciones:

1. **Sincronización cifrada de extremo a extremo** (la clave queda en los dispositivos de la persona): el servidor no puede leer el punto.
2. **Opt-in explícito por spot** ("sincronizar este spot con mi cuenta"), con aviso claro.
3. La web solo muestra spots publicados (punto desplazado hasta 200 m) y capturas/equipos sin ubicación.

La v1 no decide: el panel es demostración local.

## 6. Decisiones abiertas para el dueño

1. **Nombre** (favoritos: Hay Pique, Picó, Pique y Premio). Otros: Al Pique, Lance, Carrete, Línea y Marea,
   Cardumen, Marea Alta, Picada, Anzuelo, Buena Pesca, El Lance, Pescao, Caña y Marea, Tiro y Pique, Lago y Mar.
2. **Cabecera**: se dejó la animación (el mapa ya está más abajo; un segundo mapa sería repetir). Cambiable.
3. **Teselas**: OpenFreeMap (igual que la app) o propias en Proxmox/R2 (pendiente general).
4. **Proveedor de correo**: Resend para partir.
5. **Privacidad de spots sincronizados** (sección 5).
6. **Botón de descarga de la app** en la portada (hoy no hay, porque el APK es de prueba).
7. **Qué spots base son públicos** y sus nombres web.

## 7. Seguridad (auditoría 2026-12-17)

Ya en la web:
- Nada del servidor se pinta como HTML: todo va como texto (JSX o `textContent`). Probado con `<script>` e `<img onerror>` en avisos y nombres: se ven como texto.
- Los datos de `/datos` se validan antes de usarlos (tipos, largos, rangos, fechas); lo inválido se descarta.
- CSP en el HTML construido: solo scripts y estilos propios, sin `unsafe-inline` ni `unsafe-eval`; mapa desde `tiles.openfreemap.org`; workers `blob:` para MapLibre.
- Sin secretos en el código ni en el bundle; `npm audit`: 0 vulnerabilidades (2026-12-17).
- El panel demo no guarda contraseñas: solo el correo y los datos de ejemplo en `localStorage`.

Al publicar (servidor de archivos o Caddy), mandar estas cabeceras en la web:
```
Content-Security-Policy: <la misma de web/vite.config.ts>; frame-ancestors 'none'
X-Content-Type-Options: nosniff
Referrer-Policy: strict-origin-when-cross-origin
Permissions-Policy: camera=(), microphone=(), geolocation=()
Strict-Transport-Security: max-age=31536000
Cache-Control: no-cache            (index.html; assets/ con hash: max-age=31536000, immutable)
```
- Sin CORS abierto en `/api`: la web va en el mismo dominio y no lo necesita.
- Cuentas reales: el token de refresco de la web va en cookie `HttpOnly; Secure; SameSite=Strict` con ruta `/api/v1/auth`, no en `localStorage`;
  el de acceso solo en memoria. Con cookie hace falta defensa CSRF en `/refrescar` y `/salir` (SameSite=Strict más revisar `Origin`).
- No probado acá: el estilo en línea de OpenFreeMap bajo la CSP (la red de pruebas no llega a ese dominio). Si el mapa sale en blanco al publicar, revisar la consola.
