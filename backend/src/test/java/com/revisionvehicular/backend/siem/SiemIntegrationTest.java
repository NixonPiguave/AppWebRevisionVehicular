package com.revisionvehicular.backend.siem;

import com.revisionvehicular.backend.config.*;
import com.revisionvehicular.backend.controllers.AuthController;
import com.revisionvehicular.backend.controllers.siem.SiemController;
import com.revisionvehicular.backend.dtos.siem.SiemDTO.*;
import com.revisionvehicular.backend.dtos.srtv.SesionUsuarioDTO;
import com.revisionvehicular.backend.entities.srtv.*;
import com.revisionvehicular.backend.repositories.srtv.*;
import com.revisionvehicular.backend.security.*;
import com.revisionvehicular.backend.service.siem.SiemService;
import com.revisionvehicular.backend.service.srtv.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.context.web.WebAppConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** PostgreSQL real; un esquema temporal aislado, sin leer/modificar datos de negocio. */
@SpringJUnitConfig(SiemIntegrationTest.Config.class)
@WebAppConfiguration
@org.springframework.test.context.TestPropertySource(properties = {
    "jwt.secret=test-only-siem-key-012345678901234567890123456789", "jwt.expiration=3600000",
    "app.cors.allowed-origins=http://localhost:4200"
})
@EnabledIfEnvironmentVariable(named = "SIEM_TEST_DB_URL", matches = ".+")
class SiemIntegrationTest {
    private static final String SCHEMA = "siem_test_" + UUID.randomUUID().toString().replace("-", "");
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate jdbc;
    @Autowired SiemService siem;
    @Autowired JwtUtil jwt;
    @Autowired ISesionUsuarioService sesiones;
    private MockMvc mvc;

    @Configuration @EnableWebMvc
    @Import({SecurityConfig.class, CorsConfig.class, JwtFilter.class, SiemAccessService.class,
             SiemService.class, SiemController.class, AuthController.class, GlobalExceptionHandler.class, TestApi.class})
    static class Config {
        @Bean SiemSchemaInitializer siemSchemaInitializer(JdbcTemplate jdbc) { return new SiemSchemaInitializer(jdbc); }
        @Bean("siemJdbcTemplate") JdbcTemplate jdbc() {
            String url = System.getenv("SIEM_TEST_DB_URL");
            var admin = new JdbcTemplate(new DriverManagerDataSource(url, System.getenv("SIEM_TEST_DB_USER"), System.getenv("SIEM_TEST_DB_PASSWORD")));
            admin.execute("CREATE SCHEMA " + SCHEMA);
            var ds = new DriverManagerDataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + SCHEMA,
                    System.getenv("SIEM_TEST_DB_USER"), System.getenv("SIEM_TEST_DB_PASSWORD"));
            var jdbc = new JdbcTemplate(ds);
            jdbc.execute("CREATE TABLE srtv_usuario(usuario_id BIGINT PRIMARY KEY, usuario TEXT, estado TEXT)");
            jdbc.execute("CREATE TABLE srtv_rol(rol_id BIGINT PRIMARY KEY, nombre TEXT, estado TEXT)");
            jdbc.execute("CREATE TABLE srtv_usuario_roles(usuario_id BIGINT,rol_id BIGINT)");
            jdbc.update("INSERT INTO srtv_usuario VALUES (1,'admin_siem','Activo'),(2,'operador','Activo'),(3,'multirol','Activo'),(4,'inactivo','Inactivo')");
            jdbc.update("INSERT INTO srtv_rol VALUES (1,'Administrador','A'),(2,'Inspector','A'),(3,'Admin','I')");
            jdbc.update("INSERT INTO srtv_usuario_roles VALUES (1,1),(2,2),(3,2),(3,1),(4,1)");
            return jdbc;
        }
        @Bean JwtUtil jwtUtil() {
            JwtUtil util = new JwtUtil();
            ReflectionTestUtils.setField(util, "secret", "test-only-siem-key-012345678901234567890123456789");
            ReflectionTestUtils.setField(util, "expiration", 3600000L);
            return util;
        }
        @Bean ISesionUsuarioService sesiones() {
            var service = mock(ISesionUsuarioService.class);
            when(service.isSesionActiva(1L)).thenReturn(true);
            var dto = new SesionUsuarioDTO(); dto.setSesionId(1L);
            when(service.crearSesion(any())).thenReturn(dto);
            return service;
        }
        @Bean IUsuarioRepository usuarios() { return mock(IUsuarioRepository.class); }
        @Bean IUsuarioRolesRepository roles() { return mock(IUsuarioRolesRepository.class); }
        @Bean IOpcionMenuService menu() { return mock(IOpcionMenuService.class); }
        @Bean AuditoriaService auditoria() { return mock(AuditoriaService.class); }
    }
    @RestController static class TestApi {
        @PostMapping("/api/usuarios/99") public Map<String, String> cambiar() { return Map.of("resultado", "ok"); }
        @GetMapping("/api/prueba-error") public void error() { throw new IllegalStateException("test"); }
    }

    @BeforeEach void preparar() {
        jdbc.execute("TRUNCATE srtv_siem_evidencia, srtv_siem_alerta, srtv_siem_evento RESTART IDENTITY");
        jdbc.update("UPDATE srtv_usuario SET estado='Activo' WHERE usuario='admin_siem'");
        jdbc.update("UPDATE srtv_rol SET estado='A' WHERE rol_id=1");
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(context.getBean(FilterChainProxy.class)).build();
        when(sesiones.isSesionActiva(1L)).thenReturn(true);
        reset(context.getBean(IUsuarioRepository.class));
        UserDatabaseContext.clear();
    }
    @AfterEach void limpiarContexto() { UserDatabaseContext.clear(); }
    @AfterAll static void eliminarEsquema() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(System.getenv("SIEM_TEST_DB_URL"),
                System.getenv("SIEM_TEST_DB_USER"), System.getenv("SIEM_TEST_DB_PASSWORD")));
        // Identificador creado internamente con UUID, nunca procede de entrada del usuario.
        jdbc.execute("DROP SCHEMA IF EXISTS " + SCHEMA + " CASCADE");
    }
    private String token(String usuario) { return "Bearer " + jwt.generateToken(usuario, null, null, 1L); }
    private void evento(String usuario, String tipo, String ip) {
        var req = new MockHttpServletRequest("POST", "/auth/login"); req.setRemoteAddr(ip);
        siem.registrar(req, usuario, tipo, tipo.equals("LOGIN_EXITOSO") ? 200 : 401, "Prueba automatizada");
    }

    @Test void apiRestringidaAAdministradorActivoInclusoConUrlDirecta() throws Exception {
        mvc.perform(get("/api/siem/resumen")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/siem/resumen").header("Authorization", token("operador"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/siem/resumen").header("Authorization", token("inactivo"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/siem/resumen").header("Authorization", token("admin_siem"))).andExpect(status().isOk());
        mvc.perform(get("/api/siem/acceso").header("Authorization", token("multirol"))).andExpect(status().isOk());
        jdbc.update("UPDATE srtv_rol SET estado='I' WHERE rol_id=1");
        mvc.perform(get("/api/siem/eventos").header("Authorization", token("admin_siem"))).andExpect(status().isForbidden());
    }

    @Test void rechazaTokensInvalidosExpiradosSinSesionYRevocados() throws Exception {
        mvc.perform(get("/api/siem/eventos").header("Authorization", "Bearer corrupto")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/siem/eventos").header("Authorization", "Bearer " + jwt.generateToken("admin_siem", null, null))).andExpect(status().isUnauthorized());
        when(sesiones.isSesionActiva(1L)).thenReturn(false);
        mvc.perform(get("/api/siem/eventos").header("Authorization", token("admin_siem"))).andExpect(status().isUnauthorized());
        when(sesiones.isSesionActiva(1L)).thenReturn(true);
        ReflectionTestUtils.setField(jwt, "expiration", -1000L);
        String expirado = token("admin_siem");
        ReflectionTestUtils.setField(jwt, "expiration", 3600000L);
        mvc.perform(get("/api/siem/eventos").header("Authorization", expirado)).andExpect(status().isUnauthorized());
    }

    @Test void correlacionaUmbralesYEvidenciasSinDuplicarAlertas() {
        for (int i=0; i<4; i++) evento("cuenta", "LOGIN_FALLIDO", "10.0.0.1");
        assertEquals(0, siem.alertas(24,0,"").total());
        evento("cuenta", "LOGIN_FALLIDO", "10.0.0.1");
        assertEquals(1, siem.alertas(24,0,"").total());
        evento("cuenta", "LOGIN_FALLIDO", "10.0.0.1");
        var alerta = siem.alertas(24,0,"").contenido().getFirst();
        assertEquals(6, siem.evidencias(alerta.id()).size());
        evento("cuenta", "LOGIN_EXITOSO", "10.0.0.1");
        assertTrue(siem.alertas(24,0,"").contenido().stream().anyMatch(a -> a.regla().equals("R2")));
        for (int i=0; i<4; i++) evento("otra"+i, "LOGIN_FALLIDO", "10.0.0.1");
        assertTrue(siem.alertas(24,0,"").contenido().stream().anyMatch(a -> a.regla().equals("R3")));
        evento("deshabilitada", "CUENTA_INACTIVA", "10.0.0.2");
        assertTrue(siem.alertas(24,0,"").contenido().stream().anyMatch(a -> a.regla().equals("R4")));
    }

    @Test void respetaVentanasTemporales() {
        for (int i=0; i<4; i++) evento("cuenta", "LOGIN_FALLIDO", "10.0.0.1");
        jdbc.update("UPDATE srtv_siem_evento SET fecha=CURRENT_TIMESTAMP-INTERVAL '11 minutes'");
        evento("cuenta", "LOGIN_FALLIDO", "10.0.0.1");
        evento("cuenta", "LOGIN_EXITOSO", "10.0.0.1");
        assertEquals(0, siem.alertas(24,0,"").total());
    }

    @Test void capturaHttpRealYNoAlmacenaSecretosNiIpFalsificada() throws Exception {
        String auth = token("admin_siem");
        mvc.perform(post("/api/usuarios/99").header("Authorization", auth).header("X-Forwarded-For", "IP-FALSA")
                .queryParam("token", "SECRETO-QUERY").contentType("application/json").content("{\"password\":\"SECRETO-BODY\"}"))
                .andExpect(status().isOk());
        var eventos = siem.eventos(24,0,"","","");
        assertEquals(1, eventos.total());
        assertEquals("CAMBIO_SEGURIDAD", eventos.contenido().getFirst().tipo());
        assertEquals("admin_siem", eventos.contenido().getFirst().usuario());
        String persistido = eventos.toString();
        assertFalse(persistido.contains("SECRETO")); assertFalse(persistido.contains("IP-FALSA")); assertFalse(persistido.contains(auth));
        assertEquals("R6", siem.alertas(24,0,"").contenido().getFirst().regla());
        mvc.perform(get("/api/prueba-error")).andExpect(status().isInternalServerError());
        assertEquals(1, siem.eventos(24,0,"ERROR_SERVIDOR","","").total());
    }

    @Test void denegacionesCreanR5YLecturasNoRealimentanEventos() throws Exception {
        for(int i=0;i<5;i++) mvc.perform(get("/api/siem/resumen").header("Authorization", token("operador")))
                .andExpect(status().isForbidden());
        assertEquals("R5", siem.alertas(24,0,"").contenido().getFirst().regla());
        long antes = siem.resumen(24).eventos();
        mvc.perform(get("/api/siem/resumen").header("Authorization", token("admin_siem"))).andExpect(status().isOk());
        assertEquals(antes, siem.resumen(24).eventos());
    }

    @Test void loginRealDelControladorAlimentaElSiem() throws Exception {
        when(context.getBean(IUsuarioRepository.class).findByUsuario("desconocido")).thenReturn(Optional.empty());
        for(int i=0;i<5;i++) mvc.perform(post("/auth/login").contentType("application/json")
                .content("{\"usuario\":\"desconocido\",\"contrasena\":\"no-guardar\"}"))
                .andExpect(status().isUnauthorized());
        assertEquals(5, siem.resumen(24).fallosLogin());
        assertTrue(siem.alertas(24,0,"").contenido().stream().anyMatch(a -> a.regla().equals("R1")));
        assertFalse(siem.eventos(24,0,"","","").toString().contains("no-guardar"));
        mvc.perform(post("/auth/login").contentType("application/json").content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test void loginExitosoEInactivoYActualizacionDelMenu() throws Exception {
        Usuario user = new Usuario(); user.setUsuarioId(1L); user.setUsuario("admin_siem");
        user.setNombre("Admin"); user.setApellido("Prueba"); user.setEstado("Activo");
        user.setContrasena(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode("test-siem"));
        Rol rol = new Rol(); rol.setNombre("Administrador"); rol.setEstado("A");
        UsuarioRoles asignacion = new UsuarioRoles(); asignacion.setRol(rol); asignacion.setUsuario(user);
        when(context.getBean(IUsuarioRepository.class).findByUsuario("admin_siem")).thenReturn(Optional.of(user));
        when(context.getBean(IUsuarioRolesRepository.class).findByUsuario(user)).thenReturn(List.of(asignacion));
        mvc.perform(post("/auth/login").contentType("application/json")
                .content("{\"usuario\":\"admin_siem\",\"contrasena\":\"test-siem\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.administradorSiem").value(true));
        assertEquals(1, siem.eventos(24,0,"LOGIN_EXITOSO","","").total());
        user.setEstado("Inactivo");
        mvc.perform(post("/auth/login").contentType("application/json")
                .content("{\"usuario\":\"admin_siem\",\"contrasena\":\"test-siem\"}"))
                .andExpect(status().isUnauthorized());
        assertEquals(1, siem.eventos(24,0,"CUENTA_INACTIVA","","").total());
        mvc.perform(get("/auth/check-session").header("Authorization",token("multirol")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.administradorSiem").value(true));
        mvc.perform(options("/api/siem/eventos").header("Origin","http://localhost:4200")
                .header("Access-Control-Request-Method","GET").header("Access-Control-Request-Headers","authorization"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin","http://localhost:4200"));
    }

    @Test void triajeValidadoAuditadoYConControlDeConcurrencia() throws Exception {
        evento("inactiva", "CUENTA_INACTIVA", "10.1.1.1");
        long id = siem.alertas(24,0,"").contenido().getFirst().id();
        mvc.perform(patch("/api/siem/alertas/"+id).header("Authorization", token("operador"))
                .contentType("application/json").content("{\"estado\":\"INCIDENTE\",\"nota\":\"Revisada\",\"version\":0}"))
                .andExpect(status().isForbidden());
        mvc.perform(patch("/api/siem/alertas/"+id).header("Authorization", token("admin_siem"))
                .contentType("application/json").content("{\"estado\":\"DESCARTADA\",\"nota\":\"\",\"version\":0}"))
                .andExpect(status().isBadRequest());
        String body="{\"estado\":\"INCIDENTE\",\"nota\":\"Revisada y confirmada\",\"version\":0}";
        mvc.perform(patch("/api/siem/alertas/"+id).header("Authorization", token("admin_siem")).contentType("application/json").content(body))
                .andExpect(status().isNoContent());
        mvc.perform(patch("/api/siem/alertas/"+id).header("Authorization", token("admin_siem")).contentType("application/json").content(body))
                .andExpect(status().isConflict());
        assertEquals(1, siem.alertas(24,0,"INCIDENTE").total());
        assertEquals(1, siem.eventos(24,0,"TRIAJE","SIEM","").total());
        assertEquals("admin_siem", siem.alertas(24,0,"").contenido().getFirst().analista());
    }

    @Test void paginacionFiltrosYConsultaParametrizada() throws Exception {
        for(int i=0;i<53;i++) evento("usuario"+i,"LOGIN_EXITOSO","10.0.0.1");
        assertEquals(50, siem.eventos(24,0,"","","").contenido().size());
        assertEquals(3, siem.eventos(24,1,"","","").contenido().size());
        assertEquals(1, siem.eventos(24,0,"usuario52","AUTENTICACION","INFO").total());
        assertEquals(0, siem.eventos(24,0,"' OR 1=1 --","","").total());
        mvc.perform(get("/api/siem/eventos?pagina=-1").header("Authorization",token("admin_siem"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/siem/resumen?horas=999").header("Authorization",token("admin_siem"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/siem/alertas/99999/evidencias").header("Authorization",token("admin_siem"))).andExpect(status().isNotFound());
    }

    @Test void concurrenciaNoPierdeElUmbralYPersisteTrasRecrearServicio() throws Exception {
        try (var executor = Executors.newFixedThreadPool(5)) {
            List<Callable<Void>> tareas = new ArrayList<>();
            for(int i=0;i<5;i++) tareas.add(() -> { evento("concurrente","LOGIN_FALLIDO","10.9.0.1"); return null; });
            for(var tarea : executor.invokeAll(tareas)) tarea.get();
        }
        var nuevoServicio = new SiemService(jdbc, new SiemAccessService(jdbc));
        assertEquals(5, nuevoServicio.resumen(24).eventos());
        assertEquals(1, nuevoServicio.alertas(24,0,"").total());
        assertEquals(5, nuevoServicio.evidencias(nuevoServicio.alertas(24,0,"").contenido().getFirst().id()).size());
    }

    @Test void administradorTrasCincoFallosMismaIpGeneraCriticaConEvidenciasYFiltros() throws Exception {
        for(int i=0;i<5;i++) evento("admin_siem","LOGIN_FALLIDO","10.0.0.8");
        evento("admin_siem","LOGIN_EXITOSO","10.0.0.8");
        Alerta critica = siem.alertas(24,0,"","CRITICA").contenido().getFirst();
        assertEquals("R7",critica.regla());
        assertEquals(6,siem.evidencias(critica.id()).size());
        assertEquals(1,siem.resumen(24).alertasCriticas());
        Evento login = siem.eventos(24,0,"","","CRITICA").contenido().getFirst();
        assertEquals("LOGIN_EXITOSO",login.tipo()); assertTrue(login.privilegiado());
        assertTrue(siem.alertas(24,0,"").contenido().stream().noneMatch(a -> a.regla().equals("R2")));
        mvc.perform(get("/api/siem/alertas?severidad=CRITICA").header("Authorization",token("admin_siem")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
            .andExpect(jsonPath("$.contenido[0].severidad").value("CRITICA"));
        siem.triaje(critica.id(),new Triaje("DESCARTADA","Prueba controlada",0),"admin_siem");
        assertEquals(0,siem.resumen(24).alertasCriticas());
        assertEquals(1,siem.alertas(24,0,"DESCARTADA","CRITICA").total());
    }

    @Test void criticaExigeCuentaPrivilegiadaActivaMismaIpYUmbralCompleto() {
        for(int i=0;i<5;i++) evento("operador","LOGIN_FALLIDO","10.0.0.8");
        evento("operador","LOGIN_EXITOSO","10.0.0.8");
        assertEquals(0,siem.alertas(24,0,"","CRITICA").total());
        for(int i=0;i<4;i++) evento("admin_siem","LOGIN_FALLIDO","10.0.0.8");
        evento("admin_siem","LOGIN_EXITOSO","10.0.0.8");
        assertEquals(0,siem.alertas(24,0,"","CRITICA").total());
        evento("admin_siem","LOGIN_FALLIDO","10.0.0.8");
        evento("admin_siem","LOGIN_EXITOSO","10.0.0.9");
        assertEquals(0,siem.alertas(24,0,"","CRITICA").total());
        jdbc.update("UPDATE srtv_rol SET estado='I' WHERE rol_id=1");
        evento("admin_siem","LOGIN_EXITOSO","10.0.0.8");
        assertEquals(0,siem.alertas(24,0,"","CRITICA").total());
    }

    @Test void criticaNoUsaFallosFueraDeLaVentanaNiReclasificaElHistorial() {
        for(int i=0;i<5;i++) evento("multirol","LOGIN_FALLIDO","10.0.0.8");
        assertEquals(4,siem.eventos(24,0,"","","BAJA").total());
        jdbc.update("UPDATE srtv_siem_evento SET fecha=CURRENT_TIMESTAMP-INTERVAL '11 minutes'");
        evento("multirol","LOGIN_EXITOSO","10.0.0.8");
        assertEquals(0,siem.alertas(24,0,"","CRITICA").total());
        assertEquals(4,siem.eventos(24,0,"","","BAJA").total());
        assertEquals(1,siem.eventos(24,0,"","","INFO").total());
    }

    @Test void error500AisladoEsMedioYRepetidoEscalaPorRutaYMetodo() throws Exception {
        mvc.perform(get("/api/prueba-error")).andExpect(status().isInternalServerError());
        assertEquals(1,siem.eventos(24,0,"ERROR_SERVIDOR","","MEDIA").total());
        assertEquals(0,siem.alertas(24,0,"").total());
        var otraRuta=new MockHttpServletRequest("GET","/api/otra");
        for(int i=0;i<4;i++) siem.registrar(otraRuta,"admin_siem","ERROR_SERVIDOR",500,"Prueba");
        var otroMetodo=new MockHttpServletRequest("POST","/api/prueba-error");
        for(int i=0;i<4;i++) siem.registrar(otroMetodo,"admin_siem","ERROR_SERVIDOR",500,"Prueba");
        assertEquals(0,siem.alertas(24,0,"").total());
        for(int i=0;i<4;i++) mvc.perform(get("/api/prueba-error")).andExpect(status().isInternalServerError());
        Alerta alerta=siem.alertas(24,0,"").contenido().getFirst();
        assertEquals("R8",alerta.regla()); assertEquals("ALTA",alerta.severidad());
        assertEquals(5,siem.evidencias(alerta.id()).size());
        assertEquals(1,siem.eventos(24,0,"ERROR_SERVIDOR","","ALTA").total());
        assertEquals(0,siem.alertas(24,0,"","CRITICA").total());
        mvc.perform(get("/api/siem/alertas?severidad=INVALIDA").header("Authorization",token("admin_siem")))
            .andExpect(status().isBadRequest());
    }

    @Test void configuracionRealConservaElJdbcDinamicoYSeparaLaConexionDelSiem() {
        try (var infra = new AnnotationConfigApplicationContext()) {
            Map<String,Object> props = new HashMap<>();
            props.put("spring.datasource.url",System.getenv("SIEM_TEST_DB_URL"));
            props.put("spring.datasource.username",System.getenv("SIEM_TEST_DB_USER"));
            props.put("spring.datasource.password",System.getenv("SIEM_TEST_DB_PASSWORD"));
            infra.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("siem-test",props));
            infra.register(DataSourceConfig.class); infra.refresh();
            JdbcTemplate principal = infra.getBean(JdbcTemplate.class);
            JdbcTemplate dedicado = infra.getBean("siemJdbcTemplate",JdbcTemplate.class);
            assertSame(infra.getBean("dataSource"),principal.getDataSource());
            assertNotSame(principal.getDataSource(),dedicado.getDataSource());
            try {
                UserDatabaseContext.setCredentials("credenciales-dinamicas-no-utilizables", "no-utilizar");
                assertEquals(1,dedicado.queryForObject("SELECT 1",Integer.class));
            } finally {
                UserDatabaseContext.clear();
                ((com.zaxxer.hikari.HikariDataSource)Objects.requireNonNull(dedicado.getDataSource())).close();
            }
        }
    }

    @Test void reinicializacionNoBorraEvidenciasYFallosDeCapturaSonVisibles() {
        evento("cuenta","CUENTA_INACTIVA","10.0.0.1");
        new SiemSchemaInitializer(jdbc).afterPropertiesSet();
        assertEquals(1,siem.resumen(24).eventos());
        assertEquals(1,siem.alertas(24,0,"").total());
        JdbcTemplate averiado = mock(JdbcTemplate.class);
        when(averiado.getDataSource()).thenReturn(mock(javax.sql.DataSource.class));
        var servicioAveriado = new SiemService(averiado, new SiemAccessService(averiado));
        assertDoesNotThrow(() -> servicioAveriado.registrar(new MockHttpServletRequest("POST","/api/prueba"),"usuario","OPERACION_API",200,"Prueba"));
        assertFalse(servicioAveriado.capturaSaludable());
    }
}
