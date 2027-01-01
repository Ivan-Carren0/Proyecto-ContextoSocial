# RF-19 y las fuentes canónicas de relaciones

RF-19 consulta amistades y personas bloqueadas únicamente después de validar la
sesión personal, la elegibilidad de la cuenta, el vínculo de confianza vigente y
el permiso de la categoría solicitada.

La rama no tenía modelos persistentes de amistad ni de bloqueo. La migración V17
agrega dos fuentes compartidas para su uso por los flujos sociales y de seguridad
de RF-20, RF-22 y RF-23:

- `friendship` conserva una sola relación por par de personas, quién inició la
  solicitud y su estado pendiente, activo, rechazado o terminado.
- `account_block` conserva la dirección del bloqueo y si sigue activo, por lo que
  RF-23 podrá bloquear y desbloquear sin duplicar la relación.

Las vistas confiables devuelven solo el identificador de cuenta y el nombre
público. No incluyen correo, perfil privado, necesidades de apoyo ni información
interna. Una lista vacía representa que la fuente canónica no contiene filas para
esa persona. Las lecturas siguen protegidas por el permiso de categoría de RF-19.

La especificación backend v1.15 no está incluida en la carpeta `docs` de este
clon. La implementación aplica el alcance confirmado en esta tarea para
`FRIENDSHIPS` y `BLOCKED_USERS`. No agrega mensajería, denuncias ni moderación.
