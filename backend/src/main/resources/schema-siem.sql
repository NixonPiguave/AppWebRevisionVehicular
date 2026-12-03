CREATE TABLE IF NOT EXISTS srtv_siem_evento (
    id BIGSERIAL PRIMARY KEY,
    fecha TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    fuente VARCHAR(30) NOT NULL,
    tipo VARCHAR(50) NOT NULL,
    severidad VARCHAR(12) NOT NULL,
    usuario VARCHAR(100) NOT NULL,
    ip VARCHAR(64) NOT NULL,
    metodo VARCHAR(10) NOT NULL,
    ruta VARCHAR(300) NOT NULL,
    estado_http INTEGER NOT NULL,
    detalle VARCHAR(1000) NOT NULL
);
ALTER TABLE srtv_siem_evento ADD COLUMN IF NOT EXISTS privilegiado BOOLEAN NOT NULL DEFAULT FALSE;
CREATE INDEX IF NOT EXISTS idx_siem_evento_fecha ON srtv_siem_evento(fecha DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_siem_evento_usuario ON srtv_siem_evento(usuario, tipo, fecha);
CREATE INDEX IF NOT EXISTS idx_siem_evento_ip ON srtv_siem_evento(ip, tipo, fecha);
CREATE INDEX IF NOT EXISTS idx_siem_evento_operacion ON srtv_siem_evento(ruta, metodo, tipo, fecha);
CREATE TABLE IF NOT EXISTS srtv_siem_alerta (
    id BIGSERIAL PRIMARY KEY,
    regla VARCHAR(20) NOT NULL,
    entidad VARCHAR(120) NOT NULL,
    ventana BIGINT NOT NULL,
    titulo VARCHAR(200) NOT NULL,
    severidad VARCHAR(12) NOT NULL,
    estado VARCHAR(20) NOT NULL DEFAULT 'ABIERTA'
        CHECK (estado IN ('ABIERTA', 'INCIDENTE', 'DESCARTADA')),
    primera_fecha TIMESTAMPTZ NOT NULL,
    ultima_fecha TIMESTAMPTZ NOT NULL,
    nota VARCHAR(1000) NOT NULL DEFAULT '',
    analista VARCHAR(100) NOT NULL DEFAULT '',
    version INTEGER NOT NULL DEFAULT 0,
    UNIQUE(regla, entidad, ventana)
);
CREATE INDEX IF NOT EXISTS idx_siem_alerta_fecha ON srtv_siem_alerta(ultima_fecha DESC);
CREATE TABLE IF NOT EXISTS srtv_siem_evidencia (
    alerta_id BIGINT NOT NULL REFERENCES srtv_siem_alerta(id),
    evento_id BIGINT NOT NULL REFERENCES srtv_siem_evento(id),
    PRIMARY KEY(alerta_id, evento_id)
);
