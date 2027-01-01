# Contrato API EntreNos v1.15 — Adenda 01 para RF-20

**Estado:** vigente para el flujo backend de RF-20
**Base:** Especificación Backend EntreNos v1.15
**Compatibilidad:** adición de lectura. No modifica las operaciones mutantes ya definidas en v1.15.

## Motivo

La especificación v1.15 define las operaciones para crear una solicitud, decidirla y retirar una amistad. No define una operación para que la destinataria consulte las solicitudes entrantes. Como la decisión recibe el ID de la amistad, la destinataria necesita una lectura autenticada para obtenerlo.

Esta adenda incorpora esa lectura. El PDF v1.15 se conserva sin modificaciones.

## Consultar solicitudes entrantes

### `GET /api/friendships/requests`

Lista las solicitudes pendientes enviadas a la persona de la sesión.

**Autenticación y autorización**

- Requiere una sesión autenticada de una cuenta personal elegible para acceso.
- La identidad y la destinataria se determinan exclusivamente desde la sesión. La ruta no recibe un ID de cuenta.
- Es una lectura sin cambios de estado, por lo que no requiere token CSRF. Las operaciones mutantes de v1.15 conservan sus requisitos CSRF actuales.

**Respuesta `200 OK`**

`Content-Type: application/json`. El cuerpo es un arreglo ordenado por fecha de creación descendente y, en empate, por ID ascendente. Cada elemento contiene únicamente:

```json
{
  "id": "UUID de la amistad",
  "requesterDisplayName": "Nombre público de quien envió la solicitud",
  "createdAt": "fecha y hora ISO-8601 con desplazamiento"
}
```

`requesterDisplayName` puede ser `null` si la persona solicitante no tiene un perfil asociado. Cuando no existen solicitudes entrantes pendientes, la respuesta es `[]`.

**Errores**

- `401 Unauthorized` cuando no hay una sesión autenticada. Se usa el formato global de error API con código `AUTHENTICATION_REQUIRED`.
- `403 Forbidden` cuando hay sesión, pero la cuenta no es una persona elegible. No se devuelve información sobre solicitudes.

**Privacidad y caché**

- Solo incluye solicitudes `PENDING` cuyo destinatario es la persona autenticada.
- La persona solicitante, otras personas y cuentas no elegibles no obtienen una solicitud como entrante. Para una persona elegible que no es destinataria, el resultado es `[]`.
- La respuesta no incluye correo, ID de cuenta, datos privados del perfil, estado interno ni datos de otras relaciones.
- La respuesta incluye `Cache-Control: no-store` y `Referrer-Policy: no-referrer`.

## Operaciones mutantes existentes

Esta adenda no cambia las tres rutas de amistad definidas en v1.15:

- `POST /api/friendships/requests`
- `POST /api/friendships/{id}/decision`
- `DELETE /api/friendships/{id}`

La decisión de amistad opera sobre `Friendship`. No usa `TrustService.respond`, que pertenece al flujo separado de invitaciones de confianza.
