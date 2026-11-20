# Resultados de la ejecución local

Ejecutado el 18 de noviembre de 2026 en Windows con Java 21.0.13, Spring Boot 4.0.1, PostgreSQL 18.6 y Node.js 26.13.1. Maven empaquetó ambos JAR. La suite `node pruebas/integracion.mjs` terminó con código 0 contra dos bases reales de un clúster local dedicado.

| Escenario | Resultado esperado | Resultado observado |
|---|---|---|
| 01. Turno pagado y habilitado | 201 y UUID vinculados | 201. El UUID de autorización coincidió en ambas bases. |
| 02. Turno inexistente | 404 `TURNO_INEXISTENTE` | 404 con ese código. Sin autorización ni inspección. |
| 03. Pago pendiente | 409 `PAGO_NO_CONFIRMADO` | 409 con ese código. El pago siguió pendiente y no se crearon registros de inicio. |
| 04. Turno deshabilitado | 409 `TURNO_NO_HABILITADO` | 409 con ese código. Sin autorización ni inspección. |
| 05. Reintento y cambio de datos | 200 con los mismos IDs y 409 al cambiar el turno | Ambos servicios conservaron sus UUID y rechazaron el cambio de turno. También se rechazó reutilizar una clave vinculada en un intento fallido. |
| 06. Concurrencia | Un 201 por turno, otras respuestas 200 o 409 según la clave | Ocho solicitudes con la misma clave produjeron un 201 y siete 200 con el mismo contenido. Ocho con claves distintas produjeron un 201 y siete 409. |
| 07. Servicio detenido o respuesta demorada | 503 o 504 sin inicio local, seguido de reintento seguro | Con el servicio detenido se obtuvo 503. Al demorar la respuesta después de confirmar la autorización se obtuvo 504. En ambos casos la inspección se creó al reintentar con la misma clave. El segundo caso conservó el UUID remoto. |
| 08. Credencial ausente o incorrecta | 401 en Turnos y Pagos | 401 en ambas peticiones y ninguna autorización. |
| 09. Reinicio de aplicaciones | 200 con los IDs previos | Tras detener y volver a arrancar los dos procesos Java, se obtuvo 200 y se comprobó el mismo vínculo en las bases. PostgreSQL siguió en ejecución durante el escenario. |
| 10. Escritura local interrumpida | 503, autorización persistida y recuperación con la misma clave | Una restricción temporal en Inspecciones provocó 503. La autorización existía y la inspección estaba ausente. Tras quitar la restricción, el reintento devolvió 201 con el UUID original. |

En el primer intento, el límite de conexiones del clúster local impidió que `psql` preparara los datos mientras estaban abiertos ambos pools. Se configuraron cinco conexiones máximas por servicio y se repitió la suite completa con los resultados de la tabla.

La suite verifica comportamiento funcional. El plazo de tres segundos es configuración. Las ocho peticiones simultáneas verifican unicidad y no constituyen una medición de rendimiento.

El 19 de noviembre de 2026 se volvieron a compilar los dos JAR tras mover los servicios a `src/`. Los diez escenarios de la suite integral volvieron a pasar.
