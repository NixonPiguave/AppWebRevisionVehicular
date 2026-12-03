import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, UrlTree } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting, HttpTestingController } from '@angular/common/http/testing';
import { firstValueFrom, Observable } from 'rxjs';
import { siemAdminGuard } from './siem-admin.guard';
import { AuthService } from '../services/auth.service';
import { InicioComponent } from '../paginas/inicio/inicio';

describe('Acceso SIEM', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    http.verify();
    localStorage.clear();
  });
  function ejecutar() {
    return TestBed.runInInjectionContext(() => siemAdminGuard({} as never, {} as never));
  }
  it('redirige al login sin token', () => {
    expect(TestBed.inject(Router).serializeUrl(ejecutar() as UrlTree)).toBe('/');
    http.expectNone('http://localhost:8080/api/siem/acceso');
  });
  it('consulta al servidor y habilita un administrador con varios roles', async () => {
    localStorage.setItem('token', 'token-test');
    localStorage.setItem('rol', 'Inspector');
    const resultado = firstValueFrom(ejecutar() as Observable<boolean | UrlTree>);
    http.expectOne('http://localhost:8080/api/siem/acceso').flush({ administrador: true });
    expect(await resultado).toBe(true);
    expect(TestBed.inject(AuthService).esAdministradorSiem()).toBe(true);
  });
  it('rechaza un rol manipulado en localStorage cuando el servidor devuelve 403', async () => {
    localStorage.setItem('token', 'token-test');
    localStorage.setItem('rol', 'Administrador');
    localStorage.setItem('administradorSiem', 'true');
    const resultado = firstValueFrom(ejecutar() as Observable<boolean | UrlTree>);
    http
      .expectOne('http://localhost:8080/api/siem/acceso')
      .flush({}, { status: 403, statusText: 'Forbidden' });
    expect(TestBed.inject(Router).serializeUrl((await resultado) as UrlTree)).toBe(
      '/inicio/dashboard',
    );
    expect(TestBed.inject(AuthService).esAdministradorSiem()).toBe(false);
  });
  it('oculta el menú SIEM a operadores aunque no tengan restricciones de menú', () => {
    const auth = TestBed.inject(AuthService);
    localStorage.setItem('token', 'token-test');
    const inicio = new InicioComponent(
      auth,
      {} as never,
      {} as never,
      {} as never,
      TestBed.inject(Router),
      {} as never,
    );
    const rutas = () => inicio.gruposVisibles.flatMap((g) => g.items).map((i) => i.route);
    expect(rutas()).not.toContain('/inicio/administracion/siem');
    auth.setAdministradorSiem(true);
    expect(rutas()).toContain('/inicio/administracion/siem');
  });
});
