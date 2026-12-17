package com.simpleodonto.historiaclinica;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Prepara imágenes para el PDF de la historia clínica: las achica (para que el PDF no pese decenas de
 * MB), aplana la transparencia sobre blanco y, en los estudios, dibuja los trazos del editor (puntos,
 * líneas, ángulos, longitudes, círculos, rectángulos).
 *
 * Los trazos se guardan normalizados (0..1 relativo al ancho/alto de la imagen) — ver
 * normalizarTrazos() en App.jsx — y los grosores/colores replican redibujar() del editor.
 */
final class ImagenesPdf {

    private static final int   MAX_LADO     = 1400;
    private static final float CALIDAD_JPEG = 0.8f;

    private static final Color COLOR_PUNTO  = Color.decode("#ff3333");
    private static final Color COLOR_LINEA  = Color.decode("#2563eb");
    private static final Color COLOR_ANGULO = Color.WHITE;
    private static final Map<Integer, Double> RADIOS_PUNTO   = Map.of(1, 1.0, 2, 2.0, 3, 4.0);
    private static final Map<Integer, Double> GROSORES_LINEA = Map.of(1, 0.75, 2, 1.5, 3, 3.0);

    private ImagenesPdf() {}

    /** Imagen adjunta lista para el PDF (JPEG), o null si no se puede decodificar (ej. HEIC). */
    static byte[] preparar(byte[] original) {
        BufferedImage img = leer(original);
        return img == null ? null : jpeg(img);
    }

    /** Imagen de estudio con sus trazos dibujados, o null si no se puede decodificar. */
    static byte[] prepararEstudio(byte[] original, List<Map<String, Object>> trazos) {
        BufferedImage img = leer(original);
        if (img == null) return null;
        if (trazos != null && !trazos.isEmpty()) dibujarTrazos(img, trazos);
        return jpeg(img);
    }

    /** Decodifica, achica a MAX_LADO y aplana sobre fondo blanco (RGB, sin alfa). */
    private static BufferedImage leer(byte[] bytes) {
        try {
            BufferedImage src = ImageIO.read(new ByteArrayInputStream(bytes));
            if (src == null) return null;
            double f = Math.min(1.0, (double) MAX_LADO / Math.max(src.getWidth(), src.getHeight()));
            int w = Math.max(1, (int) Math.round(src.getWidth() * f));
            int h = Math.max(1, (int) Math.round(src.getHeight() * f));
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
            g.drawImage(src, 0, 0, w, h, null);
            g.dispose();
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] jpeg(BufferedImage img) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream();
             ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(CALIDAD_JPEG);
            writer.setOutput(ios);
            writer.write(null, new IIOImage(img, null, null), param);
            writer.dispose();
            ios.flush();
            return out.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    // ── Trazos ──────────────────────────────────────────────────────────────

    private static void dibujarTrazos(BufferedImage img, List<Map<String, Object>> trazos) {
        int w = img.getWidth(), h = img.getHeight();
        // El editor dibuja en un canvas de ~1000px de ancho; escalamos grosores y textos en proporción.
        double k = Math.max(1.0, w / 1000.0);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, (int) Math.round(13 * k)));
        int nLong = 0;
        for (Map<String, Object> t : trazos) {
            String tipo = String.valueOf(t.get("tipo"));
            try {
                switch (tipo) {
                    case "punto" -> {
                        g.setColor(color(t, COLOR_PUNTO));
                        double r = RADIOS_PUNTO.getOrDefault(entero(t.get("grosor"), 1), 2.0) * k * 1.5;
                        g.fill(new Ellipse2D.Double(num(t, "x") * w - r, num(t, "y") * h - r, 2 * r, 2 * r));
                    }
                    case "linea" -> {
                        g.setColor(color(t, COLOR_LINEA));
                        g.setStroke(new BasicStroke((float) (GROSORES_LINEA.getOrDefault(entero(t.get("grosor"), 1), 0.75) * k * 1.5)));
                        double x1 = num(t, "x1") * w, y1 = num(t, "y1") * h, x2 = num(t, "x2") * w, y2 = num(t, "y2") * h;
                        g.draw(new Line2D.Double(x1, y1, x2, y2));
                        double r = 3 * k;
                        g.fill(new Ellipse2D.Double(x1 - r, y1 - r, 2 * r, 2 * r));
                        g.fill(new Ellipse2D.Double(x2 - r, y2 - r, 2 * r, 2 * r));
                    }
                    case "longitud" -> {
                        nLong++;
                        double x1 = num(t, "x1") * w, y1 = num(t, "y1") * h, x2 = num(t, "x2") * w, y2 = num(t, "y2") * h;
                        double len = Math.hypot(x2 - x1, y2 - y1);
                        if (len == 0) continue;
                        double nx = -(y2 - y1) / len, ny = (x2 - x1) / len, tick = 7 * k;
                        g.setColor(Color.WHITE);
                        g.setStroke(new BasicStroke((float) (2 * k)));
                        g.draw(new Line2D.Double(x1 + nx * tick, y1 + ny * tick, x1 - nx * tick, y1 - ny * tick));
                        g.draw(new Line2D.Double(x2 + nx * tick, y2 + ny * tick, x2 - nx * tick, y2 - ny * tick));
                        etiqueta(g, String.format(Locale.US, "L%d: %.1f mm", nLong, num(t, "mm")),
                                (x1 + x2) / 2 + nx * 22 * k, (y1 + y2) / 2 + ny * 22 * k, k);
                    }
                    case "angulo" -> {
                        g.setColor(COLOR_ANGULO);
                        g.setStroke(new BasicStroke((float) (2 * k)));
                        double vx = num(t, "vx") * w, vy = num(t, "vy") * h;
                        double ax1 = num(t, "ax1") * w, ay1 = num(t, "ay1") * h, ax2 = num(t, "ax2") * w, ay2 = num(t, "ay2") * h;
                        g.draw(new Line2D.Double(vx, vy, ax1, ay1));
                        g.draw(new Line2D.Double(vx, vy, ax2, ay2));
                        double midA = arco(g, vx, vy, Math.atan2(ay1 - vy, ax1 - vx), Math.atan2(ay2 - vy, ax2 - vx), 28 * k);
                        etiqueta(g, grados(t), vx + 63 * k * Math.cos(midA), vy + 63 * k * Math.sin(midA), k);
                    }
                    case "angulo-lineas" -> {
                        g.setColor(COLOR_ANGULO);
                        g.setStroke(new BasicStroke((float) (2 * k)));
                        double ix = num(t, "ix") * w, iy = num(t, "iy") * h;
                        double fa1 = hacia(ix, iy, num(t, "a1"), num(t, "mid1x") * w, num(t, "mid1y") * h);
                        double fa2 = hacia(ix, iy, num(t, "a2"), num(t, "mid2x") * w, num(t, "mid2y") * h);
                        double r = 4 * k;
                        g.fill(new Ellipse2D.Double(ix - r, iy - r, 2 * r, 2 * r));
                        double midA = arco(g, ix, iy, fa1, fa2, 28 * k);
                        etiqueta(g, grados(t), ix + 63 * k * Math.cos(midA), iy + 63 * k * Math.sin(midA), k);
                    }
                    case "circulo" -> {
                        g.setColor(color(t, COLOR_LINEA));
                        g.setStroke(new BasicStroke((float) (GROSORES_LINEA.getOrDefault(entero(t.get("grosor"), 1), 0.75) * k * 1.5)));
                        double cx = num(t, "cx") * w, cy = num(t, "cy") * h, r = num(t, "rx") * w;
                        g.draw(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
                    }
                    case "cuadrado" -> {
                        g.setColor(color(t, COLOR_LINEA));
                        g.setStroke(new BasicStroke((float) (GROSORES_LINEA.getOrDefault(entero(t.get("grosor"), 1), 0.75) * k * 1.5)));
                        double x1 = num(t, "x1") * w, y1 = num(t, "y1") * h, x2 = num(t, "x2") * w, y2 = num(t, "y2") * h;
                        g.drawRect((int) Math.min(x1, x2), (int) Math.min(y1, y2), (int) Math.abs(x2 - x1), (int) Math.abs(y2 - y1));
                    }
                    default -> { /* tipo desconocido: se ignora */ }
                }
            } catch (RuntimeException ignored) {
                // Un trazo con datos incompletos no debe impedir generar el PDF.
            }
        }
        g.dispose();
    }

    /** Dibuja el arco del ángulo (el lado más corto) y devuelve el ángulo de la bisectriz. */
    private static double arco(Graphics2D g, double cx, double cy, double a1, double a2, double r) {
        double diff = a2 - a1;
        if (diff > Math.PI) diff -= 2 * Math.PI;
        if (diff < -Math.PI) diff += 2 * Math.PI;
        // Arc2D usa grados y sentido antihorario con el eje Y hacia arriba: se invierten los signos.
        g.draw(new Arc2D.Double(cx - r, cy - r, 2 * r, 2 * r, -Math.toDegrees(a1), -Math.toDegrees(diff), Arc2D.OPEN));
        return a1 + diff / 2;
    }

    /** Misma lógica que anguloHaciaLinea() del front: orienta el brazo hacia la línea seleccionada. */
    private static double hacia(double ix, double iy, double a, double midx, double midy) {
        double d1 = Math.hypot(midx - (ix + 50 * Math.cos(a)), midy - (iy + 50 * Math.sin(a)));
        double d2 = Math.hypot(midx - (ix + 50 * Math.cos(a + Math.PI)), midy - (iy + 50 * Math.sin(a + Math.PI)));
        return d1 <= d2 ? a : a + Math.PI;
    }

    private static void etiqueta(Graphics2D g, String texto, double cx, double cy, double k) {
        FontMetrics fm = g.getFontMetrics();
        double pw = fm.stringWidth(texto) + 12 * k, ph = fm.getHeight() + 4 * k;
        double x = cx - pw / 2, y = cy - ph / 2;
        g.setColor(new Color(0, 0, 0, 200));
        g.fill(new RoundRectangle2D.Double(x, y, pw, ph, 8 * k, 8 * k));
        g.setColor(Color.WHITE);
        g.drawString(texto, (float) (x + 6 * k), (float) (y + 2 * k + fm.getAscent()));
    }

    private static String grados(Map<String, Object> t) {
        return String.format(Locale.US, "%.1f°", num(t, "grados"));
    }

    private static double num(Map<String, Object> t, String key) {
        Object v = t.get(key);
        if (v instanceof Number n) return n.doubleValue();
        if (v != null) return Double.parseDouble(v.toString());
        throw new IllegalArgumentException("Falta " + key);
    }

    private static int entero(Object v, int def) {
        if (v instanceof Number n) return n.intValue();
        try { return v != null ? Integer.parseInt(v.toString()) : def; } catch (NumberFormatException e) { return def; }
    }

    private static Color color(Map<String, Object> t, Color def) {
        Object c = t.get("color");
        try { return c != null ? Color.decode(c.toString()) : def; } catch (NumberFormatException e) { return def; }
    }
}
