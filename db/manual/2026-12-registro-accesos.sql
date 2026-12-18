-- Registro de accesos a la historia clínica — protección a nivel base de datos.
--
-- Se aplica A MANO en prod y en local, DESPUÉS de deployar el backend que crea la tabla
-- acceso_historia_clinica. Requiere las funciones de 2026-12-historia-clinica-inalterable.sql.
-- Es idempotente.
--
-- El registro solo admite INSERT: nadie puede modificar ni borrar un acceso registrado.

DROP TRIGGER IF EXISTS hc_acceso_no_borrar ON acceso_historia_clinica;
CREATE TRIGGER hc_acceso_no_borrar BEFORE DELETE ON acceso_historia_clinica
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_borrado();

DROP TRIGGER IF EXISTS hc_acceso_no_modificar ON acceso_historia_clinica;
CREATE TRIGGER hc_acceso_no_modificar BEFORE UPDATE ON acceso_historia_clinica
    FOR EACH ROW EXECUTE FUNCTION hc_bloquear_modificacion();

-- ── Accesos de administración ───────────────────────────────────────────────
-- La app registra sola los accesos que pasan por ella. Cuando alguien consulta datos de pacientes
-- DIRECTO en la base (mantenimiento, soporte), registrarlo a mano, un INSERT por paciente:
--
--   INSERT INTO acceso_historia_clinica (fecha, profesional_id, autor, paciente_id, accion, detalle, ip)
--   VALUES (now() AT TIME ZONE 'America/Argentina/Buenos_Aires', NULL, 'Administrador HolaDoc',
--           <paciente_id>, 'ACCESO_ADMIN', '<motivo, ej. soporte pedido por el profesional>', NULL);
