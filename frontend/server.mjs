import { createReadStream } from 'node:fs';
import { realpath, stat } from 'node:fs/promises';
import { createServer, request as httpRequest } from 'node:http';
import { request as httpsRequest } from 'node:https';
import { extname, isAbsolute, relative, resolve, sep } from 'node:path';
import { pipeline } from 'node:stream';
import { fileURLToPath } from 'node:url';

const apiPath = '/api/v1/audit';
const host = process.env.HOST || '127.0.0.1';
const port = Number(process.env.PORT ?? 8080);
const proxyTimeoutMs = 15_000;
const staticDirectory = new URL('./dist/audit-query/browser/', import.meta.url);

const mediaTypes = new Map([
  ['.html', 'text/html; charset=utf-8'],
  ['.css', 'text/css; charset=utf-8'],
  ['.js', 'text/javascript; charset=utf-8'],
  ['.svg', 'image/svg+xml'],
  ['.png', 'image/png'],
  ['.jpg', 'image/jpeg'],
  ['.webp', 'image/webp'],
  ['.ico', 'image/x-icon'],
  ['.json', 'application/json; charset=utf-8'],
  ['.woff2', 'font/woff2'],
]);

const hopByHop = new Set([
  'connection', 'keep-alive', 'proxy-connection', 'proxy-authenticate', 'proxy-authorization',
  'te', 'trailer', 'transfer-encoding', 'upgrade',
]);

if (!Number.isInteger(port) || port < 1 || port > 65535) {
  throw new Error('PORT debe ser un puerto entre 1 y 65535.');
}

const backend = parseBackend(process.env.AUDIT_BACKEND_URL);
let staticRoot;
try {
  staticRoot = await realpath(fileURLToPath(staticDirectory));
  if (!(await stat(resolve(staticRoot, 'index.html'))).isFile()) throw new Error();
} catch {
  throw new Error('Ejecuta npm run build antes de iniciar el servidor.');
}

function parseBackend(value) {
  let url;
  try {
    url = new URL(value);
  } catch {
    throw new Error('AUDIT_BACKEND_URL debe contener el origen HTTP o HTTPS del backend.');
  }
  if (!['http:', 'https:'].includes(url.protocol) || url.href !== `${url.origin}/`) {
    throw new Error('AUDIT_BACKEND_URL debe ser un origen HTTP o HTTPS sin credenciales, ruta, consulta ni fragmento.');
  }
  return url;
}

function json(response, status, body, extraHeaders = {}) {
  response.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
    ...extraHeaders,
  });
  response.end(JSON.stringify(body));
}

function proxyHeaders(headers) {
  const connectionTokens = new Set((headers.connection ?? '').toLowerCase().split(',').map(token => token.trim()));
  return Object.fromEntries(Object.entries(headers).filter(([name]) =>
    !hopByHop.has(name) && !connectionTokens.has(name) && name !== 'host' &&
    name !== 'forwarded' && !name.startsWith('x-forwarded-'),
  ));
}

function proxyAudit(request, response, url) {
  const send = backend.protocol === 'https:' ? httpsRequest : httpRequest;
  const upstream = send(backend, {
    method: request.method,
    path: `${url.pathname}${url.search}`,
    headers: proxyHeaders(request.headers),
  }, upstreamResponse => {
    const status = upstreamResponse.statusCode;
    if ([301, 302, 303, 307, 308].includes(status)) {
      fail(502, 'El backend devolvió una redirección inesperada.');
      upstreamResponse.destroy();
      return;
    }
    const headers = proxyHeaders(upstreamResponse.headers);
    headers['cache-control'] = 'no-store';
    headers['x-content-type-options'] = 'nosniff';
    delete headers['surrogate-control'];
    delete headers['cdn-cache-control'];
    response.writeHead(status, headers);
    pipeline(upstreamResponse, response, () => {});
  });

  function fail(status, message) {
    if (response.destroyed || response.writableEnded) return;
    if (response.headersSent) response.destroy();
    else json(response, status, { message });
  }

  const deadline = setTimeout(() => {
    upstream.destroy();
    fail(504, 'El backend no respondió a tiempo.');
  }, proxyTimeoutMs);
  deadline.unref();

  upstream.on('error', () => fail(502, 'No se pudo conectar con el backend.'));
  request.on('error', error => upstream.destroy(error));
  response.once('close', () => {
    clearTimeout(deadline);
    if (!response.writableFinished) upstream.destroy();
  });
  request.pipe(upstream);
}

function insideStaticRoot(path) {
  const local = relative(staticRoot, path);
  return local !== '..' && !local.startsWith(`..${sep}`) && !isAbsolute(local);
}

async function serveStatic(request, response, pathname) {
  const path = resolve(staticRoot, pathname === '/' ? 'index.html' : `.${pathname}`);
  if (!insideStaticRoot(path)) return json(response, 404, { message: 'Recurso no encontrado.' });

  let resolved;
  let info;
  try {
    resolved = await realpath(path);
    if (!insideStaticRoot(resolved)) return json(response, 404, { message: 'Recurso no encontrado.' });
    info = await stat(resolved);
    if (!info.isFile()) return json(response, 404, { message: 'Recurso no encontrado.' });
  } catch (error) {
    if (error.code === 'ENOENT' || error.code === 'ENOTDIR') {
      return json(response, 404, { message: 'Recurso no encontrado.' });
    }
    throw error;
  }

  const extension = extname(resolved).toLowerCase();
  const hashedAsset = /^\/assets\/.+-[\w-]{8,}\.[\w.]+$/.test(pathname);
  response.writeHead(200, {
    'Content-Type': mediaTypes.get(extension) ?? 'application/octet-stream',
    'Content-Length': info.size,
    'Cache-Control': hashedAsset ? 'public, max-age=31536000, immutable' : 'no-cache',
  });
  if (request.method === 'HEAD') response.end();
  else pipeline(createReadStream(resolved), response, () => {});
}

const server = createServer({ headersTimeout: 15_000, requestTimeout: 30_000 }, async (request, response) => {
  response.setHeader('X-Content-Type-Options', 'nosniff');

  let url;
  let pathname;
  try {
    if (!request.url?.startsWith('/') || request.url.startsWith('//') || request.url.includes('\\')) throw new Error();
    url = new URL(request.url, 'http://frontend.invalid');
    pathname = decodeURIComponent(url.pathname);
    if (/[\\\u0000-\u001f\u007f]/.test(pathname) || pathname.split('/').some(part => part === '.' || part === '..')) {
      throw new Error();
    }
  } catch {
    return json(response, 400, { message: 'Ruta inválida.' });
  }

  if (url.pathname === apiPath || url.pathname.startsWith(`${apiPath}/`)) {
    return proxyAudit(request, response, url);
  }
  if (request.method !== 'GET' && request.method !== 'HEAD') {
    return json(response, 405, { message: 'Método no permitido.' }, { Allow: 'GET, HEAD' });
  }
  if (pathname === '/health') return json(response, 200, { status: 'ok' });

  try {
    await serveStatic(request, response, pathname);
  } catch {
    if (response.headersSent) response.destroy();
    else json(response, 500, { message: 'No se pudo servir el recurso.' });
  }
});

server.listen(port, host, () => console.log(`Frontend en http://${host}:${port}`));
process.once('SIGTERM', () => server.close());
process.once('SIGINT', () => server.close());
