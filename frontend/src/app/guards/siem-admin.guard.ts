import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { catchError, map, of } from 'rxjs';
import { SiemService } from '../services/administracion/siem.service';
import { AuthService } from '../services/auth.service';

/** El servidor comprueba todos los roles activos, incluso si el rol principal es otro. */
export const siemAdminGuard: CanActivateFn = () => {
  const router = inject(Router);
  const auth = inject(AuthService);
  if (!auth.getToken()) return router.createUrlTree(['/']);
  return inject(SiemService)
    .acceso()
    .pipe(
      map((result) => {
        auth.setAdministradorSiem(result.administrador);
        return result.administrador || router.createUrlTree(['/inicio/dashboard']);
      }),
      catchError(() => {
        auth.setAdministradorSiem(false);
        return of(router.createUrlTree(['/inicio/dashboard']));
      }),
    );
};
