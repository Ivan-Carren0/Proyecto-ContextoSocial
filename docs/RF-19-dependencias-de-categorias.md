# RF-19: dependencias de categorías

## Estado de FRIENDSHIPS y BLOCKED_USERS

Las categorías `FRIENDSHIPS` y `BLOCKED_USERS` ya cuentan con lecturas implementadas en RF-19. `TrustService` consulta las fuentes persistidas canónicas incorporadas en V17 y devuelve una lista válida, incluso cuando no hay relaciones guardadas.

Antes de exponer resultados se comprueban la elegibilidad de la cuenta, el vínculo de confianza vigente y el permiso concedido para la categoría solicitada. La respuesta incluye únicamente `accountId` y `displayName` por elemento. No incluye correo, otros datos privados del perfil ni campos internos.

## Fuentes canónicas de V17

- `Friendship` y `FriendshipState` representan la fuente persistida reutilizable para amistades.
- `AccountBlock` representa la fuente persistida reutilizable para bloqueos.

Estas fuentes son compartidas por dominio. RF-19 permite consultar los datos mínimos autorizados mediante el vínculo de confianza. No crea una relación separada de amistad o bloqueo para cada categoría.

## Dependencias y límites

RF-20, RF-22 y RF-23 pueden reutilizar las fuentes canónicas de V17. Sus flujos propios no forman parte de RF-19. Esta implementación no añade mensajería, denuncias ni moderación.

## Verificación

`TrustIntegrationTest` cubre lecturas con datos persistidos, permisos, vínculo revocado, cuenta inelegible y listas vacías autorizadas.
