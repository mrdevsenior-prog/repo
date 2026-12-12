# Frontend de Log Audit TAPP

Dashboard para consultar y editar los eventos de auditoría de Log Audit TAPP. El frontend está hecho con React, TypeScript y Vite. Consume la API de Spring Boot de este repositorio, que consulta y actualiza los documentos en MongoDB.

## Estado actual

La ruta `/` abre el **Dashboard**. En una primera visita sin filtros, la vista muestra los últimos siete días. El resumen presenta el total de eventos, las aplicaciones, los eventos de alta prioridad y los de hoy. Los gráficos muestran la distribución por día, prioridad, aplicación, acción y hora. Seleccionar un día, una prioridad o una aplicación aplica el filtro a la consulta.

La vista **Eventos de auditoría**, disponible en `/?view=events`, permite buscar, filtrar, ordenar y paginar en el servidor. Los filtros aplicados se guardan en la URL. La tabla exporta la página visible a JSON o Excel. El dashboard exporta las estadísticas del conjunto filtrado y el detalle permite exportar el documento individual.

Desde **Ver detalle → Editar evento**, la pestaña **Datos** permite modificar los campos del evento. **Listas** muestra un array a la vez y permite editar sus celdas, agregar filas y eliminarlas. Los cambios se envían al pulsar **Guardar cambios**. **JSON avanzado** permite editar tipos BSON o estructuras que requieren Extended JSON.

El tema claro u oscuro se guarda en `localStorage` con la clave `log-audit-theme`. Los controles de fecha usan la hora de Lima y los gráficos muestran la zona horaria que informa el backend.

## Requisitos

- Node.js 22.12 o posterior dentro de la rama 22, o Node.js 24 o posterior, y npm.
- El backend de Spring Boot iniciado en `127.0.0.1:8080` con acceso a MongoDB. Para ejecutar el backend desde el código fuente, usa JDK 25.
- Permisos de escritura en la base configurada en el backend si vas a guardar cambios.

El archivo `package-lock.json` fija React **19.3.1**, TypeScript **6.0.3**, Vite **8.3.5** y `write-excel-file` **4.1.1**.

## Inicio local

Inicia primero el backend con la configuración de MongoDB descrita en su README. [Configuración del backend](../README.md)

```sh
cd frontend
npm ci
npm run dev
```

Abre [Log Audit TAPP en local](http://127.0.0.1:4200/). Vite reenvía `/api` a `http://127.0.0.1:8080`. El estado de conexión se consulta mediante el endpoint `health` del backend.

Si el backend usa otro host o puerto, define `AUDIT_BACKEND_URL` al iniciar Vite. La URL se usa en el servidor local y el navegador continúa llamando a `/api/v1/audit`.

## Comandos

| Comando | Descripción |
| --- | --- |
| `npm ci` | Instala las dependencias del archivo de bloqueo. |
| `npm run dev` | Inicia Vite para desarrollo. |
| `npm start` | Ejecuta el mismo servidor que `npm run dev`. |
| `npm run typecheck` | Verifica TypeScript sin generar archivos. |
| `npm run build` | Verifica TypeScript y genera el frontend en `dist/audit-query/browser/`. |
| `npm run preview` | Sirve localmente el resultado de `npm run build`. |
| `npm run serve` | Ejecuta el servidor de producción con el build y el backend indicado en `AUDIT_BACKEND_URL`. |

## Estructura

```text
frontend/
├── index.html                       # Página de entrada de Vite
├── public/brand/                    # Recursos visuales de marca
├── src/
│   ├── main.tsx                     # Montaje de React
│   ├── core/
│   │   ├── browser/                 # Descargas de archivos
│   │   ├── http/                    # Transporte JSON y errores HTTP
│   │   ├── styles/                  # Estilos y variables compartidos
│   │   ├── theme/                   # Preferencia de tema
│   │   └── ui/                      # Iconos compartidos
│   └── features/audit/
│       ├── api/                     # Llamadas a la API de auditoría
│       ├── model/                   # Tipos, filtros y fechas de consulta
│       ├── lib/                     # Exportación de datos a Excel
│       └── ui/
│           ├── AuditPage.tsx         # Navegación y estado de la consulta
│           ├── dashboard/            # Indicadores y gráficos
│           └── events/               # Tabla, detalle y editor de listas
├── vite.config.ts                   # Servidor local, proxy y salida del build
├── server.mjs                       # Servidor estático y proxy en producción
├── Dockerfile                       # Imagen de Node.js con registry configurable
├── Dockerfile.corporate             # Imágenes del entorno corporativo
├── pipeline.jenkins                 # Build, análisis e imagen corporativa
├── build.yaml                       # Estrategias de análisis de código
├── k8s.yaml                         # Valores del template corporativo
└── deploy/kubernetes.yaml           # Manifiesto Kubernetes independiente
```

## API de Log Audit

El cliente usa rutas relativas al origen de la página, bajo `/api/v1/audit`.

| Método y ruta | Uso en el frontend |
| --- | --- |
| `GET /health` | Estado de conexión a MongoDB. |
| `GET /catalogs` | Opciones de aplicación y prioridad para los filtros. |
| `GET /events` | Consulta paginada y ordenada de eventos. |
| `GET /summary` | Totales en la vista de eventos. |
| `GET /analytics` | Resumen y series del dashboard para el conjunto filtrado. |
| `GET /events/{uid}` | Detalle del documento. |
| `GET /events/{uid}/editable` | Documento Extended JSON y revisión para editar. |
| `PUT /events/{uid}` | Guarda el documento modificado con su `expectedRevision`. |

El formulario parte del documento editable y conserva los campos que no se modifican. Si el backend detecta que otra edición cambió el documento, devuelve `409`. La interfaz conserva el borrador y ofrece recargar la versión más reciente.

## Convenciones

- Mantén los tipos y el cliente de auditoría en `src/features/audit/model/` y `src/features/audit/api/`.
- Reutiliza `src/core/` para transporte HTTP, tema, iconos y estilos compartidos. Importa desde la raíz de `src` mediante `@/` cuando cruces módulos.
- Conserva los tipos BSON y la revisión al modificar el formulario o las listas del documento.
- Verifica los cambios con `npm run build` y comprueba en el navegador los filtros, las exportaciones y el guardado con un MongoDB de prueba.

## Despliegue

`server.mjs` sirve `dist/audit-query/browser/`, reenvía `/api/v1/audit` al backend y expone `/health` para las sondas del frontend. `GET /api/v1/audit/health` sigue comprobando la conexión a MongoDB a través de Spring Boot. El proceso del frontend requiere `AUDIT_BACKEND_URL` con el origen HTTP o HTTPS del backend, sin ruta.

### Ejecutar el build con Node.js

En PowerShell, desde `frontend` y con Spring Boot en `8080`:

```powershell
npm run build
$env:AUDIT_BACKEND_URL = 'http://127.0.0.1:8080'
$env:PORT = '4200'
npm run serve
```

### Contenedor local

Desde `frontend`, para probar con Docker Desktop y el backend en el equipo anfitrión:

```sh
docker build --build-arg NODE_IMAGE=node:24-bookworm-slim \
  --build-arg NPM_REGISTRY=https://registry.npmjs.org/ \
  -t log-audit-frontend:local .
docker run --rm -p 4200:8080 -e AUDIT_BACKEND_URL=http://host.docker.internal:8080 log-audit-frontend:local
```

La imagen ejecuta Node como usuario sin privilegios en el puerto `8080`. Para Kubernetes independiente, ajusta la imagen del Deployment y la URL del Service de Spring Boot en el ConfigMap antes de aplicar [`deploy/kubernetes.yaml`](deploy/kubernetes.yaml).

### Entorno corporativo

`Dockerfile` usa las imágenes de Node 24 y las dependencias npm de Artifactory para Compass con Kaniko. Por defecto, la imagen apunta al backend de IST. Puedes cambiar `NODE_IMAGE`, `NPM_REGISTRY` y `AUDIT_BACKEND_URL` con argumentos de build. El Deployment puede sobrescribir la URL del backend en tiempo de ejecución.

`Dockerfile.corporate` recibe las referencias de las imágenes corporativas de Node 24 y distroless. BuildKit monta `.npmrc` y la CA corporativa durante `npm ci` y los mantiene fuera del contenido de la imagen final. [Secretos de BuildKit](https://docs.docker.com/build/building/secrets/)

```sh
docker buildx build --load -f Dockerfile.corporate \
  --build-arg CORPORATE_BUILDER_IMAGE \
  --build-arg CORPORATE_RUNTIME_IMAGE \
  --secret id=npmrc,src=/ruta/.npmrc \
  --secret id=corp_ca,src=/ruta/ca-corporativa.pem \
  -t log-audit-frontend:corporate .
```

En Jenkins, usa `frontend/pipeline.jenkins` como ruta del script. El pipeline compila con NodeJS 24 y usa `codeQuality` de `pipeline-utils` con las estrategias de `build.yaml`.

Si el agente necesita configuración de Artifactory y confianza en la CA corporativa, indica los IDs `ArtifactoryNpmrcId` y `CorporateCaId` como credenciales de tipo archivo. Jenkins las usa al instalar las dependencias y BuildKit las monta al construir la imagen. Para construir la imagen en el agente, activa `BuildImage`, configura `ImageRepository` y completa las dos variables de imagen base del ejemplo anterior.

Configura `ARTIFACTORY_CONTEXT_URL`, `ARTIFACTORY_PROJECT_REPO_KEY`, `ARTIFACTORY_NPM_REPO`, `SONAR_HOST_URL`, `SNYK_SCA_ORG_ID` y `EPM` en el entorno del job según los datos del proyecto. Jenkins aplica los valores a `package.json`, `build.yaml` y `k8s.yaml` en su workspace antes del análisis.

`k8s.yaml` contiene los valores del template corporativo, incluidos el puerto `8080`, la sonda `/health`, el ingress en `/` y el escalado entre dos y cuatro réplicas. El manifiesto independiente está en `deploy/kubernetes.yaml`.

Para cerrar la publicación y el despliegue automáticos, confirma el repositorio de imágenes, cómo se entrega el tag al paso de Anthos, el namespace y hostname de cada ambiente y de dónde toma `AUDIT_BACKEND_URL` el Deployment. La imagen se valida en un agente con acceso a ambos registries corporativos y a Artifactory.
