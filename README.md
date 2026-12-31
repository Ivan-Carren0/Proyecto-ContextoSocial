# EntreNos: conectando personas, creando vínculos

**EntreNos** es una propuesta de plataforma web para fomentar la participación social de las personas mayores, facilitar actividades comunitarias y fortalecer sus redes de apoyo, respetando su autonomía, privacidad y preferencias.

## Problemática

El proyecto aborda la soledad no deseada y el aislamiento social en personas mayores. EntreNos busca facilitar el encuentro con otras personas y organizaciones de la comunidad, considerando barreras de acceso, legibilidad y participación.

## Objetivo

Desarrollar una plataforma web centrada en las personas mayores que facilite su participación en actividades y el fortalecimiento de vínculos sociales, con opciones accesibles y control personal de los datos.

## Usuarios

- **Personas mayores:** crean o consultan actividades, se inscriben y organizan su plan.
- **Organizaciones verificadas:** publican actividades y gestionan participantes según las funciones habilitadas para su tipo.
- **Personas de confianza:** acceden solo a las categorías autorizadas por la persona mayor; los permisos se pueden revocar y no permiten modificar su cuenta.

## Funcionalidades propuestas

- Registro, perfiles y preferencias de accesibilidad.
- Búsqueda, consulta, creación y participación en actividades comunitarias.
- Plan personal y recordatorios opcionales.
- Publicación y gestión de actividades por organizaciones verificadas.
- Permisos individuales para compartir información con personas de confianza.
- Ayuda de emergencia activada por la persona usuaria, bloqueo y denuncia de perfiles, y mensajería temporal.

## Documentación

- [Especificación de requerimientos](docs/Requerimientos_EntreNos.pdf)
- [Acta 1: reunión inicial con el stakeholder](docs/Acta_1_Reunion_Inicial_Stakeholder.pdf)
- [Acta 2: retroalimentación del stakeholder](docs/Acta_2_Retroalimentacion_Stakeholder.pdf)
- [Acta 3: revisión de resultados con el stakeholder](docs/Acta_3_Revision_de_Resultados_Stakeholder.pdf)

## Prototipo en Figma

- [Abrir prototipo navegable](https://www.figma.com/proto/S1pynOgBanqovaGyNHDHaa/entreNos?node-id=25-1040&p=f&t=46Y36GaNEC6BRdID-0&scaling=min-zoom&content-scaling=fixed&page-id=25%3A1039&starting-point-node-id=25%3A1040&show-proto-sidebar=1)

## Planificación

El seguimiento de tareas y avances del equipo se organiza en [ClickUp](https://sharing.clickup.com/90171523485/b/h/2kza8gcx-757/280b9bf1c0e3544) y la planificación temporal se consulta en la [Carta Gantt del proyecto](https://docs.google.com/spreadsheets/d/1j8F1AY9ADk7CSWXXZ-1m2yxGsdhvE7RNEiQ_CLiTb1I/edit?gid=0#gid=0).

## Estado del proyecto

El backend incluye registro personal, acceso y recuperación de contraseña, además de creación de actividades. La creación de actividades corresponde a RF-10 en la especificación backend v1.15 y a RF-07 en el PDF anterior de requerimientos. RF-03 de la especificación v1.15 corresponde al borrado lógico de cuentas y sigue pendiente.

La creación admite personas activas con correo verificado. El servicio también valida organizaciones activas y verificadas, pero el registro organizacional y su revisión administrativa (RF-04 y RF-05) aún no están disponibles de punta a punta. Por eso, el escenario organizacional no se declara operativo.

Neon Free aparece como proveedor seleccionado en la especificación backend v1.15. La aplicación y sus migraciones todavía no se han validado contra PostgreSQL o Neon.

## API backend de inscripciones RF-14

RF-14 expone operaciones JSON protegidas por la sesión de la aplicación. La identidad de la persona inscrita se deriva de la sesión y no se recibe desde el cuerpo de la solicitud. Solo pueden inscribirse cuentas personales activas, aprobadas y con correo verificado.

| Método y ruta | Comportamiento |
| --- | --- |
| `GET /api/csrf` | Devuelve `headerName`, `parameterName` y `token` para las escrituras protegidas. |
| `POST /api/actividades/{activityId}/inscripcion` | Confirma la inscripción antes del límite T−2 h si la actividad está publicada y tiene cupos. Una repetición devuelve la inscripción existente. |
| `GET /api/mi/inscripciones` | Lista las inscripciones de la persona autenticada, incluidas las canceladas, con estado y cupos calculados en tiempo de consulta. |
| `POST /api/mi/inscripciones/{activityId}/cancelacion` | Cancela la inscripción propia hasta T−2 h inclusive. Repetir la operación devuelve estado `CANCELLED`; el cupo se libera y puede ocuparlo otra persona. |
| `GET /api/mi/inscripciones/recordatorios` | Devuelve `{ "pendingCount": n }` para recordatorios vigentes sin ver. |
| `POST /api/mi/inscripciones/recordatorios/vistos` | Marca como vistos los recordatorios vigentes y devuelve `{ "markedCount": n }`. |

Las escrituras deben enviar el token CSRF en el encabezado indicado por `GET /api/csrf` y conservar la cookie de sesión. Las respuestas de inscripción, cancelación y listado incluyen `enrollmentId`, `status`, un resumen de actividad (`id`, `title`, `category`, `startsAt`, `durationMinutes`, `capacity`, `location`, `commune`), `occupiedSlots`, `availableSlots`, `needsSoonIndicator` y `reminderUnread`. Los cupos ocupados cuentan solo inscripciones `CONFIRMED`.

Los errores JSON incluyen `code` y `message`. La API responde 401 para una sesión ausente, 403 para una cuenta no elegible o una escritura rechazada por autorización/CSRF, 404 para una actividad o inscripción propia inexistente, y 409 para una actividad no publicada o cancelada, cupos llenos, o un plazo de inscripción/cancelación vencido. Las inscripciones, cancelaciones y recordatorios usan V12. El punto de recordatorio está vigente desde T−2 h, inclusive, hasta el inicio, exclusivo, y solo para inscripciones confirmadas a actividades publicadas.

Después del commit del evento de revocación de verificación organizacional, se agrupan por persona las actividades canceladas con inscripciones confirmadas y se envía un correo por persona. Las actividades guardadas de RF-13 no cuentan como inscripciones.

## API backend de gestión de actividades RF-16

RF-16 usa la sesión para identificar al creador. Las operaciones admiten cuentas personales elegibles y organizaciones activas, aprobadas y verificadas. Administración no puede gestionar actividades. Las escrituras requieren CSRF.

| Método y ruta | Comportamiento |
| --- | --- |
| `GET /api/mi/actividades` | Lista las actividades propias, su estado y cupos confirmados/disponibles. Las coordenadas de una actividad solo se devuelven a su creador para permitir edición. |
| `PUT /api/mi/actividades/{activityId}` | Actualiza los campos de RF-10. El cuerpo usa `title`, `category`, `date`, `time`, `location`, `durationMinutes`, `capacity`, `description`, `accessibilityOptions`, `commune`, `locationLatitude` y `locationLongitude`. La fecha y hora de entrada se interpretan en `America/Santiago`. |
| `POST /api/mi/actividades/{activityId}/cancelacion` | Cancela una actividad propia hasta T−24 h inclusive. Conserva las inscripciones con estado `CANCELLED`, libera cupos y emite un aviso por cada inscripción que estaba confirmada al comenzar la transacción. Repetir la cancelación no emite avisos duplicados. |
| `GET /api/mi/actividades/{activityId}/participantes` | Disponible solo para la organización propietaria. Devuelve nombre público, estado, `showPhotoInActivity` y los intereses de cada persona solo si autorizó mostrarlos en actividades. No incluye correo, necesidades de apoyo, coordenadas ni fotos. |

Editar requiere una actividad publicada cuyo inicio todavía sea futuro. Se reutilizan las validaciones de RF-10 y no se permite reducir la capacidad por debajo de las inscripciones confirmadas. Si cambia el inicio, se recalcula la expiración de novedades asociadas dentro de la misma transacción. La especificación no define un aviso a participantes por cambios de fecha u hora, así que la edición no envía correos.

Los avisos de cancelación se guardan en el outbox persistente V13, en la misma transacción que cancela la actividad y sus inscripciones. Las solicitudes ordinarias no procesan el outbox. Vercel Schedules activa `POST /internal/jobs/activity-cancellation-notices` según `vercel.json`. En Hobby la configuración usa cada 15 minutos, que es la frecuencia mínima admitida por el plan. Cada activación procesa como máximo 10 filas, con 10 por defecto. Se reclama una sola fila justo antes de enviarla, para que las filas que esperan detrás de otros correos no envejezcan bajo un lease. Los timeouts SMTP son 5 segundos para conexión y 10 segundos para lectura y escritura. Su suma conservadora es 25 segundos por aviso, 250 segundos para un lote máximo de 10, por debajo de los 300 segundos indicados para Hobby. Los fallos SMTP se reintentan con espera creciente. Si un proceso deja de avanzar y vence el lease de una fila `SENDING`, otro despacho puede recuperarla.

El endpoint requiere `Authorization: Bearer <CRON_SECRET>`. El perfil `prod` habilita el activador y lee el secreto desde `CRON_SECRET`; si falta, la aplicación falla al crear el controlador y no procesa solicitudes. El perfil local mantiene el despacho deshabilitado. La configuración de Vercel mantiene una sola ejecución en Schedules y no declara un Cron heredado.

### Preparación de Preview en Vercel

El proyecto mantiene `main` como rama de Production. Las demás ramas usan Preview. El runtime de contenedor beta recibe el tráfico HTTP por el puerto 80; `Dockerfile.vercel` construye el JAR con Java 21 y la aplicación escucha en el valor de `PORT`, que la imagen define en 80. El endpoint público `GET /login` sirve como comprobación HTTP del backend.

Para probar RF-16 en Preview hay que configurar `SPRING_PROFILES_ACTIVE=prod` y un `CRON_SECRET` propio del entorno Preview. Usa otro secreto en Production y no guardes ninguno en el repositorio. También se necesitan `ENTRENOS_DATABASE_URL`, `ENTRENOS_DATABASE_USERNAME` y `ENTRENOS_DATABASE_PASSWORD` con una base PostgreSQL de prueba, además de `ENTRENOS_MAIL_HOST`, `ENTRENOS_MAIL_PORT`, `ENTRENOS_MAIL_USERNAME` y `ENTRENOS_MAIL_APP_PASSWORD` de un SMTP de prueba que no entregue a destinatarios reales. `ENTRENOS_ACTIVITY_CANCELLATION_DISPATCH_BATCH_SIZE` queda en 10 por defecto. Configura `ENTRENOS_APP_BASE_URL` con la URL de Preview si se prueban flujos que generan enlaces. El resto de variables opcionales está listado en `.env.example`.

La ausencia de estas variables impide comprobar en Preview la ruta autenticada, la ejecución idempotente con datos de prueba y el historial de Schedules. No uses credenciales de una base o buzón real para desbloquear esa prueba.

El plan Hobby permite hasta 5.000 ejecuciones mensuales de Schedules por equipo y limita cada schedule a una ejecución cada 15 minutos. Este schedule consumiría aproximadamente entre 2.880 y 2.976 ejecuciones al mes, según la duración del mes, antes de sumar ejecuciones manuales. El repositorio solo declara este schedule; el uso de otros proyectos y schedules del equipo requiere revisión en el panel de Vercel. Un backoff SMTP de un minuto solo vuelve elegible el aviso. El siguiente intento espera a una ejecución posterior del schedule, cuyo inicio puede tener la ventana de jitter del plan.

El despacho ofrece semántica de entrega al menos una vez. SMTP puede aceptar un correo y perder la respuesta, lo que permite que el lease venza y el correo se reintente. No se promete una sola entrega y no se configura una clave de idempotencia porque el SMTP configurado no expone ese contrato. A los 90 días del envío se eliminan de la fila el correo y el título de actividad. La asociación con la persona y la actividad permanece junto con el registro `SENT` y su clave única para conservar la deduplicación. La fila no queda anonimizada por completo. Los avisos pendientes no se eliminan.

## API backend de privacidad de participantes RF-17

Las preferencias `showPhotoInActivity` y `showInterestsInActivity` se guardan de forma independiente en el perfil personal. El valor inicial es `false` para ambas como decisión conservadora mientras no se defina otro valor. La API usa la sesión autenticada, acepta escrituras solo para una cuenta personal activa, aprobada y con correo verificado, y requiere CSRF para `PUT`.

| Método y ruta | Comportamiento |
| --- | --- |
| `GET /api/mi/privacidad-actividad` | Devuelve las dos preferencias de la persona autenticada. |
| `PUT /api/mi/privacidad-actividad` | Actualiza las dos preferencias independientes. El cuerpo requiere booleanos `showPhotoInActivity` y `showInterestsInActivity`. |
| `GET /api/actividades/{activityId}/participantes` | Permite ver la lista a la persona u organización propietaria y a cualquier persona con inscripción `CONFIRMED`. Cada fila trae `showPhotoInActivity` como permiso independiente y solo trae `interests` cuando la persona lo habilitó. Otra cuenta, una cuenta anónima o una inscripción cancelada no obtiene acceso. |

En las listas se conserva siempre el nombre público. El campo `interests` se omite cuando esa persona los oculta. Las respuestas no incluyen correo, necesidades de apoyo, coordenadas personales o de actividad ni una URL o dato de foto. La integración de imágenes se resolverá al cierre del backend, porque todavía no hay una fuente ni almacenamiento de fotos. Mientras tanto, la lista entrega solo el permiso `showPhotoInActivity` y no una foto. Estas preferencias solo afectan las vistas de participantes de actividades y no modifican el perfil público general. La migración V14 agrega ambas columnas con `FALSE` para los perfiles existentes.

## Integrantes

- Bárbara Sanhueza
- Diego Torres
- Iván Carreño

## Convención de trabajo

### Ramas

- La rama main contiene la versión estable del proyecto.
- Cada tarea se desarrolla en una rama separada con el formato nombre/tarea.
- Los cambios se revisan antes de incorporarse a main.

### Mensajes de commit

- feat: nueva funcionalidad.
- fix: corrección de errores.
- docs: cambios en la documentación.
- style: cambios visuales.

### Reglas generales

- No trabajar directamente en la rama main.
- Crear commits que describan claramente cada cambio importante.
- Validar los cambios correspondientes antes de unir una rama.
- Coordinar con el equipo antes de modificar el trabajo de otra persona.
