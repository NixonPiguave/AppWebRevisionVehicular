package com.revisionvehicular.backend.service.siem;

import com.revisionvehicular.backend.config.BusinessException;
import com.revisionvehicular.backend.dtos.siem.SiemDTO.*;
import com.revisionvehicular.backend.security.SiemAccessService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.DependsOn;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@DependsOn("siemSchemaInitializer")
public class SiemService {
    private static final Logger log = LoggerFactory.getLogger(SiemService.class);
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SiemAccessService acceso;
    private volatile boolean capturaSaludable = true;

    public static final List<Regla> REGLAS = List.of(
        new Regla("R1", "Fallos repetidos por cuenta", "ALTA", "5 o más credenciales inválidas de una cuenta en 5 minutos."),
        new Regla("R2", "Acceso tras fallos", "ALTA", "Login exitoso tras 3 o más credenciales inválidas de la cuenta en 10 minutos."),
        new Regla("R3", "Intentos desde una IP", "ALTA", "10 o más credenciales inválidas desde una IP en 5 minutos."),
        new Regla("R4", "Acceso de cuenta deshabilitada", "MEDIA", "Credenciales correctas de una cuenta inactiva o sin roles activos."),
        new Regla("R5", "Accesos denegados repetidos", "ALTA", "5 respuestas HTTP 401/403 desde una IP en 5 minutos, fuera del login."),
        new Regla("R6", "Cambio de seguridad", "MEDIA", "Operación exitosa de escritura sobre usuarios, roles o permisos; requiere revisión."),
        new Regla("R7", "Acceso administrativo tras fallos repetidos", "CRITICA", "Login exitoso de un administrador activo tras 5 o más credenciales inválidas de la misma cuenta y la misma IP en 10 minutos. Requiere revisión urgente."),
        new Regla("R8", "Errores repetidos de la API", "ALTA", "5 o más errores HTTP 500 en la misma ruta y método en 5 minutos. Indica una falla operativa reiterada.")
    );
    private static final RowMapper<Evento> EVENTO = (rs, n) -> new Evento(rs.getLong("id"),
        rs.getTimestamp("fecha").toInstant(), rs.getString("fuente"), rs.getString("tipo"),
        rs.getString("severidad"), rs.getString("usuario"), rs.getString("ip"), rs.getString("metodo"),
        rs.getString("ruta"), rs.getInt("estado_http"), rs.getString("detalle"), rs.getBoolean("privilegiado"));
    private static final RowMapper<Alerta> ALERTA = (rs, n) -> new Alerta(rs.getLong("id"),
        rs.getString("regla"), rs.getString("entidad"), rs.getString("titulo"), rs.getString("severidad"),
        rs.getString("estado"), rs.getTimestamp("primera_fecha").toInstant(), rs.getTimestamp("ultima_fecha").toInstant(),
        rs.getString("nota"), rs.getString("analista"), rs.getInt("version"), rs.getLong("evidencias"));
    private static final String ALERTAS = "SELECT a.*, (SELECT count(*) FROM srtv_siem_evidencia e WHERE e.alerta_id=a.id) evidencias FROM srtv_siem_alerta a ";

    public SiemService(@Qualifier("siemJdbcTemplate") JdbcTemplate jdbc, SiemAccessService acceso) {
        this.jdbc = jdbc;
        this.acceso = acceso;
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(jdbc.getDataSource())));
    }

    public boolean capturaSaludable() { return capturaSaludable; }

    /** No se guardan cuerpos, query strings, cabeceras, JWT ni contraseñas. */
    public void registrar(HttpServletRequest request, String usuario, String tipo, int estado, String detalle) {
        try {
            tx.executeWithoutResult(status -> {
                // Serializa la evaluación entre instancias para no perder el cruce de umbrales concurrentes.
                jdbc.execute("SELECT pg_advisory_xact_lock(74382610)");
                String fuente = tipo.startsWith("LOGIN") || tipo.equals("LOGOUT") || tipo.equals("CUENTA_INACTIVA") ? "AUTENTICACION" : "API";
                String severidad = tipo.equals("LOGIN_FALLIDO") ? "BAJA" :
                        tipo.equals("CAMBIO_SEGURIDAD") || estado >= 400 ? "MEDIA" : "INFO";
                String cuenta = limpiar(usuario, 100);
                String ip = limpiar(request.getRemoteAddr(), 64);
                boolean privilegiado = (tipo.equals("LOGIN_EXITOSO") || tipo.equals("CAMBIO_SEGURIDAD"))
                        && acceso.esAdministrador(cuenta);
                Long id = jdbc.queryForObject("""
                    INSERT INTO srtv_siem_evento(fecha,fuente,tipo,severidad,usuario,ip,metodo,ruta,estado_http,detalle,privilegiado)
                    VALUES (clock_timestamp(),?,?,?,?,?,?,?,?,?,?) RETURNING id
                    """, Long.class, fuente, tipo, severidad, cuenta, ip, limpiar(request.getMethod(), 10),
                    limpiar(request.getRequestURI(), 300), estado, limpiar(detalle, 1000), privilegiado);
                Evento evento = jdbc.queryForObject("SELECT * FROM srtv_siem_evento WHERE id=?", EVENTO, id);
                String nivelCorrelacion = correlacionar(Objects.requireNonNull(evento));
                // Solo se eleva el evento que está llegando, dentro de su transacción de captura.
                if (nivelCorrelacion != null) jdbc.update("UPDATE srtv_siem_evento SET severidad=? WHERE id=?", nivelCorrelacion, id);
            });
            capturaSaludable = true;
        } catch (Exception ex) {
            capturaSaludable = false;
            // El fallo de telemetría se hace visible, sin romper operaciones ni volcar datos de la petición.
            log.error("SIEM: no se pudo persistir/correlacionar un evento. Revisar disponibilidad y permisos de BD ({})",
                    ex.getClass().getSimpleName());
        }
    }

    private String correlacionar(Evento e) {
        if (e.tipo().equals("LOGIN_FALLIDO")) {
            boolean cuenta = evaluar("R1", "usuario:" + e.usuario(), relacionados("usuario", e.usuario(), "LOGIN_FALLIDO", e.fecha(), 5), 5, e);
            boolean ip = evaluar("R3", "ip:" + e.ip(), relacionados("ip", e.ip(), "LOGIN_FALLIDO", e.fecha(), 5), 10, e);
            return cuenta || ip ? "ALTA" : null;
        } else if (e.tipo().equals("LOGIN_EXITOSO")) {
            List<Long> mismaIp = jdbc.queryForList("""
                SELECT id FROM srtv_siem_evento WHERE usuario=? AND ip=? AND tipo='LOGIN_FALLIDO'
                  AND fecha>=? AND fecha<=? ORDER BY fecha,id
                """, Long.class, e.usuario(), e.ip(), Timestamp.from(e.fecha().minus(10, ChronoUnit.MINUTES)), Timestamp.from(e.fecha()));
            if (e.privilegiado() && mismaIp.size() >= 5) {
                List<Long> evidencia = new ArrayList<>(mismaIp); evidencia.add(e.id());
                evaluar("R7", "usuario:" + e.usuario(), evidencia, 6, e);
                return "CRITICA";
            }
            List<Long> ids = relacionados("usuario", e.usuario(), "LOGIN_FALLIDO", e.fecha(), 10);
            if (ids.size() >= 3) { ids.add(e.id()); evaluar("R2", "usuario:" + e.usuario(), ids, 4, e); return "ALTA"; }
        } else if (e.tipo().equals("CUENTA_INACTIVA")) {
            evaluar("R4", "usuario:" + e.usuario(), List.of(e.id()), 1, e);
        } else if (e.tipo().equals("ACCESO_DENEGADO")) {
            return evaluar("R5", "ip:" + e.ip(), relacionados("ip", e.ip(), "ACCESO_DENEGADO", e.fecha(), 5), 5, e) ? "ALTA" : null;
        } else if (e.tipo().equals("CAMBIO_SEGURIDAD")) {
            evaluar("R6", "usuario:" + e.usuario(), List.of(e.id()), 1, e);
        } else if (e.tipo().equals("ERROR_SERVIDOR")) {
            List<Long> ids = jdbc.queryForList("""
                SELECT id FROM srtv_siem_evento WHERE ruta=? AND metodo=? AND tipo='ERROR_SERVIDOR'
                  AND fecha>=? AND fecha<=? ORDER BY fecha,id
                """, Long.class, e.ruta(), e.metodo(), Timestamp.from(e.fecha().minus(5, ChronoUnit.MINUTES)), Timestamp.from(e.fecha()));
            String operacion = e.metodo() + " " + e.ruta();
            String entidad = e.metodo() + " " + limpiar(e.ruta(), 60) + " #" +
                    UUID.nameUUIDFromBytes(operacion.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return evaluar("R8", entidad, ids, 5, e) ? "ALTA" : null;
        }
        return null;
    }

    private List<Long> relacionados(String columna, String valor, String tipo, Instant fecha, int minutos) {
        // columna proviene exclusivamente de las constantes del código.
        return new ArrayList<>(jdbc.queryForList("SELECT id FROM srtv_siem_evento WHERE " + columna +
                "=? AND tipo=? AND fecha>=? AND fecha<=? ORDER BY fecha,id", Long.class,
                valor, tipo, Timestamp.from(fecha.minus(minutos, ChronoUnit.MINUTES)), Timestamp.from(fecha)));
    }

    private boolean evaluar(String reglaId, String entidad, List<Long> ids, int umbral, Evento evento) {
        if (ids.size() < umbral) return false;
        Regla regla = REGLAS.stream().filter(r -> r.id().equals(reglaId)).findFirst().orElseThrow();
        long ventana = evento.fecha().getEpochSecond() / 300;
        Long alertaId = jdbc.queryForObject("""
            INSERT INTO srtv_siem_alerta(regla,entidad,ventana,titulo,severidad,primera_fecha,ultima_fecha)
            VALUES (?,?,?,?,?,?,?) ON CONFLICT(regla,entidad,ventana)
            DO UPDATE SET ultima_fecha=EXCLUDED.ultima_fecha RETURNING id
            """, Long.class, reglaId, entidad, ventana, regla.nombre(), regla.severidad(),
                Timestamp.from(evento.fecha()), Timestamp.from(evento.fecha()));
        for (Long id : ids) jdbc.update("INSERT INTO srtv_siem_evidencia(alerta_id,evento_id) VALUES (?,?) ON CONFLICT DO NOTHING", alertaId, id);
        return true;
    }

    public Resumen resumen(int horas) {
        Timestamp desde = desde(horas);
        long eventos = contar("SELECT count(*) FROM srtv_siem_evento WHERE fecha>=?", desde);
        long fallos = contar("SELECT count(*) FROM srtv_siem_evento WHERE fecha>=? AND tipo='LOGIN_FALLIDO'", desde);
        long denegados = contar("SELECT count(*) FROM srtv_siem_evento WHERE fecha>=? AND tipo='ACCESO_DENEGADO'", desde);
        long abiertas = contar("SELECT count(*) FROM srtv_siem_alerta WHERE ultima_fecha>=? AND estado='ABIERTA'", desde);
        long incidentes = contar("SELECT count(*) FROM srtv_siem_alerta WHERE ultima_fecha>=? AND estado='INCIDENTE'", desde);
        long criticas = contar("SELECT count(*) FROM srtv_siem_alerta WHERE ultima_fecha>=? AND severidad='CRITICA' AND estado<>'DESCARTADA'", desde);
        return new Resumen(eventos, fallos, denegados, abiertas, incidentes, criticas, Instant.now(),
                "Autenticación y API de RTV. No incluye firewall, correo ni equipos externos.");
    }

    public Pagina<Evento> eventos(int horas, int pagina, String busqueda, String fuente, String severidad) {
        validarPagina(pagina);
        if (!Set.of("", "API", "AUTENTICACION", "SIEM").contains(fuente)) throw new IllegalArgumentException("Fuente inválida");
        validarSeveridad(severidad);
        String where = " WHERE fecha>=? AND (?='' OR fuente=?) AND (?='' OR severidad=?) " +
                "AND (?='' OR strpos(lower(usuario || ' ' || ip || ' ' || tipo || ' ' || ruta || ' ' || detalle),lower(?))>0)";
        String q = limpiar(busqueda, 100);
        Object[] args = {desde(horas), fuente, fuente, severidad, severidad, q, q};
        long total = contar("SELECT count(*) FROM srtv_siem_evento" + where, args);
        List<Object> pageArgs = new ArrayList<>(Arrays.asList(args)); pageArgs.add(pagina * 50);
        return new Pagina<>(jdbc.query("SELECT * FROM srtv_siem_evento" + where + " ORDER BY fecha DESC,id DESC LIMIT 50 OFFSET ?",
                EVENTO, pageArgs.toArray()), total, pagina, 50);
    }

    public Pagina<Alerta> alertas(int horas, int pagina, String estado) {
        return alertas(horas, pagina, estado, "");
    }

    public Pagina<Alerta> alertas(int horas, int pagina, String estado, String severidad) {
        validarPagina(pagina);
        validarSeveridad(severidad);
        if (!Set.of("", "ABIERTA", "INCIDENTE", "DESCARTADA").contains(estado)) throw new IllegalArgumentException("Estado inválido");
        String where = " WHERE ultima_fecha>=? AND (?='' OR estado=?) AND (?='' OR severidad=?)";
        Object[] args = {desde(horas), estado, estado, severidad, severidad};
        return new Pagina<>(jdbc.query(ALERTAS + where + " ORDER BY ultima_fecha DESC,id DESC LIMIT 50 OFFSET ?",
                ALERTA, desde(horas), estado, estado, severidad, severidad, pagina * 50),
                contar("SELECT count(*) FROM srtv_siem_alerta" + where, args), pagina, 50);
    }

    public List<Evento> evidencias(long id) {
        if (contar("SELECT count(*) FROM srtv_siem_alerta WHERE id=?", id) == 0)
            throw new BusinessException("Alerta no encontrada", HttpStatus.NOT_FOUND);
        return jdbc.query("SELECT e.* FROM srtv_siem_evento e JOIN srtv_siem_evidencia v ON v.evento_id=e.id WHERE v.alerta_id=? ORDER BY e.fecha,e.id", EVENTO, id);
    }

    public void triaje(long id, Triaje solicitud, String analista) {
        tx.executeWithoutResult(status -> {
            int cambios = jdbc.update("UPDATE srtv_siem_alerta SET estado=?,nota=?,analista=?,version=version+1 WHERE id=? AND version=?",
                    solicitud.estado(), limpiar(solicitud.nota(), 1000), limpiar(analista, 100), id, solicitud.version());
            if (cambios != 1) throw new BusinessException("La alerta cambió o no existe. Actualice antes de guardar.", HttpStatus.CONFLICT);
            jdbc.update("""
                INSERT INTO srtv_siem_evento(fuente,tipo,severidad,usuario,ip,metodo,ruta,estado_http,detalle)
                VALUES ('SIEM','TRIAJE','INFO',?,'','PATCH','/api/siem/alertas',200,?)
                """, limpiar(analista, 100), "Alerta " + id + " -> " + solicitud.estado() + ": " + limpiar(solicitud.nota(), 900));
        });
    }

    private long contar(String sql, Object... args) { return Objects.requireNonNull(jdbc.queryForObject(sql, Long.class, args)); }
    private static Timestamp desde(int horas) {
        if (horas < 1 || horas > 168) throw new IllegalArgumentException("El periodo debe estar entre 1 y 168 horas");
        return Timestamp.from(Instant.now().minus(horas, ChronoUnit.HOURS));
    }
    private static void validarPagina(int pagina) {
        if (pagina < 0 || pagina > 100000) throw new IllegalArgumentException("Página inválida");
    }
    private static void validarSeveridad(String severidad) {
        if (!Set.of("", "INFO", "BAJA", "MEDIA", "ALTA", "CRITICA").contains(severidad))
            throw new IllegalArgumentException("Severidad inválida");
    }
    public static String limpiar(String valor, int max) {
        String seguro = valor == null ? "" : valor.replaceAll("[\\p{Cntrl}]", " ").trim();
        return seguro.substring(0, Math.min(seguro.length(), max));
    }
}
