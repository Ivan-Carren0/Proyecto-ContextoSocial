# EntreNos: conectando personas, creando vínculos

**EntreNos** es una propuesta de plataforma web para fomentar la participación social de las personas mayores, facilitar actividades comunitarias y fortalecer sus redes de apoyo, respetando su autonomía, privacidad y preferencias.

## Problemática

El proyecto aborda la soledad no deseada y el aislamiento social en personas mayores. EntreNos busca facilitar el encuentro con otras personas y organizaciones de la comunidad, considerando barreras de acceso, legibilidad y participación.

## Objetivo

Desarrollar una plataforma web centrada en las personas mayores que facilite su participación en actividades y el fortalecimiento de vínculos sociales, con opciones accesibles y control personal de los datos.

## Usuarios

- **Personas mayores:** crean o consultan actividades, se inscriben y organizan su plan.
- **Organizaciones verificadas:** publican actividades y gestionan participantes según las funciones habilitadas para su tipo.
- **Personas de confianza:** acceden solo a las categorías autorizadas por la persona mayor; los permisos se pueden revocar y no permiten modificar su cuenta.

## Funcionalidades propuestas

- Registro, perfiles y preferencias de accesibilidad.
- Búsqueda, consulta, creación y participación en actividades comunitarias.
- Plan personal y recordatorios opcionales.
- Publicación y gestión de actividades por organizaciones verificadas.
- Permisos individuales para compartir información con personas de confianza.
- Ayuda de emergencia activada por la persona usuaria, bloqueo y denuncia de perfiles, y mensajería temporal.

## Documentación

- [Especificación de requerimientos](docs/Requerimientos_EntreNos.pdf)
- [Acta 1: reunión inicial con el stakeholder](docs/Acta_1_Reunion_Inicial_Stakeholder.pdf)
- [Acta 2: retroalimentación del stakeholder](docs/Acta_2_Retroalimentacion_Stakeholder.pdf)
- [Acta 3: revisión de resultados con el stakeholder](docs/Acta_3_Revision_de_Resultados_Stakeholder.pdf)

## Prototipo en Figma

- [Abrir prototipo navegable](https://www.figma.com/proto/S1pynOgBanqovaGyNHDHaa/entreNos?node-id=25-1040&p=f&t=46Y36GaNEC6BRdID-0&scaling=min-zoom&content-scaling=fixed&page-id=25%3A1039&starting-point-node-id=25%3A1040&show-proto-sidebar=1)

## Planificación

El seguimiento de tareas y avances del equipo se organiza en [ClickUp](https://sharing.clickup.com/90171523485/b/h/2kza8gcx-757/280b9bf1c0e3544) y la planificación temporal se consulta en la [Carta Gantt del proyecto](https://docs.google.com/spreadsheets/d/1j8F1AY9ADk7CSWXXZ-1m2yxGsdhvE7RNEiQ_CLiTb1I/edit?gid=0#gid=0).

## Estado del proyecto

El backend incluye registro personal, acceso y recuperación de contraseña, además de creación de actividades. La creación de actividades corresponde a RF-10 en la especificación backend v1.15 y a RF-07 en el PDF anterior de requerimientos. RF-03 de la especificación v1.15 corresponde al borrado lógico de cuentas y sigue pendiente.

La creación admite personas activas con correo verificado. El servicio también valida organizaciones activas y verificadas, pero el registro organizacional y su revisión administrativa (RF-04 y RF-05) aún no están disponibles de punta a punta. Por eso, el escenario organizacional no se declara operativo.

Neon Free aparece como proveedor seleccionado en la especificación backend v1.15. La aplicación y sus migraciones todavía no se han validado contra PostgreSQL o Neon.

## Integrantes

- Bárbara Sanhueza
- Diego Torres
- Iván Carreño

## Convención de trabajo

### Ramas

- La rama main contiene la versión estable del proyecto.
- Cada tarea se desarrolla en una rama separada con el formato nombre/tarea.
- Los cambios se revisan antes de incorporarse a main.

### Mensajes de commit

- feat: nueva funcionalidad.
- fix: corrección de errores.
- docs: cambios en la documentación.
- style: cambios visuales.

### Reglas generales

- No trabajar directamente en la rama main.
- Crear commits que describan claramente cada cambio importante.
- Validar los cambios correspondientes antes de unir una rama.
- Coordinar con el equipo antes de modificar el trabajo de otra persona.
