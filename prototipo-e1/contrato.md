# Contrato REST propuesto para revisión con Kevin

El C4 adjunto describe la arquitectura propuesta. Para E1 se propone un inicio por turno, una autorización por turno y un enlace por UUID desde la inspección. Los identificadores de turno son enteros positivos de 64 bits. Las bases son independientes.

| Servicio | Ruta | Petición JSON | Respuesta 201 o 200 |
|---|---|---|---|
| Inspecciones | `POST /inspecciones` | `{"turnoId":101}` | `{"inspeccionId":"53247794-17ef-47c4-ae52-fd834f9c4175","turnoId":101,"autorizacionId":"a2c049d7-e752-4725-b23a-209578a8d590","estado":"INICIADA"}` |
| Turnos y Pagos | `POST /turnos/{id}/autorizaciones-inspeccion` | `{}` | `{"autorizacionId":"a2c049d7-e752-4725-b23a-209578a8d590","turnoId":101}` |

Ambas rutas requieren `Content-Type: application/json` e `Idempotency-Key`, una cadena de 1 a 128 caracteres alfanuméricos, punto, guion o guion bajo. Turnos y Pagos exige además `Authorization: Bearer <token>`. Inspecciones genera un identificador de solicitud UUID para el salto REST. Turnos y Pagos acepta ese identificador en `X-Request-Id` o genera uno. Las respuestas incluyen dicha cabecera para correlación.

Los identificadores de autorización e inspección son cadenas UUID y `estado` es la cadena `INICIADA`. La primera creación devuelve 201. Repetir la misma clave y turno devuelve 200 con el recurso persistido. Cada servicio vincula la clave con el turno desde el primer intento válido, incluso si el resultado posterior es un rechazo. Cambiar el turno para una clave ya vinculada devuelve 409. Una clave distinta para un turno con inicio reservado por una autorización existente devuelve 409. Los errores de elegibilidad se pueden volver a evaluar con la misma clave.

Los errores de API se representan como `{"codigo":"PAGO_NO_CONFIRMADO"}`.

| HTTP | Código | Condición |
|---|---|---|
| 400 | SOLICITUD_INVALIDA | Clave, turno o JSON inválido |
| 401 | CREDENCIAL_INVALIDA | Credencial entre servicios incorrecta o ausente en Turnos y Pagos |
| 404 | TURNO_INEXISTENTE | Turno ausente |
| 409 | PAGO_NO_CONFIRMADO | Pago ausente o sin confirmar |
| 409 | TURNO_NO_HABILITADO | Turno deshabilitado |
| 409 | CLAVE_REUTILIZADA | Clave asociada a otro turno |
| 409 | TURNO_YA_AUTORIZADO | Otra clave obtuvo la autorización |
| 415 | FORMATO_NO_SOPORTADO | Tipo de contenido distinto de JSON |
| 502 | RESPUESTA_TURNOS_INVALIDA | Credencial rechazada o respuesta no reconocida del servicio remoto |
| 503 | TURNOS_NO_DISPONIBLE | Fallo de comunicación o error 5xx remoto |
| 503 | PERSISTENCIA_NO_DISPONIBLE | Fallo en la base local |
| 504 | TURNOS_TIEMPO_AGOTADO | Venció el plazo de la llamada |

Se propone un plazo configurable de 3 segundos para la llamada síncrona completa. Inspecciones espera la respuesta y valida su contenido antes de guardar. Si vence el plazo o la respuesta se pierde, el cliente repite con la misma clave. Turnos y Pagos puede haber confirmado su escritura y devuelve el UUID existente. El mismo mecanismo recupera una autorización guardada cuando falla la escritura local de Inspecciones. Si se pierde la respuesta final después de guardar la inspección, el reintento lee la inspección local. Cada escritura se confirma en su propia base.

Pendiente de acordar con Kevin: cardinalidad de un inicio por turno, alcance y retención de claves, vencimiento o revocación de autorizaciones, ruta pública de Inspecciones y autenticación de usuarios para una integración posterior.
