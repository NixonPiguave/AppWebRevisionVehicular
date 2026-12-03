package com.revisionvehicular.backend.controllers.siem;

import com.revisionvehicular.backend.dtos.siem.SiemDTO.*;
import com.revisionvehicular.backend.service.siem.SiemService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/siem")
public class SiemController {
    private final SiemService siem;
    public SiemController(SiemService siem) { this.siem = siem; }

    @GetMapping("/acceso")
    public Map<String, Boolean> acceso() { return Map.of("administrador", true); }
    @GetMapping("/resumen")
    public Map<String, Object> resumen(@RequestParam(defaultValue = "24") int horas) {
        return Map.of("datos", siem.resumen(horas), "capturaSaludable", siem.capturaSaludable());
    }
    @GetMapping("/reglas")
    public List<Regla> reglas() { return SiemService.REGLAS; }
    @GetMapping("/eventos")
    public Pagina<Evento> eventos(@RequestParam(defaultValue = "24") int horas,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "") String busqueda,
            @RequestParam(defaultValue = "") String fuente, @RequestParam(defaultValue = "") String severidad) {
        return siem.eventos(horas, pagina, busqueda, fuente, severidad);
    }
    @GetMapping("/alertas")
    public Pagina<Alerta> alertas(@RequestParam(defaultValue = "24") int horas,
            @RequestParam(defaultValue = "0") int pagina, @RequestParam(defaultValue = "") String estado,
            @RequestParam(defaultValue = "") String severidad) {
        return siem.alertas(horas, pagina, estado, severidad);
    }
    @GetMapping("/alertas/{id}/evidencias")
    public List<Evento> evidencias(@PathVariable long id) { return siem.evidencias(id); }
    @PatchMapping("/alertas/{id}")
    public ResponseEntity<Void> triaje(@PathVariable long id, @Valid @RequestBody Triaje body, Authentication auth) {
        siem.triaje(id, body, auth.getName());
        return ResponseEntity.noContent().build();
    }
}
