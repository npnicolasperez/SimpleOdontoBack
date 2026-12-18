package com.simpleodonto.historiaclinica.acceso;

public enum AccionAcceso {
    /** Abrió la historia clínica (ficha del paciente). Se agrupa: una vez cada 30 min por paciente. */
    VER_HISTORIA,
    /** Abrió un estudio. Se agrupa igual que VER_HISTORIA. */
    VER_ESTUDIO,
    DESCARGAR_ADJUNTO,
    DESCARGAR_PDF,
    /** Exportó todas las historias clínicas (una fila por paciente incluido en el ZIP). */
    EXPORTAR_TODAS,
    /** Acceso directo a la base por mantenimiento (se carga a mano, ver db/manual). */
    ACCESO_ADMIN;

    boolean esVista() {
        return this == VER_HISTORIA || this == VER_ESTUDIO;
    }
}
