# RF-24 — Ayuda de emergencia

Estado del trabajo local en `feature/rf-24-ayuda-emergencia`. Esta nota describe la implementación y separa las verificaciones locales de las que requieren el despliegue real.

## Alcance y reglas

- Solo una cuenta personal activa puede activar, consultar o cancelar una alerta.
- Cada titular puede tener hasta 10 relaciones de confianza activas con el permiso `EMERGENCY_ALERTS`. La undécima asignación se rechaza. Se crean entregas para cada relación autorizada dentro de ese límite. Una respuesta autenticada válida de cualquiera termina la espera.
- Invitaciones pendientes, relaciones revocadas, permisos de otra categoría y cuentas no elegibles no reciben ni consultan la alerta.
- La ubicación es una instantánea, nunca seguimiento. Se toma solo si el perfil tiene ubicación habilitada y ambas coordenadas están disponibles. Se guarda con cuatro decimales y solo se devuelve al destinatario cuya relación y permiso siguen activos.
- La instantánea se borra al responder, cancelar, cumplir el plazo de 10 minutos o quedar sin destinatarios autorizados. Los campos mínimos de estado y tiempo se conservan para la alerta.
- La llamada nunca se inicia desde el servidor. El estado habilita enlaces `tel:131`, `tel:132` y `tel:133`, cada uno sujeto a una acción explícita de la persona.
- Una respuesta desde la persona de confianza a partir de `escalationReadyAt` se acepta como tardía, cambia el estado a `RESPONDED` y oculta los enlaces en la siguiente lectura.

## Persistencia y transacciones

V21 agrega `EMERGENCY_ALERTS` a la restricción existente de `trust_permission` y crea `emergency_alert` y `emergency_alert_delivery`. V1–V20 se mantienen intactas. Las claves únicas impiden duplicar una entrega para la misma alerta y vínculo. `Idempotency-Key` evita crear dos alertas por reintentos del mismo POST.

La alerta y todas sus entregas se guardan en una transacción. `Idempotency-Key` evita crear otra alerta o entregas cuando se repite el POST. Después del commit, la petición intenta un solo correo como intento de baja latencia, con los timeouts SMTP existentes. Las demás entregas quedan persistidas para el despachador del job. El límite independiente de RF-16 continúa siendo su configuración `ENTRENOS_ACTIVITY_CANCELLATION_DISPATCH_BATCH_SIZE`, con valor predeterminado 10. SOS usa `ENTRENOS_EMERGENCY_ALERT_DISPATCH_BATCH_SIZE`, con valor predeterminado 2. Una falla SMTP individual queda como reintento y no detiene las siguientes filas del lote. El job entrega presupuestos de tiempo independientes de 200 segundos para actividades y 55 para SOS. Antes de cada reclamo de correo exige al menos 30 segundos restantes, suficientes para los timeouts SMTP de 5, 10 y 10 segundos y el margen de persistencia. Quedan 45 segundos del máximo Hobby documentado de 300 para limpieza y respuesta. Bajo SMTP lento una invocación puede procesar menos filas que su máximo configurado; las filas no reclamadas siguen persistidas y recuperables.

El despachador reclama cada entrega con un token y lease persistidos de cinco minutos. Si una instancia cae después del reclamo, una ejecución posterior puede reclamar el lease vencido mientras la alerta siga dentro de su ventana y la autorización siga vigente. La semántica del correo es al menos una vez. Si SMTP aceptó el mensaje y la respuesta se perdió, un reintento puede enviar un duplicado. La restricción de base evita duplicar filas, no puede prometer una entrega SMTP exactamente una vez.

### Revocación y despacho concurrentes

La actualización de permisos y el reclamo del despacho bloquean la fila de `trust_relationship`. Ese reclamo transaccional, al cambiar la entrega a `SENDING` y persistir su lease, es el punto de serialización que marca el inicio del envío. Si la revocación se confirma primero, la entrega `PENDING` se cancela y el titular obtiene inmediatamente las acciones telefónicas si no queda otro destinatario vigente. Si el reclamo gana primero, el envío ya se considera iniciado y no se puede retirar del buzón. La revocación elimina el acceso de lectura/respuesta inmediatamente, aunque el correo ya se haya enviado.

Los intentos se limitan a ocho. El backoff aumenta aproximadamente a 1, 2, 4, 8, 16, 32 y 60 minutos entre intentos, y después del octavo fallo la entrega pasa a `FAILED`. El límite de filas por lote restringe cada consulta, mientras que la asignación de `EMERGENCY_ALERTS` limita a 10 los vínculos activos del titular. El cupo se comprueba bajo el bloqueo de la cuenta titular. Quitar el permiso o revocar el vínculo libera un cupo. Todas las entregas persistidas permanecen en el outbox y pueden ser reclamadas después. La revocación, respuesta, cancelación o vencimiento se vuelven a comprobar al reclamar cada entrega. Tras entrar a `NO_RESPONSE`, ya no se reclaman entregas nuevas. Un lease reclamado antes del plazo se considera envío iniciado y no puede retirarse de SMTP.

## Contrato implementado

Todas las rutas requieren sesión. Las escrituras requieren CSRF. Lecturas y respuestas usan `Cache-Control: no-store`. Los errores usan datos genéricos para no confirmar alertas de terceras personas.

| Método y ruta | Contrato |
| --- | --- |
| `POST /api/emergency-alerts` | Requiere el encabezado UUID `Idempotency-Key` y no necesita cuerpo. Devuelve `201` al crear, o `200` para la misma clave ya procesada. Incluye ID, estado, `startedAt`, `escalationReadyAt`, destinatarios disponibles y estado de las acciones telefónicas. |
| `GET /api/emergency-alerts/{id}` | Titular o destinatario con entrega, vínculo activo y permiso vigente. Reconcilia la fecha límite en la base. Solo el destinatario autorizado puede recibir la instantánea de ubicación, y solo mientras no se haya borrado por una transición terminal. |
| `POST /api/emergency-alerts/{id}/response` | Solo un destinatario asignado, elegible y con permiso actual. Repetir una respuesta propia es idempotente. Una respuesta tardía sigue siendo válida. |
| `POST /api/emergency-alerts/{id}/cancel` | Solo el titular. Cancelar una alerta `NO_RESPONSE` oculta los enlaces; repetir una cancelación es idempotente. Si ya está `RESPONDED`, devuelve ese estado sin alterarlo. |

Estados persistidos `CREATED`, `SENT`, `RESPONDED`, `NO_RESPONSE` y `CANCELLED`. Sin destinatarios autorizados, la alerta se crea como `NO_RESPONSE` y habilita llamadas de inmediato. El plazo se compara con `now >= startedAt + 10 minutos`.

Errores relevantes incluyen `400 INVALID_REQUEST`, `401 AUTHENTICATION_REQUIRED`, `403 PERMISSION_DENIED`, `404 EMERGENCY_ALERT_NOT_FOUND`, `409 STATE_CONFLICT` y `429 RATE_LIMITED`. El endpoint de permisos de confianza también responde `409 Conflict` cuando se intenta conceder `EMERGENCY_ALERTS` al superar el máximo de 10 vínculos activos. El limitador reutiliza el control de acceso persistente ya configurado, que por defecto permite cinco solicitudes por persona en quince minutos.

## Vercel y límites operativos

La aplicación web conserva `framework: "container"` y `Dockerfile.vercel`. `vercel.json` declara por separado el Daemon `emergency-alert-worker`, con `root: "."`, `entrypoint: "Dockerfile.emergency-worker"`, una instancia en `gru1`, memoria `1Gi` y gracia de terminación de 30 segundos. La guía oficial acepta Dockerfiles con sufijo y usa `root` como contexto de compilación. El output del proyecto Vercel es `.vercel/output`, diferente del root `.` del Daemon. No se cambió el Schedule existente `rf16-activity-cancellation-notices`, que sigue haciendo `POST /internal/jobs/activity-cancellation-notices` cada quince minutos.

La imagen web no activa el worker. `ENTRENOS_EMERGENCY_ALERT_WORKER_ENABLED` vale `false` por omisión en Spring y solo `Dockerfile.emergency-worker` lo establece en `true`. La imagen del Daemon recibe las variables de entorno del despliegue de acuerdo con Vercel. No se agregaron secretos a los archivos versionados. El Daemon necesitará las variables de Production para la base PostgreSQL y SMTP al desplegarse.

`gru1` es la región válida de São Paulo y se eligió como la opción Vercel más cercana a Chile. La región de Neon no aparece en los archivos del repositorio y no se inspeccionó una cuenta de Neon. Por eso no se puede confirmar que `gru1` sea también la región más próxima a la base. Esa distancia debe comprobarse antes de producción.

El worker sondea el outbox cada `PT2S`, reclama entregas con bloqueo y lease de cinco minutos y drena lotes secuenciales de hasta dos. El reintento mantiene la fila pendiente tras fallos SMTP. Al reiniciar el contenedor, las filas durables permanecen y un lease abandonado puede reclamarse al vencer. Vercel envía `SIGTERM`; la configuración concede 30 segundos. Si el proceso termina antes de completar el correo, no marca la entrega como enviada y el lease permite recuperarla. La semántica de SMTP es al menos una vez, no exactamente una vez.

Los timeouts SMTP configurados son 5 segundos de conexión, 10 de lectura y 10 de escritura. El máximo de 10 destinatarios en serie representa hasta 250 segundos de espera SMTP por un primer intento, más persistencia y polling, bajo el supuesto de que cada timeout se consume entero. Esto deja margen dentro de los diez minutos para una alerta individual mientras el worker, la base y el proveedor SMTP están disponibles. La activación HTTP consulta y selecciona como máximo un correo dentro de un presupuesto de 55 segundos, que deja el margen mínimo de 30 segundos exigido por el despachador después de la consulta de base. El worker continuo procesa el resto. El límite acota una alerta individual y no garantiza recepción si SMTP falla, ni una duración universal frente a cualquier carga simultánea. El Schedule cada quince minutos es recuperación, no una garantía para iniciar el despacho dentro de los diez minutos.

La configuración se contrastó campo por campo con el esquema oficial de Vercel, incluidos `root`, `entrypoint`, `instances`, `resources.requests.memory` y `terminationGracePeriodSeconds`. El CLI de Vercel no está instalado, por lo que no hubo validación con CLI. El motor Docker no está disponible porque el pipe de Docker Desktop no existe en este entorno y la imagen no se pudo construir ni ejecutar. Como alternativa, `mvn -o -B -ntp -DforkCount=1 "-DargLine=-javaagent:<byte-buddy-agent-1.17.8.jar>" clean test` pasó 510 pruebas con H2 y Flyway V1–V21. `mvn -o -B -ntp -DskipTests package` también compiló y empaquetó correctamente. `spring-boot:run` arrancó con H2 y el worker habilitado usando un heap máximo de 768 MiB; el log confirmó el sondeo del outbox cada 2.000 ms. Estas verificaciones no sustituyen la construcción y ejecución de la imagen Docker real.

Vercel Daemons sigue en beta y la guía indica que solo se ejecutan en Production. La declaración en el repositorio no inicia una instancia. No se hizo deploy ni se revisó el Dashboard. No se han probado una instancia real, el historial del Schedule, PostgreSQL/Neon ni SMTP real. Los límites publicados de cuota de Daemons son compartidos por proyecto y no se inspeccionó el plan ni el consumo del proyecto. No se agregaron Vercel Queues ni otro servicio externo.

La transición a `NO_RESPONSE` se persiste cuando `now >= escalationReadyAt` durante una lectura autenticada o una reconciliación del dispatcher. Con el Daemon activo, el worker ejecuta esa reconciliación al sondear el outbox cada `PT2S`, por lo que, con la instancia y la base disponibles, puede persistir el cambio en el siguiente sondeo. El Schedule de quince minutos funciona como recuperación y no ofrece esa proximidad. La declaración versionada del Daemon no demuestra que haya sido desplegado ni observado en Production. La recepción final del correo tampoco se garantiza ante fallos del proveedor.
## Política de ubicación cerrada para esta entrega

La instantánea de ubicación se elimina al responder, cancelar, quedar sin destinatarios autorizados o llegar exactamente a `escalationReadyAt`. Una respuesta tardía de un destinatario todavía autorizado puede completar la alerta, pero no recupera ni vuelve a mostrar la ubicación. Después de borrarse no existe otra ruta que la exponga. Mientras esté almacenada, solo puede leerla una persona destinataria con su vínculo activo, elegible y con `EMERGENCY_ALERTS` vigente. La lectura que coincide exactamente con el límite persiste `NO_RESPONSE`, elimina ambas coordenadas y ofrece los enlaces explícitos de llamada. Esta es la política conservadora acordada para RF-24.

Las pruebas locales usan H2 y un remitente SMTP de prueba. PostgreSQL/Neon no se ha validado en este trabajo. El Figma actual no contiene una pantalla SOS. El backend ofrece el contrato para que la interfaz lo integre; la experiencia visual no está implementada ni probada aquí.

