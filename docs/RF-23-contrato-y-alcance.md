# RF-23 — Bloqueos y denuncias

Este documento registra el contrato backend de RF-23 de la especificación v1.15. La rama añade V20. Las migraciones V1–V19, incluida la relación canónica de bloqueos de V17 y el outbox de cancelación de V13, se conservan.

## Bloqueos

- `GET /api/me/blocks` devuelve únicamente bloqueos activos propios, con `accountId`, nombre público y fecha. La respuesta lleva `Cache-Control: no-store`.
- `POST /api/me/blocks/{accountId}` crea o reactiva el bloqueo de una cuenta personal elegible. Es idempotente.
- `DELETE /api/me/blocks/{accountId}` desactiva el bloqueo propio y es idempotente.
- Las mutaciones requieren sesión y CSRF. La identidad propietaria se obtiene de la sesión, se impide el autobloqueo y las cuentas se bloquean en orden estable para serializar operaciones inversas.
- Se reutiliza `account_block` de V17. Si A bloquea a B, la cuenta B autenticada no puede consultar el perfil público de A ni encontrar a A en la lista de participantes de una actividad. Una tercera cuenta autenticada conserva la visibilidad normal. Un visitante anónimo no se puede identificar como B y puede consultar un perfil público, así que el bloqueo no protege frente a visitas anónimas. La privacidad solo afecta a ese par. Las comprobaciones mutuas de RF-22 continúan impidiendo iniciar o enviar mensajes, y no se altera la lectura del historial vigente.
- Bloquear no termina amistades ni cambia inscripciones.

## Denuncias

`POST /api/reports` recibe `targetType` (`PERSON`, `ORGANIZATION` o `ACTIVITY`), exactamente un identificador de cuenta o actividad según el tipo, `reason` y, para `OTROS`, `otherDescription`. Los nueve códigos estables tienen etiquetas españolas en `ModerationReason`. `otherDescription` admite hasta 2.000 puntos de código Unicode y es obligatoria y no vacía para `OTROS`; para los demás motivos se rechaza si contiene texto. La respuesta de creación solo contiene `id` y estado `PENDING`. Las cuentas organización se verifican contra su perfil. Las denuncias no sancionan automáticamente.

Solo una persona con cuenta activa, verificada y aprobada puede denunciar. La respuesta y los errores no registran ni reflejan el cuerpo de la denuncia en logs. Los endpoints privados usan `Cache-Control: no-store`.

## Revisión administrativa

- `GET /admin/reportes` lista denuncias pendientes para ADMIN. Incluye identificador, tipo e identidad pública mínima del objeto, motivo y descripción de `OTROS`.
- `POST /admin/reportes/{reportId}/decision` recibe `CONFIRMED_VIOLATION` o `NO_VIOLATION` y un motivo administrativo obligatorio de hasta 500 puntos de código Unicode. Los estados terminales son `CONFIRMED_VIOLATION` y `NO_VIOLATION`. La resolución, el actor y la fecha se guardan de forma transaccional y concurrente.
- Una infracción personal activa `moderation_blocked`, registra la sanción y elimina las filas de `account_session` en la misma transacción. La elegibilidad de acceso y la carga de sesión comprueban el bloqueo, por lo que una sesión anterior queda rechazada en la siguiente solicitud.
- `POST /admin/cuentas/{accountId}/sancion/levantamiento` solo permite a ADMIN retirar una sanción personal activa con un motivo de hasta 500 puntos de código Unicode registrado. Debe usarse para corregir un error. La cuenta vuelve a su estado de ciclo de vida previo y la persona tendrá que iniciar una sesión nueva. Las sesiones revocadas no se recrean.
- Para organizaciones se reutiliza la revocación verificada existente y su auditoría. La variante RF-23 crea avisos V13 de forma transaccional y cancela las inscripciones confirmadas. La cuenta de la organización no se suspende. Si la verificación ya fue revocada, la consecuencia no se duplica.
- Una actividad publicada confirmada como infracción se bloquea y cancela sin el límite T−24 del creador. Las inscripciones confirmadas pasan a canceladas y se insertan avisos V13 dentro de la transacción. Repetir una decisión ya resuelta es conflicto y no duplica avisos.

## Esquema y límites

V20 añade el indicador de sanción a `account`, `moderation_report` y el historial de sanciones personales. Los objetivos usan claves foráneas a `account` o `activity` con una restricción que exige exactamente el destino correspondiente. El backend no implementa adjuntos de evidencia ni reglas de retención que la especificación no define.

La rama contiene contratos API JSON. El repositorio no tiene una interfaz de denuncias/moderación de RF-23, así que no se afirma que haya una pantalla para usuarios o administración. RF-27 y RF-28 pueden reutilizar `ModerationReport`, `ModerationService` y la auditoría, pero sus flujos y pantallas propios quedan fuera de RF-23.
