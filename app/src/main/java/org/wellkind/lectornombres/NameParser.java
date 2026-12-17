package org.wellkind.lectornombres;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saca nombres del texto que lee la cámara.
 * Solo devuelve nombres: nunca guarda el CUI ni otros datos del DPI.
 */
public final class NameParser {

    private NameParser() {}

    private static final Pattern LABEL_NOMBRE =
            Pattern.compile("^\\s*(NOMBRES?|NAMES?|NOMBRE\\s*/\\s*NAME)\\b[\\s:/.\\-]*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LABEL_APELLIDO =
            Pattern.compile("^\\s*(APELLIDOS?|SURNAMES?|APELLIDO\\s*/\\s*SURNAME)\\b[\\s:/.\\-]*(.*)$", Pattern.CASE_INSENSITIVE);
    // Línea de la zona MRZ con el nombre: APELLIDO1<APELLIDO2<<NOMBRE1<NOMBRE2<<<<
    private static final Pattern MRZ_NAME =
            Pattern.compile("^([A-Z]+(?:<[A-Z]+)*)<<([A-Z]+(?:<[A-Z]+)*)<*$");

    /** Palabras que aparecen en el DPI o en encabezados de listas y no son nombres. */
    private static final String[] PALABRAS_NO_NOMBRE = {
            "REPUBLICA", "GUATEMALA", "DOCUMENTO", "PERSONAL", "IDENTIFICACION", "RENAP",
            "NOMBRE", "NOMBRES", "APELLIDO", "APELLIDOS", "NAME", "SURNAME", "NACIONALIDAD",
            "NACIMIENTO", "FECHA", "SEXO", "LUGAR", "EMISION", "VENCE", "VENCIMIENTO",
            "CUI", "DPI", "FIRMA", "COMUNIDAD", "MUNICIPIO", "DEPARTAMENTO", "LISTADO",
            "LISTA", "TELEFONO", "ASISTENCIA", "PARTICIPANTES", "BENEFICIARIOS", "NO.",
            "GTM", "GUATEMALTECO", "GUATEMALTECA", "MASCULINO", "FEMENINO", "VECINDAD",
            "ESTADO", "CIVIL", "SOLTERO", "SOLTERA", "CASADO", "CASADA", "TOTAL", "FECHA:"
    };

    /** Busca el nombre completo (nombres + apellidos) en el texto leído de un DPI. Devuelve null si no lo encuentra. */
    public static String fromDpi(List<String> lines) {
        String nombres = null, apellidos = null;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            Matcher mn = LABEL_NOMBRE.matcher(l);
            Matcher ma = LABEL_APELLIDO.matcher(l);
            if (nombres == null && mn.matches()) {
                nombres = valueAfterLabel(mn.group(2), lines, i);
            } else if (apellidos == null && ma.matches()) {
                apellidos = valueAfterLabel(ma.group(2), lines, i);
            }
        }
        if (nombres != null && apellidos != null) {
            return titleCase(nombres + " " + apellidos);
        }
        // Reverso del DPI: zona MRZ (sin tildes)
        for (String raw : lines) {
            String l = raw.replace(" ", "").replace('«', '<').toUpperCase(Locale.ROOT);
            if (l.length() < 8 || !l.contains("<<")) continue;
            if (l.matches(".*\\d.*")) continue; // las líneas con números no son la del nombre
            Matcher m = MRZ_NAME.matcher(l);
            if (m.matches()) {
                String ap = m.group(1).replace('<', ' ').trim();
                String no = m.group(2).replace('<', ' ').trim();
                if (!ap.isEmpty() && !no.isEmpty()) {
                    return titleCase(no + " " + ap);
                }
            }
        }
        if (nombres != null) return titleCase(nombres);
        return null;
    }

    private static String valueAfterLabel(String sameLine, List<String> lines, int i) {
        String v = cleanValue(sameLine);
        if (v != null) return v;
        for (int j = i + 1; j < Math.min(lines.size(), i + 3); j++) {
            String next = lines.get(j).trim();
            if (LABEL_NOMBRE.matcher(next).matches() || LABEL_APELLIDO.matcher(next).matches()) return null;
            v = cleanValue(next);
            if (v != null) return v;
        }
        return null;
    }

    /** Valor de un campo del DPI: puede ser una sola palabra ("DAMIÁN"). */
    static String cleanValue(String s) {
        if (s == null) return null;
        String t = s.replaceAll("\\s+", " ").trim();
        if (t.length() < 2 || t.length() > 60) return null;
        if (!t.matches("[\\p{L}' ]+")) return null;
        for (String w : t.split(" ")) {
            String plain = sinTildes(w).toUpperCase(Locale.ROOT);
            for (String bad : PALABRAS_NO_NOMBRE) if (plain.equals(bad)) return null;
        }
        return t;
    }

    // CUI: 13 dígitos, normalmente "1234 56789 0101"
    private static final Pattern CUI = Pattern.compile("(?<!\\d)(\\d{4})[\\s\\-]?(\\d{5})[\\s\\-]?(\\d{4})(?!\\d)");

    /** Busca el CUI en el texto del DPI. Prefiere uno que pase la verificación. */
    public static String findCui(List<String> lines) {
        String primero = null;
        List<String> textos = new ArrayList<>(lines);
        textos.add(String.join(" ", lines)); // por si quedó partido en dos líneas
        for (String raw : textos) {
            Matcher m = CUI.matcher(arreglarDigitos(raw));
            while (m.find()) {
                String c = m.group(1) + m.group(2) + m.group(3);
                if (cuiValido(c)) return c;
                if (primero == null) primero = c;
            }
        }
        return primero;
    }

    /** Corrige letras que la cámara confunde con números dentro de grupos de dígitos (O→0, I/l→1). */
    static String arreglarDigitos(String s) {
        StringBuilder sb = new StringBuilder(s);
        for (int i = 0; i < sb.length(); i++) {
            char ch = sb.charAt(i);
            boolean prevDig = i > 0 && Character.isDigit(sb.charAt(i - 1));
            boolean nextDig = i + 1 < sb.length() && Character.isDigit(sb.charAt(i + 1));
            if (prevDig && nextDig) {
                if (ch == 'O' || ch == 'o') sb.setCharAt(i, '0');
                else if (ch == 'I' || ch == 'l') sb.setCharAt(i, '1');
            }
        }
        return sb.toString();
    }

    /**
     * Verifica un CUI de Guatemala: dígito verificador (posición 9),
     * departamento (01–22) y municipio (no 00).
     */
    public static boolean cuiValido(String cui) {
        if (cui == null) return false;
        String c = cui.replaceAll("\\D", "");
        if (c.length() != 13) return false;
        int depto = Integer.parseInt(c.substring(9, 11));
        int muni = Integer.parseInt(c.substring(11, 13));
        if (depto < 1 || depto > 22 || muni < 1) return false;
        int total = 0;
        for (int i = 0; i < 8; i++) total += (c.charAt(i) - '0') * (i + 2);
        return total % 11 == (c.charAt(8) - '0');
    }

    /** "1234567890101" -> "1234 56789 0101" */
    public static String formatCui(String cui) {
        String c = cui == null ? "" : cui.replaceAll("\\D", "");
        if (c.length() != 13) return cui == null ? "" : cui.trim();
        return c.substring(0, 4) + " " + c.substring(4, 9) + " " + c.substring(9);
    }

    /** Personas leídas de una hoja: {nombre, cui}. El CUI se toma si está en la misma línea. */
    public static List<String[]> fromSheet(List<String> lines) {
        List<String[]> out = new ArrayList<>();
        LinkedHashSet<String> vistos = new LinkedHashSet<>();
        for (String raw : lines) {
            String fixed = arreglarDigitos(raw);
            String cui = "";
            Matcher m = CUI.matcher(fixed);
            if (m.find()) {
                cui = m.group(1) + m.group(2) + m.group(3);
                fixed = fixed.substring(0, m.start()) + " " + fixed.substring(m.end());
            }
            // Quita numeración al inicio: "1.", "12)", "3 -"
            String l = fixed.replaceFirst("^\\s*\\d{1,3}\\s*[.)\\-:]?\\s*", "");
            // Quita teléfonos o números al final: "Marta Sipac 5544-1234"
            l = l.replaceFirst("[\\s\\d\\-/]+$", "");
            String n = cleanName(l);
            if (n != null) {
                String nombre = titleCase(n);
                if (vistos.add(sinTildes(nombre).toLowerCase(Locale.ROOT))) out.add(new String[]{nombre, cui});
            }
        }
        return out;
    }

    /** Devuelve el texto limpio si parece un nombre (2 a 6 palabras, solo letras). */
    static String cleanName(String s) {
        if (s == null) return null;
        String t = s.replaceAll("[|_*•·]", " ").replaceAll("\\s+", " ").trim();
        t = t.replaceAll("[,;:.\\-]+$", "").trim();
        if (t.length() < 5 || t.length() > 60) return null;
        if (!t.matches("[\\p{L}' ]+")) return null; // sin números ni símbolos
        String[] words = t.split(" ");
        if (words.length < 2 || words.length > 6) return null;
        int real = 0;
        for (String w : words) {
            String plain = sinTildes(w).toUpperCase(Locale.ROOT);
            for (String bad : PALABRAS_NO_NOMBRE) {
                if (plain.equals(bad)) return null;
            }
            if (w.length() >= 2) real++;
        }
        return real >= 2 ? t : null;
    }

    static String sinTildes(String s) {
        return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** "DAMIÁN UJPAN" -> "Damián Ujpan"; respeta "de", "del", "la". */
    public static String titleCase(String s) {
        String[] words = s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.forLanguageTag("es")).split(" ");
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            boolean particle = i > 0 && (w.equals("de") || w.equals("del") || w.equals("la") || w.equals("los") || w.equals("las") || w.equals("y"));
            if (sb.length() > 0) sb.append(' ');
            sb.append(particle ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
        }
        return sb.toString();
    }
}
