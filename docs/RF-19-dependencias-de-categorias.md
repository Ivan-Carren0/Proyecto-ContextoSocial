# RF-19, dependencias de categorías

La especificación backend v1.15 incluye amistades y usuarios bloqueados entre
las categorías de permiso de una persona de confianza. RF-19 permite otorgar o
revocar esos permisos y vuelve a comprobar el vínculo activo y el permiso en
cada lectura.

El análisis inicial de esta rama encontró que RF-19 respondía `501 NOT_IMPLEMENTED`
para `FRIENDSHIPS` y `BLOCKED_USERS`. Esta rama resuelve la brecha con V17, que
agrega fuentes canónicas reutilizables: `friendship` para relaciones de amistad
y `account_block` para bloqueos dirigidos. RF-19 solo consulta las fuentes
después de validar sesión, elegibilidad, vínculo activo y permiso explícito de
categoría, y responde con identificador y nombre público. Mensajería, denuncias
y moderación siguen fuera de RF-19. RF-20, RF-22 y RF-23 pueden reutilizar las
mismas relaciones sin mantener copias paralelas.

Las categorías siguen siendo configurables. Sin permiso, vínculo activo o
identidad elegible, la solicitud se rechaza antes de llegar al estado `501`.
La prueba `friendshipAndBlockedUserViewsStayUnavailableUntilTheirDataModulesExist`
verifica ambas respuestas después de conceder los permisos.

La lectura de estas dos categorías queda pendiente hasta integrar las fuentes
de amistades y bloqueos. Esa integración deberá conservar la autorización de
RF-19 y exponer solo la información mínima de cada lista.
