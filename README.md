# GA-TL-03 — Diseño y documentación del API REST con OpenAPI 3

Actividad de Aplicaciones Distribuidas del PFC **Revisión Técnica Vehicular (RTV)**. Los contratos se organizan por módulo y por estudiante.

## Estudiantes y carpetas

Las rutas de la tabla son relativas a `GA-TL-03/`.

| Estudiante | Módulo asignado | Carpeta |
|---|---|---|
| Kevin Garcia | Turnos y pagos | [garcia-kevin/](garcia-kevin/) |
| Diego José Giraldo Cagua | Inspecciones | [giraldo-diego/](giraldo-diego/) |
| Allison Michelle Mera Jumbo | Vehículos y clasificación | [mera-allison/](mera-allison/) |
| Nixon Antonio Piguave Montaño | Usuarios, roles y auditoría | [piguave-nixon/](piguave-nixon/) |

## Contenido de cada carpeta

- **`docs/api/`**: contrato `openapi.yaml`, colección de Postman y entorno exportados como JSON.
- **`docs/`**: documento de decisiones de diseño, trazabilidad de endpoints y requisitos, tabla de aportes y declaración de uso de IA, en LaTeX y PDF.
- **`docs/img/` o `evidencias/`**: capturas de validación y evidencias del estudiante.

## Consulta y validación

1. Abrir el `docs/api/openapi.yaml` del estudiante en [Swagger Editor](https://editor.swagger.io/) para consultar las operaciones y validar el contrato.
2. Importar en Postman la colección y el entorno de esa misma carpeta. Seleccionar el entorno y configurar la URL base y el token JWT cuando la operación lo requiera.
3. Consultar el PDF de `docs/` para revisar las decisiones de diseño y su relación con los requisitos del PFC.
