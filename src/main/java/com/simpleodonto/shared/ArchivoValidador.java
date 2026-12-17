package com.simpleodonto.shared;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;

/**
 * Valida los archivos que sube el usuario antes de guardarlos: solo se aceptan tipos conocidos, y el
 * contenido real (los primeros bytes, "magic numbers") tiene que coincidir con el tipo declarado. Sin
 * esto se podía subir cualquier cosa (ej. un HTML declarado como imagen) y el backend lo devolvía
 * después con el content-type que mandó el cliente.
 */
public final class ArchivoValidador {

    /** Adjuntos de consulta: imágenes (incluye HEIC de iPhone) y PDF. */
    public static final Set<String> TIPOS_ADJUNTO = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/heif", "application/pdf");

    /** Estudios: solo formatos que el navegador puede dibujar en el canvas del editor. */
    public static final Set<String> TIPOS_ESTUDIO = Set.of("image/jpeg", "image/png", "image/webp");

    private ArchivoValidador() {}

    public static void validar(MultipartFile archivo, Set<String> permitidos, String mensajeTipoInvalido) throws IOException {
        if (archivo == null || archivo.isEmpty()) {
            throw new IllegalArgumentException("El archivo está vacío.");
        }
        String tipo = archivo.getContentType() == null ? "" : archivo.getContentType().toLowerCase();
        if (!permitidos.contains(tipo)) {
            throw new IllegalArgumentException(mensajeTipoInvalido);
        }
        byte[] cabecera;
        try (InputStream in = archivo.getInputStream()) {
            cabecera = in.readNBytes(16);
        }
        if (!contenidoCoincide(tipo, cabecera)) {
            throw new IllegalArgumentException("El contenido del archivo no corresponde a un " + tipo + " válido.");
        }
    }

    private static boolean contenidoCoincide(String tipo, byte[] b) {
        return switch (tipo) {
            case "image/jpeg"      -> empiezaCon(b, 0, 0xFF, 0xD8, 0xFF);
            case "image/png"       -> empiezaCon(b, 0, 0x89, 'P', 'N', 'G');
            case "image/gif"       -> ascii(b, 0, "GIF8");
            case "image/webp"      -> ascii(b, 0, "RIFF") && ascii(b, 8, "WEBP");
            case "application/pdf" -> ascii(b, 0, "%PDF");
            // HEIC/HEIF: caja ISO-BMFF "ftyp" en el byte 4 + marca heic/heix/heif/mif1/msf1.
            case "image/heic", "image/heif" -> ascii(b, 4, "ftyp")
                    && Set.of("heic", "heix", "hevc", "heif", "mif1", "msf1").contains(texto(b, 8, 4));
            default -> false;
        };
    }

    private static boolean empiezaCon(byte[] b, int offset, int... esperado) {
        if (b.length < offset + esperado.length) return false;
        for (int i = 0; i < esperado.length; i++) {
            if ((b[offset + i] & 0xFF) != esperado[i]) return false;
        }
        return true;
    }

    private static boolean ascii(byte[] b, int offset, String esperado) {
        return esperado.equals(texto(b, offset, esperado.length()));
    }

    private static String texto(byte[] b, int offset, int largo) {
        if (b.length < offset + largo) return "";
        return new String(Arrays.copyOfRange(b, offset, offset + largo), StandardCharsets.US_ASCII);
    }
}
