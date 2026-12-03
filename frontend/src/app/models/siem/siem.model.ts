export interface SiemEvento {
  id: number;
  fecha: string;
  fuente: string;
  tipo: string;
  severidad: string;
  usuario: string;
  ip: string;
  metodo: string;
  ruta: string;
  estadoHttp: number;
  detalle: string;
  privilegiado: boolean;
}
export type SiemEstado = 'ABIERTA' | 'INCIDENTE' | 'DESCARTADA';
export interface SiemAlerta {
  id: number;
  regla: string;
  entidad: string;
  titulo: string;
  severidad: string;
  estado: SiemEstado;
  primeraFecha: string;
  ultimaFecha: string;
  nota: string;
  analista: string;
  version: number;
  evidencias: number;
}
export interface SiemRegla {
  id: string;
  nombre: string;
  severidad: string;
  descripcion: string;
}
export interface SiemPagina<T> {
  contenido: T[];
  total: number;
  pagina: number;
  tamano: number;
}
export interface SiemResumen {
  eventos: number;
  fallosLogin: number;
  accesosDenegados: number;
  alertasAbiertas: number;
  incidentes: number;
  alertasCriticas: number;
  actualizado: string;
  alcance: string;
}
