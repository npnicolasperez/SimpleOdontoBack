package com.simpleodonto.shared;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArchivoValidadorTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
    private static final byte[] PNG  = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};
    private static final byte[] PDF  = "%PDF-1.7\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] WEBP = "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HEIC = "\0\0\0\u0018ftypheic\0\0\0\0".getBytes(StandardCharsets.ISO_8859_1);
    private static final byte[] HTML = "<html><script>alert(1)</script>".getBytes(StandardCharsets.US_ASCII);

    private static MockMultipartFile archivo(String tipo, byte[] data) {
        return new MockMultipartFile("archivo", "x", tipo, data);
    }

    private static void valido(String tipo, byte[] data) {
        assertThatCode(() -> ArchivoValidador.validar(archivo(tipo, data), ArchivoValidador.TIPOS_ADJUNTO, "tipo"))
                .doesNotThrowAnyException();
    }

    @Test
    void aceptaTiposPermitidosConContenidoReal() {
        valido("image/jpeg", JPEG);
        valido("image/png", PNG);
        valido("application/pdf", PDF);
        valido("image/webp", WEBP);
        valido("image/heic", HEIC);
    }

    @Test
    void rechazaTipoNoPermitido() {
        assertThatThrownBy(() -> ArchivoValidador.validar(archivo("text/html", HTML), ArchivoValidador.TIPOS_ADJUNTO, "tipo no permitido"))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("tipo no permitido");
    }

    @Test
    void rechazaContenidoDisfrazado() {
        // HTML declarado como imagen: el tipo está permitido pero los bytes no son de un JPEG.
        assertThatThrownBy(() -> ArchivoValidador.validar(archivo("image/jpeg", HTML), ArchivoValidador.TIPOS_ADJUNTO, "tipo"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no corresponde");
        assertThatThrownBy(() -> ArchivoValidador.validar(archivo("application/pdf", PNG), ArchivoValidador.TIPOS_ADJUNTO, "tipo"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rechazaVacio() {
        assertThatThrownBy(() -> ArchivoValidador.validar(archivo("image/png", new byte[0]), ArchivoValidador.TIPOS_ADJUNTO, "tipo"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("vacío");
    }

    @Test
    void estudiosNoAceptanPdfNiHeic() {
        assertThatThrownBy(() -> ArchivoValidador.validar(archivo("application/pdf", PDF), ArchivoValidador.TIPOS_ESTUDIO, "solo imagen"))
                .hasMessage("solo imagen");
        assertThatThrownBy(() -> ArchivoValidador.validar(archivo("image/heic", HEIC), ArchivoValidador.TIPOS_ESTUDIO, "solo imagen"))
                .hasMessage("solo imagen");
    }
}
