package com.revisionvehicular.backend.controllers;

import com.revisionvehicular.backend.entities.srtv.Usuario;
import com.revisionvehicular.backend.entities.srtv.UsuarioRoles;
import com.revisionvehicular.backend.repositories.srtv.IUsuarioRepository;
import com.revisionvehicular.backend.repositories.srtv.IUsuarioRolesRepository;
import com.revisionvehicular.backend.security.JwtUtil;
import com.revisionvehicular.backend.service.srtv.IOpcionMenuService;
import com.revisionvehicular.backend.service.srtv.ISesionUsuarioService;
import com.revisionvehicular.backend.dtos.srtv.SesionUsuarioDTO;
import com.revisionvehicular.backend.security.UserDatabaseContext;
import com.revisionvehicular.backend.service.srtv.AuditoriaService;
import com.revisionvehicular.backend.service.siem.SiemService;
import com.revisionvehicular.backend.security.SiemAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import io.jsonwebtoken.Claims;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final IUsuarioRepository usuarioRepository;
    private final IUsuarioRolesRepository usuarioRolesRepository;
    private final IOpcionMenuService opcionMenuService;
    private final ISesionUsuarioService sesionUsuarioService;
    private final JwtUtil jwtUtil;
    private final AuditoriaService auditoriaService;
    private final SiemService siemService;
    private final SiemAccessService siemAccessService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthController(
            IUsuarioRepository usuarioRepository,
            IUsuarioRolesRepository usuarioRolesRepository,
            IOpcionMenuService opcionMenuService,
            ISesionUsuarioService sesionUsuarioService,
            JwtUtil jwtUtil,
            AuditoriaService auditoriaService,
            SiemService siemService,
            SiemAccessService siemAccessService
    ) {
        this.usuarioRepository = usuarioRepository;
        this.usuarioRolesRepository = usuarioRolesRepository;
        this.opcionMenuService = opcionMenuService;
        this.sesionUsuarioService = sesionUsuarioService;
        this.jwtUtil = jwtUtil;
        this.auditoriaService = auditoriaService;
        this.siemService = siemService;
        this.siemAccessService = siemAccessService;
    }

    @GetMapping("/check-session")
    public ResponseEntity<Map<String, Boolean>> checkSession(org.springframework.security.core.Authentication auth) {
        return ResponseEntity.ok(Map.of("administradorSiem", siemAccessService.esAdministrador(auth)));
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Map<String, String> credentials, HttpServletRequest request) {
        String usuario = credentials.get("usuario");
        String contrasena = credentials.get("contrasena");

        if (usuario == null || usuario.isBlank() || usuario.length() > 100 || contrasena == null || contrasena.isBlank()) {
            siemService.registrar(request, usuario, "LOGIN_FALLIDO", 401, "Credenciales incompletas o inválidas");
            return ResponseEntity.status(401).body("Credenciales inválidas");
        }
        Optional<Usuario> optionalUser = usuarioRepository.findByUsuario(usuario);

        if (optionalUser.isEmpty() || !passwordEncoder.matches(contrasena, optionalUser.get().getContrasena())) {
            siemService.registrar(request, usuario, "LOGIN_FALLIDO", 401, "Credenciales inválidas");
            return ResponseEntity.status(401).body("Credenciales inválidas");
        }
        if (optionalUser.get().getEstado().equals("Inactivo")) {
            siemService.registrar(request, usuario, "CUENTA_INACTIVA", 401, "Cuenta inactiva");
            return ResponseEntity.status(401).body("Usuario no se encuentra activo");
        }

        Usuario user = optionalUser.get();

        // Solo permitir acceso si tiene al menos un rol activo
        List<UsuarioRoles> rolesUsuario = usuarioRolesRepository.findByUsuario(user);
        boolean tieneRolActivo = rolesUsuario != null && rolesUsuario.stream()
                .anyMatch(ur -> ur.getRol() != null && "A".equals(ur.getRol().getEstado()));
        if (!tieneRolActivo) {
            siemService.registrar(request, usuario, "CUENTA_INACTIVA", 401, "Sin roles activos");
            return ResponseEntity.status(401).body("Su cuenta no tiene acceso activo.");
        }


        UserDatabaseContext.setCredentials(user.getUsuarioBaseDatos(), user.getContrasenaBaseDatos());

        auditoriaService.registrarAccion(user, "INICIO_SESION");

        SesionUsuarioDTO sesion = sesionUsuarioService.crearSesion(user);
        String token = jwtUtil.generateToken(
                user.getUsuario(),
                user.getUsuarioBaseDatos(),
                user.getContrasenaBaseDatos(),
                sesion.getSesionId()
        );

        List<String> permisos = opcionMenuService.getOpcionMenuClavesByUsuario(user);

        Map<String, Object> response = new HashMap<>();
        response.put("token", token);
        response.put("usuario", user.getUsuario());
        response.put("nombre", user.getNombre() + " " + user.getApellido());
        response.put("usuarioId", user.getUsuarioId());
        response.put("rol", obtenerNombreRol(user));
        response.put("administradorSiem", siemAccessService.esAdministrador(
                new UsernamePasswordAuthenticationToken(user.getUsuario(), null, List.of())));
        response.put("permisos", permisos != null ? permisos : List.of());
        response.put("sesionAnteriorCerrada", Boolean.TRUE.equals(sesion.getSesionesAnterioresCerradas()));

        siemService.registrar(request, usuario, "LOGIN_EXITOSO", 200, "Inicio de sesión correcto");
        return ResponseEntity.ok(response);
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @RequestParam(value = "token", required = false) String tokenParam,
            HttpServletRequest request) {
        String token = null;
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            token = authHeader.substring(7);
        } else if (tokenParam != null && !tokenParam.isBlank()) {
            token = tokenParam.trim();
        }
        log.info("Logout recibido, token presente: {}", token != null);
        try {
            if (token != null) {
                Claims claims = jwtUtil.extractClaimsIgnoringExpiration(token);
                if (claims != null) {
                    Object sidObj = claims.get("sid");
                    if (sidObj instanceof Number) {
                        long sid = ((Number) sidObj).longValue();
                        sesionUsuarioService.cerrarSesion(sid);
                        log.info("Sesión {} cerrada por logout (usuario: {})", sid, claims.getSubject());
                    }
                    String usuario = claims.getSubject();
                    if (usuario != null && !usuario.isBlank()) {
                        Optional<Usuario> optionalUser = usuarioRepository.findByUsuario(usuario.trim());
                        if (optionalUser.isPresent()) {
                            Usuario user = optionalUser.get();
                            sesionUsuarioService.cerrarSesionesDeUsuario(user.getUsuarioId());
                            try {
                                UserDatabaseContext.setCredentials(user.getUsuarioBaseDatos(), user.getContrasenaBaseDatos());
                                auditoriaService.registrarAccion(user, "CIERRE_SESION");
                                siemService.registrar(request, usuario, "LOGOUT", 200, "Cierre de sesión");
                            } catch (Exception ignored) {}
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.error("Error en logout", e);
        }
        return ResponseEntity.ok("Sesión cerrada");
    }

    private String obtenerNombreRol(Usuario user) {
        List<UsuarioRoles> roles = usuarioRolesRepository.findByUsuario(user);
        if (roles == null || roles.isEmpty()) {
            return null;
        }
        UsuarioRoles primero = roles.get(0);
        return (primero.getRol() != null) ? primero.getRol().getNombre() : null;
    }
}
