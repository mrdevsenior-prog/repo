# Backend de Log Audit

API para enviar eventos al producer Log Audit y consultar y editar registros en MongoDB. El backend expone sus rutas bajo `/api/v1/audit` y se empaqueta en un JAR de Spring Boot. La conexión a MongoDB y la URL del producer se configuran mediante variables de entorno.

El proyecto usa Java **25**, Spring Boot **4.0.9** y Gradle Wrapper **9.1.0**.

## Funcionalidad

- `POST /api/v1/audit/security/log`: envía el evento completo al producer configurado en `AUDIT_API_URL`, reutilizando la POC reactiva con WebClient, MapStruct, dominio y puertos hexagonales.
- Conserva las cuatro cabeceras, los veinte detalles del ejemplo, las fechas con su zona y los campos dinámicos de `channel_payload_header`. Incluye validación, timeouts, manejo de rechazos y ausencia de reintentos o redirecciones del POST.
- Consulta de `lineage_audit.tapp_audit_events`, configurable por entorno.
- Búsqueda literal, sin distinguir mayúsculas, en UID, usuario, sesión, operación, documento y cuenta BT.
- Filtros combinados por aplicación, prioridad e intervalo `[desde, hasta)`.
- El resumen «hoy» utiliza `AUDIT_TIMEZONE`, por defecto `America/Lima`.
- Paginación y ordenamiento en MongoDB, con desempate por `_id`.
- Resúmenes calculados sobre todos los resultados filtrados, no solo la página visible.
- Estadísticas calculadas en MongoDB, con series por día, prioridad, aplicación, acción y hora.
- Catálogos de aplicación y prioridad leídos de la colección.
- Consulta del documento completo convertido desde BSON y edición mediante Extended JSON con revisión para detectar cambios concurrentes.
- Se conservan los campos dinámicos de `event_message`, incluidos los dos formatos de `channel_payload_detail` usados por la POC.

El POST envía el evento al producer. La persistencia inicial continúa por el flujo del producer y el consumer, por lo que un envío exitoso puede tardar en aparecer en `/api/v1/audit/events`. La edición reemplaza el documento completo en la colección MongoDB configurada, conserva su `_id` e incrementa `edit_revision`. Si cambia el UID, la consulta posterior se realiza con el nuevo UID.

Todo el backend está en un único proyecto Gradle y en `src/main/java/pe/com/scotiabank/tapp/audit/`, incluidas las constantes HTTP, DTOs, mappers, servicios y cliente del producer. Hay una sola clase de inicio, `AuditApplication`, y un solo servidor WebFlux/Netty. Los fuentes y las pruebas de la POC de envío están integrados en ese mismo proyecto.

El POST conserva el flujo reactivo con WebClient. Las consultas usan `MongoTemplate` y se ejecutan en `Schedulers.boundedElastic()`, fuera de los hilos del servidor Netty.

## Compilar y ejecutar con tu MongoDB

Para compilar, usa JDK 25. Para ejecutar las consultas, configura una instancia de MongoDB. Configura también la URL del producer si vas a enviar eventos.

Abre esta carpeta como proyecto Gradle en IntelliJ y selecciona JDK 25 como Gradle JVM. En PowerShell:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-25'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

# URI y base del MongoDB donde el consumer ya escribe.
$env:MONGODB_URI = 'mongodb://localhost:27017/lineage_audit?retryWrites=false&serverSelectionTimeoutMS=3000&connectTimeoutMS=3000&socketTimeoutMS=10000'
$env:MONGODB_DATABASE = 'lineage_audit'
$env:MONGODB_COLLECTION = 'tapp_audit_events'

# API destino del producer; usa su URL real en tu entorno.
$env:AUDIT_API_URL = 'http://localhost:8181/api/v1/audit/security/log'

.\gradlew.bat build
java -jar build/libs/audit-query-monolith-1.0.0.jar
```

Comprueba la conexión con `GET /api/v1/audit/health` en `http://localhost:8080`. En Linux y macOS utiliza `./gradlew` y la sintaxis de variables de tu shell. El JAR requiere Java 25. `.env.example` documenta las variables que debes exportar antes de iniciar la aplicación.

Los valores locales están en `src/main/resources/application.yml`. Para MongoDB autenticado, establece `MONGODB_URI` en el entorno de ejecución y utiliza una cuenta con rol `read` sobre la base elegida para consultas. Las operaciones de edición requieren permisos de escritura. `MONGODB_DATABASE` debe indicar explícitamente la base correspondiente. Gestiona las credenciales fuera del repositorio e integra la autenticación corporativa en el backend o en el gateway para producción.

## Enviar Log Audit al producer

Importa `postman/LogAuditConsumer.postman_collection.json` y `postman/LogAuditConsumer-Local.postman_environment.json`, y selecciona **Audit Monolith - Local 8080**. La colección incluye el POST original con sus veinte detalles y los GET de consulta, detalle y estadísticas.

También puedes enviar el ejemplo desde PowerShell:

```powershell
curl.exe --request POST "http://localhost:8080/api/v1/audit/security/log" --header "x-api-version: apiversion" --header "x-channel-id: channel" --header "x-originating-appl-code: originating" --header "x-country-code: country" --header "Content-Type: application/json" --data-binary "@examples/audit-request.json"
```

Sustituye las cabeceras y los valores de muestra por los admitidos en tu API. Las IP del ejemplo original no son IPv4 válidas. `AUDIT_API_URL` configura el destino del backend; cambiar `base_url` de Postman solo cambia la aplicación que recibe la petición.

| Variable | Predeterminado |
| --- | --- |
| `AUDIT_API_URL` | `http://localhost:8181/api/v1/audit/security/log` |
| `AUDIT_API_CONNECT_TIMEOUT` | `3s` |
| `AUDIT_API_READ_TIMEOUT` | `10s` |

El cliente limita las respuestas a 256 KiB. Conserva los HTTP 2xx con respuesta válida y los rechazos 4xx del producer; transforma errores 5xx, redirecciones y respuestas incompatibles en 502, fallos de conexión en 503 y timeouts en 504. Los rechazos incluyen `upstream_status`, sin divulgar el cuerpo del error del proveedor. Los envíos se disparan mediante el POST de Log Audit.

## Docker Compose

Con Docker en ejecución:

```powershell
docker compose up --build -d
```

La API está disponible en `http://localhost:8080/api/v1/audit`. El entorno local utiliza su propia instancia de MongoDB y la base `lineage_audit_demo`, inicialmente vacía. MongoDB se expone en `localhost:27018`.

El contenedor de la aplicación ejecuta un solo JAR con un usuario sin privilegios. MongoDB es la dependencia de datos, no un segundo backend.

Dentro de Compose, el destino predeterminado del producer es `http://host.docker.internal:8181/api/v1/audit/security/log`. Puedes cambiarlo mediante `AUDIT_API_URL` antes de iniciar Compose. El producer existente debe estar disponible para enviar; Compose no lo simula ni lo despliega.

## API de envío y consulta

| Método y ruta | Resultado |
| --- | --- |
| `POST /api/v1/audit/security/log` | Envía el evento al producer mediante WebClient |
| `GET /api/v1/audit/health` | Ping real a MongoDB: 200 o 503 |
| `GET /api/v1/audit/events` | Página de eventos |
| `GET /api/v1/audit/events/{uid}` | Documento completo; 404 si no existe |
| `GET /api/v1/audit/events/{uid}/editable` | Devuelve `expectedRevision` y `document`, el texto Extended JSON de los campos editables. |
| `PUT /api/v1/audit/events/{uid}` | Reemplaza el documento y devuelve el evento actualizado. Devuelve 409 por revisión obsoleta o UID duplicado. |
| `PATCH /api/v1/audit/events/{uid}` | Actualización de campos individuales para clientes existentes. |
| `GET /api/v1/audit/summary` | Total, aplicaciones, alta prioridad y eventos de hoy |
| `GET /api/v1/audit/analytics` | Indicadores y series completas por día, aplicación, prioridad, acción y hora |
| `GET /api/v1/audit/catalogs` | Aplicaciones y prioridades presentes |

Para editar por API, lee primero el recurso `editable` y envía al PUT su `expectedRevision` y el texto `document` completo con tus cambios. El reemplazo guarda los campos que envías y elimina los que hayas quitado. `uid` es obligatorio y único. La API gestiona `_id` y `edit_revision`. Mantén la sintaxis Extended JSON de los campos BSON, por ejemplo `{"$date":"2026-12-03T10:00:00Z"}` para una fecha.

Ejemplo:

```text
/api/v1/audit/events?application=TAPP&priority=HIGH&q=TXN&page=0&size=10&sort=timestamp&direction=desc
```

`from` y `to` aceptan ISO 8601 con zona, por ejemplo `2026-11-13T00:00:00-05:00`; codifica `+` si utilizas offsets positivos. `to` es exclusivo. `page` empieza en 0, `size` admite 1–100 y `sort` admite `timestamp`, `account`, `application` o `priority`. Los valores de prioridad se preservan; «alta prioridad» cuenta `HIGH` y `CRITICAL`.

`analytics` acepta los mismos filtros `q`, `application`, `priority`, `from` y `to`, y agrega todos los documentos coincidentes, independientemente de la paginación. Las series temporales utilizan `AUDIT_TIMEZONE` (`America/Lima` por defecto). Los eventos sin una fecha BSON válida se cuentan como `undated`. Las categorías ausentes aparecen como «Sin dato».

Las entradas inválidas devuelven 400. Los fallos MongoDB devuelven 503 con un mensaje sin URI, credenciales ni detalles internos. Las consultas de datos tienen un límite de ejecución de cinco segundos. La URI de ejemplo limita también la selección de servidor y la conexión. La API construye los filtros de MongoDB a partir de los parámetros documentados.

Para colecciones grandes, un DBA puede aplicar manualmente `scripts/create-query-indexes.js`, ajustando la colección si corresponde. Si ya existe un índice equivalente, conserva el del consumer y omite esa instrucción. La búsqueda libre usa una expresión literal escapada; no es una búsqueda Atlas Search y puede requerir acotar el intervalo en colecciones extensas.

## Pruebas

```powershell
.\gradlew.bat test
```

Las pruebas de dominio verifican límites, ordenamiento permitido y fechas. La tarea `test` incluye las pruebas HTTP del POST con el productor simulado y `MongoTemplate` reemplazado por un mock de Mockito. Se puede ejecutar sin configurar MongoDB.

Para ejecutar la suite de persistencia con MongoDB real, configura la URI de pruebas y ejecuta su tarea.

```powershell
$env:MONGODB_TEST_URI = 'mongodb://localhost:27017/?serverSelectionTimeoutMS=3000'
.\gradlew.bat mongoIntegrationTest
```

La suite MongoDB crea una base temporal `audit_query_test_<UUID>`, carga documentos sintéticos y prueba filtros, fechas, orden, paginación, resumen, estadísticas, detalle dinámico, edición, catálogos y errores. Al terminar elimina su propia base. La conexión de prueba necesita permiso para crear y borrar esa base temporal. `check` incluye `mongoIntegrationTest` cuando `MONGODB_TEST_URI` está configurada. Gradle escribe los reportes en `build/reports/tests/test/` y `build/reports/tests/mongoIntegrationTest/`.

Las pruebas de integración del POST usan un productor HTTP simulado en un puerto aleatorio. Comprueban JSON completo, veinte detalles, cabeceras, fechas, validación, estados HTTP, fallos de conexión y timeouts. Las nueve pruebas de arquitectura comprueban las dependencias del backend completo.

`build` ejecuta también Checkstyle y PMD. `pmdMain` revisa todo el código Java de producción y `pmdTest` revisa todas las pruebas Java. La cobertura unitaria y las pruebas de arquitectura abarcan todo el backend. Los reportes de análisis están en `build/reports/checkstyle/` y `build/reports/pmd/`.

### Cobertura de pruebas unitarias

Desde la raíz del repositorio:

```powershell
.\gradlew.bat unitTestCoverageVerification
```

La verificación de cobertura con JaCoCo **0.8.16** mide la tarea `unitTest`. Las suites `*IntegrationTest` y `*ArchitectureTest` quedan fuera de esa medición. Las 175 pruebas unitarias usan dobles en memoria y se ejecutan sin MongoDB ni un producer HTTP real.

| Métrica del backend | Cubierto | Cobertura |
| --- | --- | --- |
| Líneas | 691 de 691 | **100%** |
| Ramas | 230 de 230 | **100%** |
| Métodos medidos | 158 de 158 | **100%** |
| Clases medidas | 43 de 43 | **100%** |

La medición incluye todas las clases de producción, las configuraciones, el punto de entrada y los mappers generados por MapStruct.

`unitTestCoverageVerification` exige al menos **99% de líneas y 99% de ramas** y forma parte de `check` y `build`: una regresión por debajo de cualquiera de esos límites falla la compilación. No utiliza los archivos de cobertura de la tarea `test`, que también ejecuta integración.

Reportes generados:

- HTML: `build/reports/jacoco/unitTest/html/index.html`.
- XML: `build/reports/jacoco/unitTest/unitTestCoverage.xml`.
- CSV: `build/reports/jacoco/unitTest/unitTestCoverage.csv`.

La tarea `test` genera además `build/reports/jacoco/test/jacocoTestReport.xml`. En Compass, Gradle copia el XML a `/mnt/writeable/jacocoTestReport.xml` cuando está montado `/mnt/writeable`. Para validar esa exportación localmente, pasa `-PcompassReportDir=<directorio>` al ejecutar `test`.

La suite completa contiene 389 casos: 175 unitarios, 205 de integración y nueve de arquitectura. Se retiraron las pruebas de los adaptadores y arranques duplicados al consolidar los proyectos. `build` ejecuta esa suite y además la tarea unitaria separada para verificar su cobertura.

### Verificación de la versión base

- `build` completo con compilación y empaquetado del JAR correctos.
- Consulta: 8 pruebas de validación de búsqueda y 17 HTTP contra MongoDB 8.0 real, además de las unitarias de servicio, adaptador MongoDB, controladores y errores. Se utiliza una instancia de prueba en el puerto 27028, separada del MongoDB existente en 27017.
- Envío: 188 pruebas HTTP de integración del POST y nueve de arquitectura sobre el proyecto unificado. La suite completa pasó sus 389 casos sin fallos ni omisiones; Checkstyle y PMD también pasaron en su alcance documentado.
- Cobertura unitaria: 175 casos, 100% de líneas y ramas y umbral obligatorio de 99% en ambas métricas, sin incorporar los resultados de integración.
- JAR empaquetado con conexión MongoDB, estadísticas, detalle y comprobación de un POST a un producer simulado. La prueba verificó el HTTP 202, los veinte detalles y las cuatro cabeceras.
- Indisponibilidad: al detener la instancia de prueba, `/health` y `/events` devolvieron 503 con un error controlado.
- `docker compose config --quiet` correcto. El arranque y la construcción de las imágenes no se ejecutaron porque el daemon Docker local estaba detenido.

## Estructura

```text
build.gradle                       Único proyecto Gradle
settings.gradle                    Solo declara el proyecto raíz
config/                            Reglas de Checkstyle y PMD
gradle/                            Wrapper, análisis estático y cobertura unitaria
examples/                          JSON original y cliente HTTP del POST
postman/                           Envío, consulta, detalle y estadísticas
src/main/java/.../domain/           Modelos de consulta y envío
src/main/java/.../application/      Puertos, casos de uso y servicios
src/main/java/.../adapter/common/   Contratos compartidos de los adaptadores
src/main/java/.../adapter/in/       Consulta y envío HTTP, DTOs, mappers y errores
src/main/java/.../adapter/out/      MongoDB y cliente HTTP del producer
src/main/java/.../bootstrap/        Configuración de consulta, envío y reloj
src/test/java/                     Pruebas unitarias, integración y arquitectura
```

### Clases del backend

Paquete `pe.com.scotiabank.tapp.audit`, en `src/main/java/pe/com/scotiabank/tapp/audit/`:

```text
AuditApplication.java
adapter/
  common/
    error/ApiError.java
    http/AuditHttpHeaderConstants.java
    mapper/StrictMapperConfig.java
  in/web/
    AuditQueryController.java
    AuditSubmissionController.java
    dto/
      AuditLogRequest.java
      AuditLogResponse.java
    error/
      QueryExceptionHandler.java
      ApiExceptionHandler.java
    mapper/AuditWebMapper.java
  out/http/
    AuditApiClient.java
    config/
      AuditApiProperties.java
      AuditClientConfiguration.java
    dto/
      AuditApiRequest.java
      AuditApiResponse.java
    mapper/AuditApiMapper.java
  out/mongo/MongoAuditQueryAdapter.java
application/
  exception/AuditDeliveryException.java
  model/AuditSubmission.java
  port/in/
    AuditQueryUseCase.java
    SubmitAuditUseCase.java
  port/out/
    AuditQueryPort.java
    SendAuditPort.java
  service/
    AuditQueryService.java
    SubmitAuditService.java
bootstrap/
  ApplicationConfiguration.java
  QueryConfiguration.java
domain/
  AuditAnalytics.java
  AuditCatalogs.java
  AuditEvent.java
  AuditPage.java
  AuditSearch.java
  AuditSummary.java
  model/
    AuditContext.java
    AuditEvent.java
    AuditPayloadCopyUtils.java
    AuditResult.java
```

El código Java de producción está en `src/main` y las pruebas están en `src/test`. `AuditSubmissionController` importa directamente `pe.com.scotiabank.tapp.audit.adapter.common.http.AuditHttpHeaderConstants`, disponible en el árbol de producción.

El controlador de consulta depende de `AuditQueryUseCase`, cuyo servicio utiliza `AuditQueryPort`, implementado por el adaptador MongoDB. El controlador de envío depende de `SubmitAuditUseCase`, cuyo servicio utiliza `SendAuditPort`, implementado por `AuditApiClient`. Estas capas son paquetes dentro del mismo proyecto.

`AuditWebMapperImpl` y `AuditApiMapperImpl` los genera MapStruct en `build/generated/sources/annotationProcessor/java/main/` al ejecutar `compileJava`. Se incluyen junto a las demás clases en `BOOT-INF/classes/` del JAR.

En IntelliJ, abre la carpeta que contiene este `settings.gradle`, selecciona JDK 25 como Gradle JVM y recarga el proyecto Gradle. Ejecuta `AuditApplication` para iniciar la API. Para generar los mappers:

```powershell
.\gradlew.bat compileJava
```

## Referencias

- [MongoDB con Spring Boot 4.0](https://docs.spring.io/spring-boot/4.0/reference/data/nosql.html#data.nosql.mongodb).
- [Spring WebFlux](https://docs.spring.io/spring-framework/reference/web/webflux.html).
- [Adaptar llamadas bloqueantes con Reactor](https://projectreactor.io/docs/core/release/reference/faq.html#faq.wrap-blocking).
- Contrato de referencia en la POC original, externa a este repositorio: `bjf7-lineage-consumer/src/test/resources/mongo/expected-tapp-document.json`.
