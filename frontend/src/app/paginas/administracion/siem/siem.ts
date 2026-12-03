import { Component, DestroyRef, OnInit, ChangeDetectorRef, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatIconModule } from '@angular/material/icon';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, switchMap, forkJoin, merge, of, timer } from 'rxjs';
import { SiemService } from '../../../services/administracion/siem.service';
import {
  SiemAlerta,
  SiemEstado,
  SiemEvento,
  SiemPagina,
  SiemRegla,
  SiemResumen,
} from '../../../models/siem/siem.model';

@Component({
  selector: 'app-siem',
  standalone: true,
  imports: [CommonModule, FormsModule, MatIconModule],
  templateUrl: './siem.html',
  styleUrl: './siem.css',
})
export class SiemComponent implements OnInit {
  private api = inject(SiemService);
  private destroyRef = inject(DestroyRef);
  private cdr = inject(ChangeDetectorRef);
  private refresh = new Subject<void>();
  resumen: SiemResumen | null = null;
  capturaSaludable = true;
  eventos: SiemPagina<SiemEvento> = { contenido: [], total: 0, pagina: 0, tamano: 50 };
  alertas: SiemPagina<SiemAlerta> = { contenido: [], total: 0, pagina: 0, tamano: 50 };
  reglas: SiemRegla[] = [];
  seleccionada: SiemAlerta | null = null;
  evidencias: SiemEvento[] = [];
  horas = 24;
  paginaEventos = 0;
  paginaAlertas = 0;
  busqueda = '';
  fuente = '';
  severidad = '';
  estadoFiltro = '';
  severidadAlertas = '';
  estadoTriaje: SiemEstado = 'ABIERTA';
  nota = '';
  tab: 'alertas' | 'reglas' = 'alertas';
  cargando = true;
  guardando = false;
  cargandoEvidencias = false;
  error = '';
  errorDetalle = '';
  mensaje = '';

  ngOnInit(): void {
    // catchError dentro del sondeo permite recuperarse automáticamente tras un fallo temporal.
    merge(timer(0, 10000), this.refresh)
      .pipe(
        switchMap(() => {
          this.cargando = true;
          return forkJoin({
            resumen: this.api.resumen(this.horas),
            eventos: this.api.eventos(
              this.horas,
              this.paginaEventos,
              this.busqueda,
              this.fuente,
              this.severidad,
            ),
            alertas: this.api.alertas(
              this.horas,
              this.paginaAlertas,
              this.estadoFiltro,
              this.severidadAlertas,
            ),
            reglas: this.api.reglas(),
          }).pipe(catchError(() => of(null)));
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((data) => {
        this.cargando = false;
        if (data) {
          this.resumen = data.resumen.datos;
          this.capturaSaludable = data.resumen.capturaSaludable;
          this.eventos = data.eventos;
          this.alertas = data.alertas;
          this.reglas = data.reglas;
          this.error = '';
        } else
          this.error =
            'No se pudo actualizar el SIEM. Los datos visibles pueden estar desactualizados. Se reintentará automáticamente.';
        this.cdr.markForCheck();
      });
  }

  actualizar(): void {
    this.refresh.next();
  }
  filtrar(): void {
    this.paginaEventos = 0;
    this.paginaAlertas = 0;
    this.actualizar();
  }
  pagina(tipo: 'eventos' | 'alertas', delta: number): void {
    if (tipo === 'eventos') this.paginaEventos += delta;
    else this.paginaAlertas += delta;
    this.actualizar();
  }
  seleccionar(alerta: SiemAlerta): void {
    this.seleccionada = alerta;
    this.estadoTriaje = alerta.estado;
    this.nota = alerta.nota;
    this.errorDetalle = '';
    this.mensaje = '';
    this.evidencias = [];
    this.cargandoEvidencias = true;
    this.api
      .evidencias(alerta.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (data) => {
          if (this.seleccionada?.id !== alerta.id) return;
          this.evidencias = data;
          this.cargandoEvidencias = false;
          this.cdr.markForCheck();
        },
        error: () => {
          if (this.seleccionada?.id !== alerta.id) return;
          this.errorDetalle = 'No se pudieron cargar las evidencias.';
          this.cargandoEvidencias = false;
          this.cdr.markForCheck();
        },
      });
  }
  guardar(): void {
    if (!this.seleccionada || !this.nota.trim() || this.guardando) return;
    const alerta = this.seleccionada;
    this.guardando = true;
    this.errorDetalle = '';
    this.mensaje = '';
    this.api
      .triaje(alerta, this.estadoTriaje, this.nota.trim())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          alerta.version++;
          alerta.estado = this.estadoTriaje;
          alerta.nota = this.nota.trim();
          this.guardando = false;
          this.mensaje = 'Clasificación guardada y registrada en la auditoría del SIEM.';
          this.actualizar();
          this.cdr.markForCheck();
        },
        error: (err) => {
          this.guardando = false;
          this.errorDetalle =
            err.status === 409
              ? 'Otro administrador modificó la alerta. Actualice y vuelva a seleccionarla.'
              : 'No se pudo guardar la clasificación.';
          this.cdr.markForCheck();
        },
      });
  }
  descripcionRegla(id: string): string {
    return this.reglas.find((r) => r.id === id)?.descripcion ?? '';
  }
  etiquetaSeveridad(nivel: string): string {
    return nivel === 'CRITICA' ? 'CRÍTICA' : nivel;
  }
}
