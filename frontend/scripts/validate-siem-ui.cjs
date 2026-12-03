/* Validación visual de la compilación real de Angular. Las respuestas de red son
 * fixtures de prueba, independientes del SIEM desplegado y de los datos de negocio.
 * Backend + PostgreSQL se verifican en SiemIntegrationTest.
 * Ejecutar tras npm run build. Requiere playwright o SIEM_PLAYWRIGHT_PATH.
 */
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { chromium } = require(process.env.SIEM_PLAYWRIGHT_PATH || 'playwright');
const root = path.resolve(__dirname, '../dist/RevisionVehicular/browser');
const output = path.resolve(__dirname, '../tmp/siem-validation');
fs.mkdirSync(output, { recursive: true });
const mime = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' };
const server = http.createServer((req, res) => {
  const relative = decodeURIComponent(new URL(req.url, 'http://localhost').pathname).replace(/^\/+/, '');
  let file = path.resolve(root, relative);
  if (!file.startsWith(root + path.sep) && file !== root) { res.writeHead(403); res.end(); return; }
  if (!fs.existsSync(file) || fs.statSync(file).isDirectory()) file = path.join(root, 'index.html');
  res.writeHead(200, { 'Content-Type': mime[path.extname(file)] || 'application/octet-stream' });
  fs.createReadStream(file).pipe(res);
});

(async () => {
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  const origin = `http://127.0.0.1:${server.address().port}`;
  const browser = await chromium.launch({ headless: true });
  const errors = [];
  const alerta = { id: 1, regla: 'R7', entidad: 'usuario:admin_rtv', titulo: 'Acceso administrativo tras fallos repetidos', severidad: 'CRITICA', estado: 'ABIERTA',
    primeraFecha: '2026-12-02T17:00:00Z', ultimaFecha: '2026-12-02T17:05:00Z', nota: '', analista: '', version: 0, evidencias: 6 };
  const eventos = Array.from({ length: 5 }, (_, i) => ({ id: i+1, fecha: `2026-12-02T17:0${i}:00Z`, fuente: 'AUTENTICACION',
    tipo: 'LOGIN_FALLIDO', severidad: i === 4 ? 'ALTA' : 'BAJA', usuario: 'admin_rtv', ip: '192.0.2.10', metodo: 'POST', ruta: '/auth/login', estadoHttp: 401, detalle: 'Credenciales inválidas', privilegiado: false }));
  eventos.push({ ...eventos[0], id: 6, fecha: '2026-12-02T17:05:00Z', tipo: 'LOGIN_EXITOSO', severidad: 'CRITICA', estadoHttp: 200, detalle: 'Inicio de sesión correcto', privilegiado: true });
  const reglas = [{ id: 'R7', nombre: alerta.titulo, severidad: 'CRITICA', descripcion: 'Login exitoso de administrador después de 5 fallos de la misma cuenta e IP en 10 minutos.' }];
  let saved = false;
  async function preparar(admin, width) {
    const context = await browser.newContext({ viewport: { width, height: 1080 } });
    await context.addInitScript(isAdmin => {
      localStorage.setItem('token', 'solo-fixture-ui'); localStorage.setItem('usuario', 'usuario_prueba');
      localStorage.setItem('nombre', 'Validación SIEM'); localStorage.setItem('usuarioId', '1');
      localStorage.setItem('rol', isAdmin ? 'Administrador' : 'Inspector'); localStorage.setItem('administradorSiem', String(isAdmin));
    }, admin);
    await context.route('http://localhost:8080/**', async route => {
      const url = new URL(route.request().url()); const p = url.pathname; let data = [];
      if (p.startsWith('/api/siem/') && !admin) { await route.fulfill({ status: 403, json: { error: 'Forbidden' } }); return; }
      if (p.endsWith('/acceso')) data = { administrador: admin };
      else if (p.endsWith('/check-session')) data = { administradorSiem: admin };
      else if (p.endsWith('/resumen')) data = { datos: { eventos: 6, fallosLogin: 5, accesosDenegados: 0,
        alertasAbiertas: alerta.estado === 'ABIERTA' ? 1 : 0, incidentes: alerta.estado === 'INCIDENTE' ? 1 : 0,
        alertasCriticas: alerta.estado === 'DESCARTADA' ? 0 : 1,
        actualizado: '2026-12-02T17:05:00Z', alcance: 'Autenticación y API de RTV. No incluye firewall, correo ni equipos externos.' }, capturaSaludable: true };
      else if (p.endsWith('/eventos')) {
        const contenido = eventos.filter(e => !url.searchParams.get('severidad') || e.severidad === url.searchParams.get('severidad'));
        data = { contenido, total: contenido.length, pagina: 0, tamano: 50 };
      }
      else if (p.endsWith('/alertas')) data = { contenido: [alerta], total: 1, pagina: 0, tamano: 50 };
      else if (p.endsWith('/reglas')) data = reglas;
      else if (p.endsWith('/evidencias')) data = eventos;
      else if (p === '/api/siem/alertas/1' && route.request().method() === 'PATCH') {
        const body = route.request().postDataJSON(); assert.equal(body.version, 0); assert.ok(body.nota.trim());
        Object.assign(alerta, body, { version: 1, analista: 'usuario_prueba' }); saved = true;
        await route.fulfill({ status: 204 }); return;
      } else if (p.endsWith('/estado-bd')) data = { requiereRestauracion: false };
      else if (p.includes('sin-leer')) data = { totalSinLeer: 0, porUsuario: [] };
      await route.fulfill({ status: 200, json: data });
    });
    const page = await context.newPage(); page.on('pageerror', err => errors.push(err.message));
    await page.goto(`${origin}/inicio/administracion/siem`);
    return { context, page };
  }
  try {
    const desktop = await preparar(true, 1600); const page = desktop.page;
    await page.getByRole('heading', { name: 'Centro de monitoreo SIEM' }).waitFor();
    await page.getByRole('button', { name: /CRÍTICA ABIERTA R7/ }).click();
    await page.getByText('#6 · LOGIN_EXITOSO', { exact: true }).waitFor();
    assert.equal(await page.locator('.scope').count(), 0);
    assert.equal(await page.locator('.critical-kpi strong').innerText(), '1');
    await page.locator('select[name="severidad"]').selectOption('CRITICA');
    await page.getByRole('button', { name: 'Filtrar', exact: true }).click();
    await page.locator('.events-panel .badge.critical').waitFor();
    await page.locator('select[name="severidadAlertas"]').selectOption('CRITICA');
    await page.getByRole('button', { name: /CRÍTICA ABIERTA R7/ }).waitFor();
    await page.screenshot({ path: path.join(output, 'siem-desktop.png'), fullPage: true });
    await page.locator('select[name="estadoTriaje"]').selectOption('INCIDENTE');
    await page.getByLabel('Nota de análisis obligatoria').fill('Prueba de clasificación desde navegador.');
    await page.getByRole('button', { name: 'Guardar clasificación' }).click();
    await page.getByRole('status').filter({ hasText: 'Clasificación guardada' }).waitFor(); assert.ok(saved);
    await page.getByRole('button', { name: 'Reglas de correlación' }).click();
    await page.getByText('Reglas activas en el servidor.', { exact: false }).waitFor();
    await desktop.context.close();
    const mobile = await preparar(true, 390);
    await mobile.page.getByRole('heading', { name: 'Centro de monitoreo SIEM' }).waitFor();
    await mobile.page.getByText('Eventos normalizados', { exact: true }).waitFor();
    assert.ok(await mobile.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
    await mobile.page.screenshot({ path: path.join(output, 'siem-mobile.png'), fullPage: true });
    await mobile.context.close();
    const operador = await preparar(false, 1440);
    await operador.page.waitForURL('**/inicio/dashboard');
    assert.equal(await operador.page.getByRole('link', { name: 'SIEM · Seguridad' }).count(), 0);
    await operador.context.close(); assert.deepEqual(errors, []);
    const result = { resultado: 'OK', comprobaciones: ['Renderizado escritorio', 'Evidencias', 'Triaje por formulario', 'Reglas', 'Diseño móvil sin desbordamiento', 'Redirección de operador y menú oculto', 'Sin errores JavaScript', 'Críticas, contador y filtros', 'Franja informativa eliminada'],
      alcance: 'Compilación Angular real con respuestas HTTP de prueba; backend verificado por separado con PostgreSQL.' };
    fs.writeFileSync(path.join(output, 'resultado.json'), JSON.stringify(result, null, 2));
    console.log(JSON.stringify(result));
  } finally { await browser.close(); await new Promise(resolve => server.close(resolve)); }
})().catch(err => { console.error(err); process.exitCode = 1; server.close(); });
