package org.wellkind.lectornombres;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Saca nombres del texto que lee la cámara.
 * Solo devuelve nombres: nunca guarda el CUI ni otros datos del DPI.
 */
public final class NameParser {

    private NameParser() {}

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
            "ESTADO", "CIVIL", "SOLTERO", "SOLTERA", "CASADO", "CASADA", "TOTAL", "FECHA:",
            "NAMES", "SURNAMES", "GIVEN", "NATIONALITY", "SEX", "DATE", "BIRTH", "PLACE",
            "EXPIRY", "ISSUE", "SIGNATURE", "PERSONA", "REGISTRO", "NACIONAL", "LAS", "PERSONAS",
            "PRIMER", "SEGUNDO", "MUNICIPALIDAD"
    };

    private static final Set<String> ETIQ_NOMBRE = new HashSet<>(Arrays.asList(
            "NOMBRE", "NOMBRES", "NAME", "NAMES", "GIVEN"));
    private static final Set<String> ETIQ_APELLIDO = new HashSet<>(Arrays.asList(
            "APELLIDO", "APELLIDOS", "SURNAME", "SURNAMES"));

    /** Busca el nombre completo (nombres + apellidos) en el texto leído de un DPI. Devuelve null si no lo encuentra. */
    public static String fromDpi(List<String> lines) {
        String nombres = null, apellidos = null, segundo = null, casada = null;
        int idxNombres = -1;
        boolean hayEtiquetas = false;
        // Las etiquetas pueden salir juntas ("NOMBRE", "APELLIDO") y los valores después,
        // así que se guardan en fila y cada valor se asigna a la primera etiqueta pendiente.
        ArrayDeque<Character> pendientes = new ArrayDeque<>();
        int ultimaEtiqueta = -10;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            char tipo = tipoEtiqueta(raw);
            if (tipo != 0) {
                hayEtiquetas = true;
                ultimaEtiqueta = i;
                String v = cleanValue(quitarEtiqueta(raw, tipo));
                if (v != null) {
                    if (tipo == 'N' && nombres == null) { nombres = v; idxNombres = i; }
                    else if (tipo == 'A' && apellidos == null) apellidos = v;
                    else if (tipo == 'S' && segundo == null) segundo = v;
                    else if (tipo == 'C' && casada == null) casada = v;
                } else if (pendientes.isEmpty() || pendientes.peekLast() != tipo) {
                    // "Nombre" y "Name" en líneas separadas cuentan como una sola etiqueta
                    pendientes.addLast(tipo);
                }
                continue;
            }
            if (pendientes.isEmpty()) continue;
            if (i - ultimaEtiqueta > 5) { pendientes.clear(); continue; }
            String v = cleanValue(raw);
            if (v == null) continue;
            char t = pendientes.pollFirst();
            if (t == 'N' && nombres == null) { nombres = v; idxNombres = i; }
            else if (t == 'A' && apellidos == null) apellidos = v;
            else if (t == 'S' && segundo == null) segundo = v;
            else if (t == 'C' && casada == null) casada = v;
        }
        if (apellidos == null && segundo != null) { apellidos = segundo; segundo = null; }
        // Si encontró los nombres pero no el apellido, busca la línea en MAYÚSCULAS más cercana a los nombres
        if (nombres != null && apellidos == null && idxNombres >= 0) {
            int[] orden = {1, 2, 3, 4, -1, -2, -3, -4};
            for (int d : orden) {
                int j = idxNombres + d;
                if (j < 0 || j >= lines.size()) continue;
                String raw = lines.get(j);
                if (tipoEtiqueta(raw) != 0) continue;
                String v = pareceValorEnMayusculas(raw);
                if (v == null || v.equalsIgnoreCase(nombres)) continue;
                apellidos = v;
                break;
            }
        }
        if (nombres != null && apellidos != null) {
            String completo = nombres + " " + apellidos;
            if (segundo != null && !apellidos.toUpperCase(Locale.ROOT).contains(segundo.toUpperCase(Locale.ROOT))) {
                completo += " " + segundo;
            }
            if (casada != null) {
                String c = casada.replaceFirst("(?i)^de\\s+", "");
                completo += " de " + c;
            }
            return titleCase(completo);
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
        if (apellidos != null) return null;
        // Sin etiquetas legibles: toma las dos primeras líneas en MAYÚSCULAS que parecen nombre
        if (!hayEtiquetas) {
            List<String> cand = new ArrayList<>();
            for (String raw : lines) {
                String v = pareceValorEnMayusculas(raw);
                if (v == null) continue;
                cand.add(v);
                if (cand.size() == 2) break;
            }
            if (cand.size() == 2) return titleCase(cand.get(0) + " " + cand.get(1));
        }
        return null;
    }

    /** Línea en MAYÚSCULAS de 1 a 4 palabras que puede ser un nombre o apellido del DPI. */
    static String pareceValorEnMayusculas(String raw) {
        String v = cleanValue(raw);
        if (v == null || v.length() < 3) return null;
        if (!v.equals(v.toUpperCase(Locale.forLanguageTag("es")))) return null;
        if (v.split(" ").length > 4) return null;
        return v;
    }

    /** 'N' = nombres, 'A' = apellido(s) o primer apellido, 'S' = segundo apellido, 'C' = apellido de casada, 0 = no es etiqueta. */
    static char tipoEtiqueta(String raw) {
        String u = sinTildes(raw).toUpperCase(Locale.ROOT).replace("(S)", "S");
        List<String> palabras = new ArrayList<>();
        for (String w : u.split("[^A-Z0-9]+")) if (!w.isEmpty()) palabras.add(w);
        if (palabras.isEmpty()) return 0;
        // La etiqueta puede venir después de "PRIMER", "SEGUNDO", "1ER"...
        for (int k = 0; k < Math.min(3, palabras.size()); k++) {
            String w = palabras.get(k);
            if (ETIQ_NOMBRE.contains(w)) return k == 0 ? 'N' : 0;
            if (ETIQ_APELLIDO.contains(w)) {
                if (u.contains("CASAD")) return 'C';
                if (u.contains("SEGUNDO") || u.matches(".*\\b2\\s*(DO|O)?\\b.*")) return 'S';
                // Solo cuenta si lo de antes son palabras de orden ("PRIMER")
                for (int q = 0; q < k; q++) {
                    String p = palabras.get(q);
                    if (!(p.equals("PRIMER") || p.equals("PRIMERO") || p.equals("1ER") || p.equals("1") || p.equals("1RO"))) return 0;
                }
                return 'A';
            }
        }
        return 0;
    }

    /** Quita la etiqueta del inicio de la línea y deja lo que viene después (si hay). */
    static String quitarEtiqueta(String raw, char tipo) {
        String[] partes = raw.trim().split("[\\s/:.,\\-]+");
        int k = 0;
        while (k < partes.length) {
            String p = sinTildes(partes[k]).toUpperCase(Locale.ROOT).replace("(S)", "S").replaceAll("[^A-Z]", "");
            boolean esEtiqueta = p.isEmpty() || ETIQ_NOMBRE.contains(p) || ETIQ_APELLIDO.contains(p)
                    || p.equals("PRIMER") || p.equals("PRIMERO") || p.equals("SEGUNDO") || p.equals("ER") || p.equals("DO")
                    || (tipo == 'C' && (p.equals("DE") || p.startsWith("CASAD")));
            if (!esEtiqueta) break;
            k++;
        }
        StringBuilder sb = new StringBuilder();
        for (int j = k; j < partes.length; j++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(partes[j]);
        }
        return sb.toString();
    }

    /** Valor de un campo del DPI: puede ser una sola palabra ("DAMIÁN"). Tolera marcas sueltas de la cámara. */
    static String cleanValue(String s) {
        if (s == null) return null;
        String t = s.replaceAll("[|_*•·\"]", " ")
                .replaceAll("^[^\\p{L}]+", "")
                .replaceAll("[^\\p{L}]+$", "")
                .replaceAll("\\s+", " ").trim();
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
