package com.revisionvehicular.backend.security;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

@Service
public class SiemAccessService {
    private final JdbcTemplate jdbc;

    public SiemAccessService(@Qualifier("siemJdbcTemplate") JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public boolean esAdministrador(Authentication auth) {
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getName())) return false;
        return esAdministrador(auth.getName());
    }

    public boolean esAdministrador(String usuario) {
        if (usuario == null || usuario.isBlank()) return false;
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                  SELECT 1 FROM srtv_usuario u
                  JOIN srtv_usuario_roles ur ON ur.usuario_id = u.usuario_id
                  JOIN srtv_rol r ON r.rol_id = ur.rol_id
                  WHERE u.usuario = ? AND lower(trim(u.estado)) = 'activo'
                    AND r.estado = 'A' AND lower(trim(r.nombre)) IN ('administrador', 'admin')
                )
                """, Boolean.class, usuario));
    }
}
