-- Historia clínica inalterable (Ley 26.529, art. 13) — protecciones a nivel base de datos.
--
-- Se aplica A MANO (ddl-auto=update no crea triggers) en prod y en local, DESPUÉS de deployar el
-- backend que crea la tabla consulta_cambio y las columnas consulta.anulada_en / motivo_anulacion
-- y consulta_archivo.quitado_en. Es idempotente: se puede correr más de una vez.
--
-- Qué garantiza, aunque haya un bug en la app o alguien opere directo sobre la base:
--   * No se pueden borrar consultas, adjuntos ni registros del historial de cambios.
--   * El historial de cambios (consulta_cambio) no se puede modificar.
--   * Una consulta anulada no se puede "desanular" ni cambiar su contenido clínico.
--   * Un adjunto quitado no se puede "desquitar", y el contenido de un adjunto no se puede cambiar.
--
-- Mantenimiento excepcional (ej. borrar datos de prueba): un superusuario puede saltear los
-- triggers solo en su sesión con  SET session_replication_role = replica;  (y volver con
-- SET session_replication_role = origin;). Nunca hacerlo sobre datos reales de pacientes.

CREATE OR REPLACE FUNCTION hc_bloquear_borrado() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Historia clínica inalterable: no se permite borrar registros de %', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION hc_bloquear_modificacion() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'Historia clínica inalterable: no se permite modificar registros de %', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION hc_consulta_proteger_anulada() RETURNS trigger AS $$
BEGIN
    IF OLD.anulada_en IS NOT NULL AND (
           NEW.anulada_en       IS DISTINCT FROM OLD.anulada_en
        OR NEW.motivo_anulacion IS DISTINCT FROM OLD.motivo_anulacion
        OR NEW.fecha            IS DISTINCT FROM OLD.fecha
        OR NEW.motivo           IS DISTINCT FROM OLD.motivo
        OR NEW.descripcion      IS DISTINCT FROM OLD.descripcion) THEN
        RAISE EXCEPTION 'Historia clínica inalterable: la consulta % está anulada y no se puede modificar', OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE FUNCTION hc_archivo_proteger() RETURNS trigger AS $$
BEGIN
    IF NEW.data IS DISTINCT FROM OLD.data THEN
        RAISE EXCEPTION 'Historia clínica inalterable: no se permite cambiar el contenido del adjunto %', OLD.id;
    END IF;
    IF OLD.quitado_en IS NOT NULL AND NEW.quitado_en IS DISTINCT FROM OLD.quitado_en THEN
        RAISE EXCEPTION 'Historia clínica inalterable: el adjunto % ya fue quitado', OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS hc_consulta_no_borrar ON consulta;
CREATE TRIGGER hc_consulta_no_borrar BEFORE DELETE ON consulta
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_borrado();

DROP TRIGGER IF EXISTS hc_consulta_anulada ON consulta;
CREATE TRIGGER hc_consulta_anulada BEFORE UPDATE ON consulta
    FOR EACH ROW EXECUTE FUNCTION hc_consulta_proteger_anulada();

DROP TRIGGER IF EXISTS hc_archivo_no_borrar ON consulta_archivo;
CREATE TRIGGER hc_archivo_no_borrar BEFORE DELETE ON consulta_archivo
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_borrado();

DROP TRIGGER IF EXISTS hc_archivo_proteger ON consulta_archivo;
CREATE TRIGGER hc_archivo_proteger BEFORE UPDATE ON consulta_archivo
    FOR EACH ROW EXECUTE FUNCTION hc_archivo_proteger();

DROP TRIGGER IF EXISTS hc_cambio_no_borrar ON consulta_cambio;
CREATE TRIGGER hc_cambio_no_borrar BEFORE DELETE ON consulta_cambio
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_borrado();

DROP TRIGGER IF EXISTS hc_cambio_no_modificar ON consulta_cambio;
CREATE TRIGGER hc_cambio_no_modificar BEFORE UPDATE ON consulta_cambio
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_modificacion();
