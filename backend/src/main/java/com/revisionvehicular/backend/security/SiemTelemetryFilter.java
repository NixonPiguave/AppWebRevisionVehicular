package com.revisionvehicular.backend.security;

import com.revisionvehicular.backend.service.siem.SiemService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.Set;

/** Se ejecuta antes del JWT para observar también los rechazos de sesiones/token. */
public class SiemTelemetryFilter extends OncePerRequestFilter {
    private final SiemService siem;
    public SiemTelemetryFilter(SiemService siem) { this.siem = siem; }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean fallo = false;
        try { chain.doFilter(request, response); }
        catch (ServletException | IOException | RuntimeException ex) { fallo = true; throw ex; }
        finally {
            String ruta = request.getRequestURI().substring(request.getContextPath().length());
            boolean api = ruta.startsWith("/api/");
            int estado = fallo ? 500 : response.getStatus();
            boolean escritura = Set.of("POST", "PUT", "PATCH", "DELETE").contains(request.getMethod());
            boolean denegado = estado == 401 || estado == 403;
            // Lecturas del tablero no se registran para evitar realimentación por sondeo.
            if (api && (denegado || estado >= 500 || (escritura && !ruta.startsWith("/api/siem/")))) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                String usuario = auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getName())
                        ? auth.getName() : "anónimo";
                boolean cambioSeguridad = escritura && estado >= 200 && estado < 300 &&
                        ruta.matches("/api/(usuarios|roles|permisos|opciones-menu|admin)(/.*)?");
                String tipo = denegado ? "ACCESO_DENEGADO" : estado >= 500 ? "ERROR_SERVIDOR" :
                        cambioSeguridad ? "CAMBIO_SEGURIDAD" : "OPERACION_API";
                siem.registrar(request, usuario, tipo, estado, request.getMethod() + " · HTTP " + estado);
            }
        }
    }
}
