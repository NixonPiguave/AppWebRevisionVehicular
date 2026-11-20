# TA-PFC-E1 · Prototipo de inicio de inspección

Aporte de Diego Giraldo, líder de desarrollo. El [contrato REST](contrato.md) es una propuesta para revisar con Kevin, quien mantiene el C4 y los ADR.

## Inspección del RTV existente

El repositorio tiene un backend Spring Boot 4.0.1 con Java 21, Maven Wrapper 3.9.12, PostgreSQL, Spring Data JPA y seguridad JWT. El backend configura el puerto 8080 y una base principal `rtv` en 5432. El frontend usa Angular 21. Los servicios de código `TurnosServiceImpl` e `InspeccionServiceImpl` pertenecen al mismo backend y dependen de sus repositorios y entidades.

El prototipo conserva Java 21 y Spring Boot 4.0.1. Usa los conceptos de turno, pago e inspección del RTV y modela su mínimo necesario con JDBC. Funciona en esta carpeta con dos JAR independientes, dos bases y un POST síncrono HTTP/JSON, según el C4 propuesto. El módulo `soporte-http` es una biblioteca incluida en los JAR. Contiene el manejo de errores, validaciones comunes, correlación y reserva de claves.

## Requisitos y configuración

Cada servicio tiene su propia carpeta Maven bajo `src/`. El `pom.xml` de cada uno declara las dependencias y su `application.properties` configura el servicio mediante variables de entorno.

```text
src/
├── inspecciones/
│   ├── pom.xml
│   ├── src/main/java/
│   └── src/main/resources/
│       ├── application.properties
│       └── schema.sql
└── turnos-pagos/
    ├── pom.xml
    ├── src/main/java/
    ├── src/main/resources/
    │   ├── application.properties
    │   └── schema.sql
    └── db/demo.sql
```

Para compilar ambos servicios desde GitHub, incluye la carpeta `prototipo-e1/` completa. El `pom.xml` raíz y `soporte-http/` forman parte de la compilación.

- JDK 21, Maven 3.9.x o el Wrapper del backend y PostgreSQL con `psql`. Se eligió PostgreSQL 18 para la demostración.
- Node.js 22 o posterior para la suite integral y `curl` para las peticiones manuales.
- Los servicios escuchan por defecto en 127.0.0.1. Turnos y Pagos escucha en 8081 e Inspecciones en 8082. El ejemplo usa PostgreSQL en 55432 para evitar interferir con la base del RTV.

Ejecuta los comandos desde `prototipo-e1`. Para crear un clúster local dedicado, ejecuta lo siguiente una vez con las herramientas de PostgreSQL en PATH. `-W` pide la contraseña del administrador de ese clúster.

```powershell
New-Item -ItemType Directory -Force .local | Out-Null
initdb -D .local/pg -U postgres -W -A scram-sha-256 --locale=C --encoding=UTF8
pg_ctl -D .local/pg -l .local/postgres.log -o '-p 55432 -h 127.0.0.1' start
```

Carga las variables de [configurar.example.ps1](configurar.example.ps1) en la sesión de PowerShell. Si el entorno restringe la ejecución de archivos PS1, pega sus asignaciones en la consola. Usa dos contraseñas locales distintas y un token compartido por ambos servicios. Este ejemplo genera valores temporales en memoria para la primera configuración. Conserva las mismas contraseñas en las siguientes sesiones si reutilizas el clúster.

```powershell
. .\configurar.example.ps1
$env:TURNOS_DB_PASSWORD = [guid]::NewGuid().ToString('N')
$env:INSPECCIONES_DB_PASSWORD = [guid]::NewGuid().ToString('N')
$env:RTV_SERVICE_TOKEN = [guid]::NewGuid().ToString('N')
psql -X -U postgres -d postgres -f db/preparar.psql
```

Ejecuta `preparar.psql` una sola vez por clúster dedicado. Crea las bases `rtv_turnos_pagos` y `rtv_inspecciones` con propietarios distintos y revoca la conexión a cada base para `PUBLIC`. Cada JAR usa solo sus variables de conexión. Su `schema.sql` prepara las tablas en el arranque y conserva los registros existentes. El ejemplo de configuración permite cambiar las URL JDBC, los puertos, la URL de Turnos y el plazo REST inicial de 3 segundos.

## Compilar y arrancar

```powershell
mvn package
# Alternativa con el Maven Wrapper existente
..\backend\mvnw.cmd -f pom.xml package
```

Arranca los JAR en dos terminales con las variables configuradas. Asigna el mismo `RTV_SERVICE_TOKEN` en ambas.

```powershell
java -jar src/turnos-pagos/target/turnos-pagos-1.0.0-SNAPSHOT.jar
```

```powershell
java -jar src/inspecciones/target/inspecciones-1.0.0-SNAPSHOT.jar
```

Carga los datos ficticios cuando Turnos y Pagos haya arrancado. El archivo de datos se puede ejecutar de nuevo y conserva los registros existentes.

```powershell
$env:PGPASSWORD = $env:TURNOS_DB_PASSWORD
psql -X -v ON_ERROR_STOP=1 -U $env:TURNOS_DB_USER -d rtv_turnos_pagos -f src/turnos-pagos/db/demo.sql
Remove-Item Env:PGPASSWORD
```

## Demostración y pruebas automatizadas

[peticiones.md](peticiones.md) contiene comandos curl y salidas esperadas para la demostración. Para la suite, detén los dos JAR manuales y deja PostgreSQL en ejecución con las bases preparadas. La suite arranca y detiene sus propios procesos Java en los puertos configurados, genera turnos ficticios por ejecución y registra los detalles en `.local/`. Usa `PGHOST`, `PGPORT` y los nombres de base del script de preparación. Si `psql` no está en PATH, define `PSQL` con la ruta del ejecutable. Ejecuta la suite en bases de demostración dedicadas, ya que conserva filas ficticias para inspección y crea temporalmente una restricción para simular un fallo.

```powershell
node pruebas/integracion.mjs
```

Consulta [resultados.md](resultados.md) para comparar las expectativas con lo observado.

## Decisiones para defender

- **Elegibilidad.** Turnos y Pagos bloquea la fila del turno dentro de una transacción y consulta el pago bajo bloqueo. Crea la autorización solo tras verificar existencia, pago confirmado y turno habilitado. La API de inicio solo consulta los pagos.
- **Concurrencia.** Cada base vincula primero la clave al turno. PostgreSQL resuelve la competencia por la clave con una restricción única. La autorización es única por turno. La inspección es única por turno, clave y autorización. Si dos peticiones con la misma clave llegan al registro local, una inserta y la otra lee la fila que ganó.
- **Recuperación.** El commit de la autorización y el de la inspección son independientes. Si la respuesta resulta incierta o si falla el insert local, el cliente conserva la misma clave. Turnos y Pagos devuelve el UUID previo y se completa la inspección. Si ya se guardó la inspección, el reintento devuelve su representación persistida.
- **Diagnóstico.** El `X-Request-Id` liga los registros HTTP de ambos servicios. Los logs informan estado HTTP o clase de error de persistencia y omiten credenciales, claves de idempotencia y cuerpos.

## Alcance y puntos para Kevin

La demostración cubre autorización e inicio de inspección. Los pagos y turnos se cargan por SQL y el frontend Angular queda fuera de este flujo. El HTTP local y un token compartido sirven para la prueba en loopback. Una integración posterior requiere decidir TLS y autenticación y autorización de usuarios. La recuperación depende del reintento del cliente con la misma clave. Las claves y autorizaciones se conservan indefinidamente en el prototipo. La cardinalidad de un inicio por turno, la retención, la revocación y los estados exactos de elegibilidad quedan para revisión. La implementación sigue la topología del C4 adjunto. El archivo SQL de cada servicio crea la versión inicial del esquema y los cambios futuros requerirían migraciones versionadas.
