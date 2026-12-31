# RF-19, dependencias de categorías

La especificación backend v1.15 incluye amistades y usuarios bloqueados entre
las categorías de permiso de una persona de confianza. RF-19 permite otorgar o
revocar esos permisos y vuelve a comprobar el vínculo activo y el permiso en
cada lectura.

En la base actual no existen modelos ni persistencia para la lista de amistades
ni para los perfiles bloqueados. La especificación sitúa la amistad como dato
reutilizado por metas y mensajería, y el flujo de bloqueo dentro de RF-23. Por
eso el endpoint devuelve `501 NOT_IMPLEMENTED` para `FRIENDSHIPS` y
`BLOCKED_USERS`, incluso cuando la persona titular otorgó el permiso. Devolver
una lista vacía presentaría como completa una fuente de datos que todavía no
existe, y agregar esos modelos aquí ampliaría RF-19 con los flujos de otros
módulos.

Las categorías siguen siendo configurables. Sin permiso, vínculo activo o
identidad elegible, la solicitud se rechaza antes de llegar al estado `501`.
La prueba `friendshipAndBlockedUserViewsStayUnavailableUntilTheirDataModulesExist`
verifica ambas respuestas después de conceder los permisos.

La lectura de estas dos categorías queda pendiente hasta integrar las fuentes
de amistades y bloqueos. Esa integración deberá conservar la autorización de
RF-19 y exponer solo la información mínima de cada lista.
