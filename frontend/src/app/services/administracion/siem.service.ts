import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import {
  SiemAlerta,
  SiemEstado,
  SiemEvento,
  SiemPagina,
  SiemRegla,
  SiemResumen,
} from '../../models/siem/siem.model';

@Injectable({ providedIn: 'root' })
export class SiemService {
  private http = inject(HttpClient);
  private api = 'http://localhost:8080/api/siem';

  acceso() {
    return this.http.get<{ administrador: boolean }>(`${this.api}/acceso`);
  }
  resumen(horas: number) {
    return this.http.get<{ datos: SiemResumen; capturaSaludable: boolean }>(`${this.api}/resumen`, {
      params: { horas },
    });
  }
  reglas() {
    return this.http.get<SiemRegla[]>(`${this.api}/reglas`);
  }
  eventos(horas: number, pagina: number, busqueda: string, fuente: string, severidad: string) {
    const params = new HttpParams()
      .set('horas', horas)
      .set('pagina', pagina)
      .set('busqueda', busqueda)
      .set('fuente', fuente)
      .set('severidad', severidad);
    return this.http.get<SiemPagina<SiemEvento>>(`${this.api}/eventos`, { params });
  }
  alertas(horas: number, pagina: number, estado: string, severidad: string) {
    return this.http.get<SiemPagina<SiemAlerta>>(`${this.api}/alertas`, {
      params: { horas, pagina, estado, severidad },
    });
  }
  evidencias(id: number) {
    return this.http.get<SiemEvento[]>(`${this.api}/alertas/${id}/evidencias`);
  }
  triaje(alerta: SiemAlerta, estado: SiemEstado, nota: string) {
    return this.http.patch<void>(`${this.api}/alertas/${alerta.id}`, {
      estado,
      nota,
      version: alerta.version,
    });
  }
}
