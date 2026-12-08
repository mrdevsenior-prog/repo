# Frontend de Log Audit TAPP

Interfaz de auditoría con React, TypeScript y Vite. Incluye el dashboard, la consulta de eventos, la exportación a JSON y Excel y la edición de documentos y sus listas.

## Desarrollo local

Inicia el backend de este repositorio en el puerto `8080` con la conexión a MongoDB configurada. Desde `frontend`, usa Node.js 22.12 o posterior dentro de la rama 22, o Node.js 24 o posterior.

```sh
npm ci
npm start
```

Abre `http://127.0.0.1:4200`. El proxy de Vite envía `/api` a `http://127.0.0.1:8080`.

## Compilación de producción

```sh
npm run build
```

El resultado está en `dist/audit-query/browser`. Para servirlo, configura el servidor web para publicar esos archivos y reenviar `/api` al backend de Spring Boot bajo el mismo origen.
