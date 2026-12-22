-- Firma del paciente: lo firmado no se modifica + notas aclaratorias inalterables.
--
-- Se aplica A MANO (ddl-auto=update no crea triggers) en prod y en local, DESPUÉS de deployar el
-- backend que crea la tabla consulta_nota. Requiere que ya esté aplicado
-- 2026-12-historia-clinica-inalterable.sql (usa sus funciones hc_bloquear_*). Es idempotente.
--
-- Qué garantiza, aunque haya un bug en la app o alguien opere directo sobre la base:
--   * Una vez firmada, la firma no se puede cambiar ni quitar.
--   * Lo que vio y firmó el paciente (fecha, motivo, descripción y monto) no se puede modificar.
--     Excepción: si se firmó SIN monto (pendiente sin monto / coseguro vacío) el monto se puede cargar después.
--     Lo administrativo (consultorio, forma de pago, obra social) sí, porque no forma parte de lo firmado.
--   * Las notas aclaratorias no se pueden modificar ni borrar.
--
-- Mantenimiento excepcional: ver la nota de session_replication_role en el otro archivo.

CREATE OR REPLACE FUNCTION hc_consulta_proteger_firmada() RETURNS trigger AS $$
BEGIN
    IF OLD.firma_png IS NOT NULL AND (
           NEW.firma_png   IS DISTINCT FROM OLD.firma_png
        OR NEW.firma_fecha IS DISTINCT FROM OLD.firma_fecha
        OR NEW.fecha       IS DISTINCT FROM OLD.fecha
        OR NEW.motivo      IS DISTINCT FROM OLD.motivo
        OR NEW.descripcion IS DISTINCT FROM OLD.descripcion
        OR (OLD.monto IS NOT NULL AND NEW.monto IS DISTINCT FROM OLD.monto)) THEN
        RAISE EXCEPTION 'Historia clínica inalterable: la consulta % está firmada por el paciente y lo firmado no se puede modificar', OLD.id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS hc_consulta_firmada ON consulta;
CREATE TRIGGER hc_consulta_firmada BEFORE UPDATE ON consulta
    FOR EACH ROW EXECUTE FUNCTION hc_consulta_proteger_firmada();

DROP TRIGGER IF EXISTS hc_nota_no_borrar ON consulta_nota;
CREATE TRIGGER hc_nota_no_borrar BEFORE DELETE ON consulta_nota
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_borrado();

DROP TRIGGER IF EXISTS hc_nota_no_modificar ON consulta_nota;
CREATE TRIGGER hc_nota_no_modificar BEFORE UPDATE ON consulta_nota
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_modificacion();
