# Peticiones de demostración

Ejecuta con las aplicaciones levantadas y `src/turnos-pagos/db/demo.sql` cargado. Los ejemplos usan PowerShell y los puertos por defecto. El código HTTP aparece en la primera línea. En una base nueva, espera 201 para el primer inicio de 101. Una segunda llamada con la misma clave devuelve 200 y los mismos UUID.

```powershell
'{"turnoId":101}' | curl.exe -si http://127.0.0.1:8082/inspecciones -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-101' --data-binary '@-'
'{"turnoId":101}' | curl.exe -si http://127.0.0.1:8082/inspecciones -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-101' --data-binary '@-'
```

Las siguientes peticiones deben devolver, en orden, 404 `TURNO_INEXISTENTE`, 409 `PAGO_NO_CONFIRMADO`, 409 `TURNO_NO_HABILITADO` y 409 `CLAVE_REUTILIZADA`.

```powershell
'{"turnoId":999}' | curl.exe -si http://127.0.0.1:8082/inspecciones -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-999' --data-binary '@-'
'{"turnoId":102}' | curl.exe -si http://127.0.0.1:8082/inspecciones -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-102' --data-binary '@-'
'{"turnoId":103}' | curl.exe -si http://127.0.0.1:8082/inspecciones -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-103' --data-binary '@-'
'{"turnoId":102}' | curl.exe -si http://127.0.0.1:8082/inspecciones -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-101' --data-binary '@-'
```

Estas dos peticiones directas a Turnos y Pagos deben devolver 401 `CREDENCIAL_INVALIDA`.

```powershell
curl.exe -si http://127.0.0.1:8081/turnos/101/autorizaciones-inspeccion -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-101' -d '{}'
curl.exe -si http://127.0.0.1:8081/turnos/101/autorizaciones-inspeccion -H 'Content-Type: application/json' -H 'Idempotency-Key: demo-101' -H 'Authorization: Bearer token-invalido-de-prueba' -d '{}'
```

Para simultaneidad, servicio detenido o demorado, reinicio y recuperación de una escritura interrumpida, ejecuta `node pruebas/integracion.mjs` como se indica en el README.
