# Adenda API v1 — RF-24 Ayuda de emergencia

Versión 1.0 de la adenda local al contrato inicial de API de la especificación backend 1.15. No modifica el PDF original. Las rutas mutantes de activación, respuesta y cancelación conservan su finalidad.

## Identidad, caché y seguridad

Todas las rutas requieren sesión de una cuenta personal activa y aprobada. Las solicitudes mutantes requieren CSRF. Las respuestas sensibles usan `Cache-Control: no-store` y `Referrer-Policy: no-referrer`. La ubicación no se incluye en URLs, asunto de correo, errores ni logs.

## Rutas

### Cupo de destinatarios SOS

Cada titular puede conceder `EMERGENCY_ALERTS` a un máximo de 10 relaciones activas. Al intentar asignarlo a una undécima relación, `PATCH /api/trust/relationships/{id}/permissions` responde `409 Conflict` y no cambia los permisos de esa relación. Una actualización que conserva un permiso SOS ya asignado sigue permitida. Quitar el permiso o revocar el vínculo libera el cupo.

### Activar

`POST /api/emergency-alerts`

- Encabezado obligatorio `Idempotency-Key: <UUID canónico>`. No se acepta una identidad de cuenta desde el cliente.
- Sin cuerpo.
- `201 Created` crea la alerta. `200 OK` devuelve la misma alerta si se repite la clave del mismo titular.
- Respuesta mínima `{ alert: { id, state, startedAt, escalationReadyAt, secondsUntilEscalation, callActionsAvailable, callActions, responseAt }, hasTrustedRecipients, created }`.
- `callActions` contiene las acciones `tel:131`, `tel:132`, `tel:133` únicamente cuando ya están disponibles.
- `hasTrustedRecipients` informa solo si se creó al menos una entrega autorizada. No entrega nombres, correos ni IDs de otras personas.
- La alerta y una entrega durable por cada vínculo autorizado se confirman en la misma transacción antes de informar éxito. Después del commit, la petición intenta una sola entrega como intento de baja latencia. Cada fila `emergency_alert_delivery` es el trabajo durable y contiene el vínculo autorizado correspondiente. `EmergencyAlertDeliveryBatchProcessor` drena todos los trabajos vencidos en lotes de dos hasta quedar sin filas elegibles. Los claims usan bloqueo y lease persistente, por lo que el proceso daemon y el Schedule pueden recuperar filas sin enviar concurrentemente la misma entrega lógica. Repetir el POST con la misma clave no crea otra alerta ni filas.

`EmergencyAlertDeliveryWorker` y `Dockerfile.emergency-worker` implementan un worker Java/Spring separado que consulta el outbox. Está deshabilitado por defecto en el proceso web y en desarrollo; la imagen dedicada establece `ENTRENOS_EMERGENCY_ALERT_WORKER_ENABLED=true`. `vercel.json` lo declara como `daemons.emergency-alert-worker` con root `.`, entrypoint `Dockerfile.emergency-worker`, una instancia inicial en `gru1`, memoria `1Gi` y gracia de terminación de 30 segundos. `gru1` es São Paulo y se eligió por proximidad a Chile. La región de Neon no está disponible en el repositorio para confirmar la proximidad a la base. Vercel documenta que los Daemons reciben las variables de entorno del despliegue, por lo que la futura activación requiere las variables de Production para PostgreSQL y SMTP. No se guardan secretos en la configuración versionada. La declaración está en el repositorio, pero no se ha desplegado ni observado en Production.

El intervalo idle predeterminado es `ENTRENOS_EMERGENCY_ALERT_WORKER_IDLE_POLL_INTERVAL=PT2S`. El worker reclama registros del outbox con lease y procesa secuencialmente lotes de hasta dos, repitiendo el polling mientras hay trabajo. Tras error SMTP se conserva la fila para reintento. Un reinicio o vencimiento de lease permite reclamarla otra vez. Vercel envía `SIGTERM` y la configuración concede 30 segundos para apagado. Si la entrega no acaba, no se marca como enviada y podrá recuperarse al vencer el lease. El outbox en PostgreSQL sigue siendo la fuente durable. Si el worker no se ejecuta, las filas siguen recuperables por el Schedule existente de quince minutos.

La imagen web `Dockerfile.vercel` permanece separada y no activa el worker. El Schedule existente continúa apuntando a `POST /internal/jobs/activity-cancellation-notices`, valida `CRON_SECRET` y mantiene el comportamiento y la cuota de RF-16. No se agregaron Daemons duplicados, Jobs HTTP adicionales ni Vercel Queues. La configuración versionada no despliega ni activa por sí sola una instancia real.

Vercel Queues tiene una API HTTP autenticada con OIDC que puede consumirse desde Java. Sus triggers push documentados usan TypeScript/JavaScript o Python. Esta adenda no agrega Vercel Queues ni habilita OIDC porque el outbox de base de datos ya contiene cada trabajo durable y no hace falta agregar otro sistema de cola para este flujo. Vercel Daemons permanece en beta y la guía indica que solo corre en Production. No se verificaron el plan ni el uso del equipo, y no se ha desplegado ni observado el Daemon en el Dashboard. La implementación local permite despachar todos los destinatarios mientras el worker esté disponible, pero no demuestra el fanout real del despliegue.

Los timeouts SMTP configurados suman hasta 25 segundos por intento, antes de contar el acceso a base. Con envío serial, el máximo de 10 entregas representa hasta 250 segundos de SMTP en el primer intento, más persistencia y polling. Esta cota deja margen bajo diez minutos para una alerta individual cuando el worker, la base y el SMTP están disponibles. No garantiza la recepción si el proveedor SMTP falla ni una duración universal ante carga simultánea. La activación consulta y selecciona como máximo un correo en un presupuesto de 55 segundos, que conserva el margen mínimo de 30 segundos requerido por el despachador antes de iniciar SMTP. El Schedule de quince minutos supera la ventana SOS y solo recupera filas. Si se detiene el Daemon o Vercel agota cuotas, tampoco se garantiza el aviso dentro de diez minutos. El correo es al menos una vez y puede duplicarse si SMTP lo aceptó antes de perderse la respuesta. La activación real todavía requiere un despliegue Production autorizado y confirmar variables, cuotas, región e instancia. La configuración se contrastó con el esquema oficial, pero no se desplegó el Daemon y no se validaron Vercel, PostgreSQL/Neon ni SMTP real.

### Consultar estado

`GET /api/emergency-alerts/{id}` es una ampliación necesaria para que una interfaz pueda recuperar el estado al abrirse o refrescarse. Solo el titular o un destinatario guardado con vínculo y permiso vigentes acceden. La respuesta usa los campos mínimos anteriores. `approximateLocation` solo aparece en la respuesta de una persona destinataria autorizada y solo antes de que se borre la instantánea.

La lectura reconcilia y persiste `NO_RESPONSE` cuando `now >= escalationReadyAt`. En ese mismo límite elimina las coordenadas. Una respuesta tardía autorizada todavía puede aceptarse, pero ninguna ruta vuelve a exponer una ubicación ya eliminada.

### Responder

`POST /api/emergency-alerts/{id}/response` no acepta identidad ni token en el cuerpo. La sesión debe ser la del destinatario persistido y autorizado. Repetir la respuesta de esa misma persona devuelve el estado `RESPONDED`. Una respuesta después del límite se acepta como tardía y oculta las opciones telefónicas en la próxima consulta.

### Cancelar

`POST /api/emergency-alerts/{id}/cancel` solo lo puede ejecutar el titular. `CANCELLED` es idempotente. Desde `NO_RESPONSE`, cancelar oculta las acciones telefónicas. Si ya respondió una persona de confianza, se conserva `RESPONDED`.

## Errores

Los códigos de API son `INVALID_REQUEST`, `AUTHENTICATION_REQUIRED`, `PERMISSION_DENIED`, `EMERGENCY_ALERT_NOT_FOUND`, `STATE_CONFLICT` y `RATE_LIMITED`. Las respuestas de recurso no visible usan el mismo 404 genérico para no revelar alertas ajenas. El limitador usa la ventana común configurada de acceso y no registra correo, coordenadas ni tokens.

