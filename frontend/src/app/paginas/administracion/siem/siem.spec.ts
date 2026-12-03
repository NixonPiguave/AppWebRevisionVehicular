import { TestBed, ComponentFixture } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { SiemComponent } from './siem';
import { SiemAlerta } from '../../../models/siem/siem.model';

const alerta: SiemAlerta = {
  id: 1,
  regla: 'R1',
  entidad: 'usuario:operador',
  titulo: 'Fallos repetidos por cuenta',
  severidad: 'ALTA',
  estado: 'ABIERTA',
  primeraFecha: '2026-12-02T17:00:00Z',
  ultimaFecha: '2026-12-02T17:01:00Z',
  nota: '',
  analista: '',
  version: 0,
  evidencias: 5,
};

describe('Tablero SIEM', () => {
  let fixture: ComponentFixture<SiemComponent>;
  let component: SiemComponent;
  let http: HttpTestingController;
  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [SiemComponent],
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(SiemComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
  });
  afterEach(() => {
    fixture.destroy();
    http.verify();
    vi.useRealTimers();
  });
  function responder(critica = false) {
    http
      .expectOne((r) => r.url.endsWith('/resumen'))
      .flush({
        datos: {
          eventos: 5,
          fallosLogin: 5,
          accesosDenegados: 0,
          alertasAbiertas: 1,
          incidentes: 0,
          alertasCriticas: critica ? 1 : 0,
          actualizado: '2026-12-02T17:01:00Z',
          alcance: 'Autenticación y API de RTV.',
        },
        capturaSaludable: true,
      });
    http
      .expectOne((r) => r.url.endsWith('/eventos'))
      .flush({ contenido: [], total: 0, pagina: 0, tamano: 50 });
    http
      .expectOne((r) => r.url.endsWith('/alertas'))
      .flush({
        contenido: [{ ...alerta, severidad: critica ? 'CRITICA' : 'ALTA' }],
        total: 1,
        pagina: 0,
        tamano: 50,
      });
    http
      .expectOne((r) => r.url.endsWith('/reglas'))
      .flush([
        {
          id: 'R1',
          nombre: alerta.titulo,
          severidad: 'ALTA',
          descripcion: '5 fallos en 5 minutos',
        },
      ]);
    fixture.detectChanges();
  }
  it('muestra indicadores y alertas del backend, y cancela el sondeo al salir', () => {
    responder();
    expect(fixture.nativeElement.textContent).toContain('Fallos repetidos por cuenta');
    expect(component.resumen?.eventos).toBe(5);
    fixture.destroy();
    vi.advanceTimersByTime(10000);
    http.expectNone((r) => r.url.endsWith('/resumen'));
  });
  it('se recupera en el siguiente sondeo tras un fallo de red', () => {
    const requests = http.match((r) => r.url.includes('/api/siem/'));
    requests
      .find((r) => r.request.url.endsWith('/resumen'))!
      .flush({}, { status: 500, statusText: 'Error' });
    expect(component.error).toContain('No se pudo actualizar');
    vi.advanceTimersByTime(10000);
    responder();
    expect(component.error).toBe('');
    expect(component.alertas.total).toBe(1);
  });
  it('carga evidencias y envía clasificación con nota y versión', () => {
    responder();
    component.seleccionar(component.alertas.contenido[0]);
    http.expectOne('http://localhost:8080/api/siem/alertas/1/evidencias').flush([]);
    component.guardar();
    http.expectNone((r) => r.method === 'PATCH');
    component.nota = 'Credencial comprometida verificada';
    component.estadoTriaje = 'INCIDENTE';
    component.guardar();
    const patch = http.expectOne((r) => r.method === 'PATCH');
    expect(patch.request.body).toEqual({
      estado: 'INCIDENTE',
      nota: 'Credencial comprometida verificada',
      version: 0,
    });
    patch.flush(null);
    responder();
    expect(component.mensaje).toContain('guardada');
  });
  it('muestra el conflicto sin sobrescribir la decisión de otro administrador', () => {
    responder();
    component.seleccionar(component.alertas.contenido[0]);
    http.expectOne('http://localhost:8080/api/siem/alertas/1/evidencias').flush([]);
    component.nota = 'Investigando';
    component.guardar();
    http.expectOne((r) => r.method === 'PATCH').flush({}, { status: 409, statusText: 'Conflict' });
    expect(component.errorDetalle).toContain('Otro administrador');
    expect(component.guardando).toBe(false);
  });
  it('envía filtros al servidor y reinicia la paginación', () => {
    responder();
    component.paginaEventos = 4;
    component.busqueda = '192.0.2.4';
    component.fuente = 'API';
    component.filtrar();
    const requests = http.match((r) => r.url.includes('/api/siem/'));
    const eventos = requests.find((r) => r.request.url.endsWith('/eventos'))!;
    expect(eventos.request.params.get('busqueda')).toBe('192.0.2.4');
    expect(eventos.request.params.get('pagina')).toBe('0');
    expect(eventos.request.params.get('fuente')).toBe('API');
    requests.forEach((r) =>
      r.flush(
        r.request.url.endsWith('/reglas')
          ? []
          : r.request.url.endsWith('/resumen')
            ? { datos: {}, capturaSaludable: true }
            : { contenido: [], total: 0, pagina: 0, tamano: 50 },
      ),
    );
  });
  it('muestra críticas diferenciadas y el contador sin la franja informativa', () => {
    responder(true);
    expect(fixture.nativeElement.querySelector('.badge.critical')?.textContent).toContain(
      'CRÍTICA',
    );
    expect(fixture.nativeElement.querySelector('.critical-kpi strong')?.textContent).toBe('1');
    expect(fixture.nativeElement.querySelector('.scope')).toBeNull();
    expect(fixture.nativeElement.textContent).not.toContain('No incluye firewall');
  });
  it('filtra eventos y alertas críticas mediante parámetros independientes', () => {
    responder();
    component.severidad = 'CRITICA';
    component.severidadAlertas = 'CRITICA';
    component.filtrar();
    const requests = http.match((r) => r.url.includes('/api/siem/'));
    expect(
      requests.find((r) => r.request.url.endsWith('/eventos'))?.request.params.get('severidad'),
    ).toBe('CRITICA');
    expect(
      requests.find((r) => r.request.url.endsWith('/alertas'))?.request.params.get('severidad'),
    ).toBe('CRITICA');
    requests.forEach((r) =>
      r.flush(
        r.request.url.endsWith('/reglas')
          ? []
          : r.request.url.endsWith('/resumen')
            ? { datos: {}, capturaSaludable: true }
            : { contenido: [], total: 0, pagina: 0, tamano: 50 },
      ),
    );
  });
});
