# RF-19: relaciones canónicas

V17 incorpora fuentes persistidas compartibles para las relaciones de amistad y bloqueo. El modelo de amistad se representa con `Friendship` y `FriendshipState`. Los bloqueos se representan con `AccountBlock`.

RF-19 reutiliza estas fuentes para las categorías autorizadas `FRIENDSHIPS` y `BLOCKED_USERS`. La lectura exige una cuenta elegible, un vínculo de confianza vigente y el permiso de la categoría correspondiente. Una lista vacía es válida cuando la fuente no contiene relaciones para la persona titular.

La respuesta de ambas categorías se limita a `accountId` y `displayName`. No se exponen correos, datos privados del perfil ni campos internos.

RF-20, RF-22 y RF-23 pueden reutilizar las fuentes canónicas de V17. Sus flujos propios quedan fuera del alcance de RF-19.
