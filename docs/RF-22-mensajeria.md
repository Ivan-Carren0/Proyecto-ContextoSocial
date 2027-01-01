# RF-22 — Mensajería directa

Esta implementación expone mensajería directa entre dos cuentas personales elegibles. Reutiliza la amistad canónica de RF-20, los bloqueos persistidos de RF-19 y las inscripciones de actividades de RF-14. No crea grupos ni mezcla invitaciones de confianza con amistades.

## Contrato HTTP

Todas las rutas usan la sesión EntreNos. Las operaciones `POST` requieren el token CSRF de la aplicación. Las respuestas de conversación y los errores de estas rutas usan `Cache-Control: no-store`.

| Método y ruta | Uso |
| --- | --- |
| `GET /api/conversations?limit=50` | Lista conversaciones propias con mensajes aún vigentes, ordenadas por el mensaje vigente más reciente. `limit` acepta de 1 a 100. La lista no incluye texto ni vista previa. |
| `POST /api/conversations` | Recibe `{"otherPersonAccountId":"<uuid>"}` e inicia la conversación directa o devuelve la pareja canónica ya existente. Puede devolver una conversación recién creada sin mensajes; todavía no aparece en la bandeja. |
| `GET /api/conversations/{conversationId}/messages?limit=50&cursor=...` | Lee mensajes vigentes de una conversación propia mediante cursor. El tamaño predeterminado es 50 y el máximo 100. |
| `POST /api/conversations/{conversationId}/messages` | Recibe `{"text":"..."}` y persiste un mensaje de texto plano. Devuelve `201` al guardarlo. |

Las solicitudes inválidas responden `400`, una cuenta personal no elegible responde `403`, una conversación ausente o ajena responde `404`, y una relación no habilitante responde `409`. Los errores no devuelven el texto enviado. Al alcanzar la cuota se responde `429` con `Retry-After` en segundos.

## Autorización para enviar

Se valida al crear la conversación y antes de cada envío. Debe existir una amistad canónica activa entre ambas personas, o ambas deben tener inscripciones confirmadas en la misma actividad publicada. La ventana por actividad comienza cuando la actividad y las dos inscripciones ya existen y confirmadas. Sigue habilitada antes y durante la actividad, también si la actividad queda marcada como completada, hasta antes de `startsAt + durationMinutes + 24 horas`. El límite es exclusivo. Cancelar la actividad o una inscripción elimina esa vía de acceso.

Un bloqueo activo en cualquiera de los sentidos impide crear una conversación o enviar, aunque exista amistad o actividad compartida. El bloqueo no impide leer el historial vigente ni extiende su duración. Al terminar una amistad y no quedar una actividad habilitante, la conversación se mantiene de solo lectura mientras conserve mensajes vigentes.

## Mensajes y concurrencia

La base mantiene una sola fila de conversación por pareja de UUID ordenados y una clave única sobre la pareja. La creación bloquea las cuentas participantes en orden estable y conserva la restricción única como última defensa frente a duplicados concurrentes.

Los mensajes admiten texto plano de hasta 2.000 puntos de código Unicode. Se aceptan acentos, emojis, tabulaciones y saltos de línea. Se rechazan texto vacío o compuesto solo por espacios, controles no permitidos y contenido sobre el límite. El emisor se valida como participante en el servicio y en la entidad.

La cuota persistente permite 15 mensajes aceptados por persona dentro de cualquier ventana móvil de 60 segundos, sumada entre sus conversaciones. Se calcula sobre `conversation_message`, por lo que no necesita una tabla de cuota independiente. Cada envío bloquea la fila de la cuenta, por lo que varias instancias comparten la serialización. Los mensajes rechazados y las lecturas no consumen cuota.

## Vencimiento y limpieza

El servidor calcula `sentAt` en UTC y guarda `expiresAt = sentAt + 14 días`. Las consultas excluyen mensajes cuando `now >= expiresAt`, incluso después de restaurar una copia de seguridad y antes de la eliminación física. La bandeja no presenta conversaciones que no tengan mensajes vigentes. El plazo de 14 días aplica al contenido de cada mensaje, no a los metadatos de la conversación. La limpieza elimina físicamente filas de `conversation_message`; conserva en `conversation` los identificadores de ambas personas y `created_at`. Una conversación sin mensajes vigentes permanece oculta en la bandeja y puede reutilizarse al abrir o enviar un mensaje nuevo.

La limpieza elimina un lote acotado de mensajes vencidos y se puede repetir. Se ejecuta desde el trabajo protegido ya existente `POST /internal/jobs/activity-cancellation-notices`, después del despacho de avisos de cancelación. Si el dispatcher lanza una excepción inesperada, el controlador intenta igualmente la limpieza y vuelve a lanzar el error original; si la propia limpieza también falla, ese error se adjunta como suprimido. Así se conserva visible el fallo del job. Mantiene el `CRON_SECRET`, la frecuencia y el schedule actuales. No se agrega una programación adicional.

## Privacidad e interfaz

Las respuestas solo identifican la conversación, la cuenta participante, el nombre público y los campos del mensaje necesarios. No incluyen correo, coordenadas, necesidades de apoyo, recibos de lectura, conteos no leídos ni previsualizaciones en la bandeja. Los cuerpos se omiten de `toString`, errores y logs de aplicación.

El repositorio no contiene una pantalla ni un componente de mensajería. La API expone `429` y `Retry-After` en segundos. El texto acordado para una alerta futura es “Alcanzaste el límite de 15 mensajes por minuto. Podrás enviar otro mensaje en {tiempo restante}.” La implementación de API forma la duración con singular o plural correcto (`1 segundo` o `N segundos`). La alerta visual que mantenga la lectura disponible y bloquee reintentos del cliente queda pendiente de integrar cuando exista esa interfaz.

## Persistencia y verificación

`V19__create_direct_conversations.sql` agrega conversación y mensajes, claves foráneas, unicidad de pareja e índices de lectura, cuota y vencimiento. Se conserva el historial V1–V18. La validación de migraciones y de las consultas se ejecuta con H2 en modo PostgreSQL. PostgreSQL real y Neon no forman parte de la validación local de esta rama.
