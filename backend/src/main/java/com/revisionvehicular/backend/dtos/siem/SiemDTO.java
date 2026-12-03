package com.revisionvehicular.backend.dtos.siem;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Min;
import java.time.Instant;
import java.util.List;

public final class SiemDTO {
    private SiemDTO() {}

    public record Evento(long id, Instant fecha, String fuente, String tipo, String severidad,
                         String usuario, String ip, String metodo, String ruta, int estadoHttp, String detalle,
                         boolean privilegiado) {}
    public record Alerta(long id, String regla, String entidad, String titulo, String severidad,
                         String estado, Instant primeraFecha, Instant ultimaFecha,
                         String nota, String analista, int version, long evidencias) {}
    public record Regla(String id, String nombre, String severidad, String descripcion) {}
    public record Pagina<T>(List<T> contenido, long total, int pagina, int tamano) {}
    public record Resumen(long eventos, long fallosLogin, long accesosDenegados, long alertasAbiertas,
                          long incidentes, long alertasCriticas, Instant actualizado, String alcance) {}
    public record Triaje(@NotBlank @Pattern(regexp = "ABIERTA|INCIDENTE|DESCARTADA") String estado,
                          @NotBlank @Size(max = 1000) String nota, @Min(0) int version) {}
}
