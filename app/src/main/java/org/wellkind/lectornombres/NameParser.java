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
            "PRIMER", "SEGUNDO", "MUNICIPALIDAD", "CENTROAMERICA", "CODIGO", "UNICO", "PAIS", "NAC"
    };

    private static final Set<String> ETIQ_NOMBRE = new HashSet<>(Arrays.asList(
            "NOMBRE", "NOMBRES", "NAME", "NAMES", "GIVEN"));
    private static final Set<String> ETIQ_APELLIDO = new HashSet<>(Arrays.asList(
            "APELLIDO", "APELLIDOS", "SURNAME", "SURNAMES"));

    /**
     * Lee el frente del DPI y devuelve {nombres, apellidos} (cualquiera puede ser null).
     * Toma todas las líneas debajo de "NOMBRE" y todas las de debajo de "APELLIDO",
     * hasta la siguiente etiqueta (NACIONALIDAD, SEXO, FECHA...). Ignora todo lo demás.
     */
    public static String[] partesDpi(List<String> lines) {
        List<String> nom = new ArrayList<>(), ape = new ArrayList<>(), sueltos = new ArrayList<>();
        char estado = 0;
        boolean vioNombre = false, vioApellido = false;
        for (String raw : lines) {
            char e = etiquetaDpi(raw);
            if (e == 'N') {
                estado = 'N'; vioNombre = true;
                String v = valorNombre(restoTrasEtiqueta(raw));
                if (v != null) nom.add(v);
                continue;
            }
            if (e == 'A') {
                // Si no se leyó la etiqueta NOMBRE, los nombres son las líneas sueltas de justo antes
                if (nom.isEmpty() && !sueltos.isEmpty()) nom.addAll(sueltos);
                sueltos.clear();
                estado = 'A'; vioApellido = true;
                String v = valorNombre(restoTrasEtiqueta(raw));
                if (v != null) ape.add(v);
                continue;
            }
            if (e == 'X' || CUI.matcher(arreglarDigitos(raw)).find()) {
                estado = 0;
                sueltos.clear();
                continue;
            }
            String v = valorNombre(raw);
            if (v == null) continue;
            if (estado == 'N' && nom.size() < 4) nom.add(v);
            else if (estado == 'A' && ape.size() < 4) ape.add(v);
            else if (estado == 0 && sueltos.size() < 6) sueltos.add(v);
        }
        // Sin etiquetas legibles: la primera línea son los nombres y las siguientes los apellidos
        if (!vioNombre && !vioApellido && sueltos.size() >= 2) {
            nom.add(sueltos.get(0));
            ape.addAll(sueltos.subList(1, Math.min(sueltos.size(), 4)));
        }
        return new String[]{
                nom.isEmpty() ? null : titleCase(String.join(" ", nom)),
                ape.isEmpty() ? null : titleCase(String.join(" ", ape))
        };
    }

    /** Una línea leída por la cámara con su posición en la imagen (en píxeles). */
    public static final class Linea {
        public final String texto;
        public final int izq, arriba, alto;
        public Linea(String texto, int izq, int arriba, int alto) {
            this.texto = texto; this.izq = izq; this.arriba = arriba; this.alto = alto;
        }
    }

    /**
     * Nombre completo del frente del DPI usando la posición y el tamaño de las letras.
     * En el DPI los nombres y apellidos van en letra GRANDE, en una columna, y las etiquetas
     * (NOMBRE, APELLIDOS, NACIONALIDAD, -CUI-) en letra pequeña: la letra pequeña nunca se toma.
     * Primer grupo de líneas grandes = nombres; segundo grupo = apellidos. Devuelve null si no está seguro.
     */
    public static String nombreDpi(List<Linea> pos) {
        if (pos == null || pos.isEmpty()) return null;
        List<Linea> cand = new ArrayList<>();
        for (Linea l : pos) if (l.alto > 0 && valorEstricto(l.texto) != null) cand.add(l);
        if (cand.size() < 2) return null;
        // Altura de referencia: la de las letras grandes de nombres y apellidos
        List<Integer> altos = new ArrayList<>();
        for (Linea l : cand) altos.add(l.alto);
        altos.sort(java.util.Collections.reverseOrder());
        int ref = altos.get(Math.min(2, altos.size() - 1)); // tercera más alta (aguanta un error)
        List<Linea> grandes = new ArrayList<>();
        for (Linea l : cand) if (l.alto >= 0.7 * ref) grandes.add(l);
        if (grandes.size() < 2) return null;
        // Columna de los nombres: el borde izquierdo más común entre las líneas grandes
        List<Integer> izqs = new ArrayList<>();
        for (Linea l : grandes) izqs.add(l.izq);
        java.util.Collections.sort(izqs);
        int colX = izqs.get(izqs.size() / 2);
        double tol = Math.max(1.5 * ref, 8);
        List<Linea> col = new ArrayList<>();
        for (Linea l : pos) if (Math.abs(l.izq - colX) <= tol) col.add(l);
        col.sort((a, b) -> Integer.compare(a.arriba, b.arriba));

        List<List<String>> grupos = new ArrayList<>();
        List<String> actual = new ArrayList<>();
        int arribaAnterior = Integer.MIN_VALUE;
        for (Linea l : col) {
            String v = l.alto >= 0.7 * ref ? valorEstricto(l.texto) : null;
            if (v != null) {
                // Un salto grande entre líneas también separa grupos (por si la etiqueta no se leyó)
                if (!actual.isEmpty() && l.arriba - arribaAnterior > 2.0 * ref) {
                    grupos.add(actual); actual = new ArrayList<>();
                }
                if (actual.size() < 4) actual.add(v);
                arribaAnterior = l.arriba;
                if (grupos.size() >= 2) break;
                continue;
            }
            // Cualquier otra cosa (etiqueta pequeña, GTM, fecha...) cierra el grupo
            if (!actual.isEmpty()) { grupos.add(actual); actual = new ArrayList<>(); }
            if (grupos.size() >= 2) break;
        }
        if (!actual.isEmpty() && grupos.size() < 2) grupos.add(actual);
        if (grupos.size() < 2) return null;
        return titleCase(String.join(" ", grupos.get(0)) + " " + String.join(" ", grupos.get(1)));
    }

    /** Valor de nombre o apellido, estricto: solo letras en MAYÚSCULAS, cada palabra de 2+ letras con vocal. */
    static String valorEstricto(String raw) {
        if (raw == null || raw.matches(".*\\d.*")) return null;
        String v = cleanValue(raw);
        if (v == null || v.length() < 3) return null;
        if (!v.equals(v.toUpperCase(Locale.forLanguageTag("es")))) return null;
        String[] w = v.split(" ");
        if (w.length > 4) return null;
        for (String p : w) {
            if (p.length() < 2) return null;
            if (!sinTildes(p).toUpperCase(Locale.ROOT).matches(".*[AEIOUY].*")) return null;
        }
        return v;
    }

    /** Nombre completo leído del DPI (nombres + apellidos), o el del reverso (MRZ). Devuelve null si no lo encuentra. */
    public static String fromDpi(List<String> lines) {
        String[] p = partesDpi(lines);
        if (p[0] != null && p[1] != null) return p[0] + " " + p[1];
        // Reverso del DPI: zona MRZ (sin tildes)
        for (String raw : lines) {
            String l = raw.replace(" ", "").replace('«', '<').toUpperCase(Locale.ROOT);
            if (l.length() < 8 || !l.contains("<<")) continue;
            if (l.matches(".*\\d.*")) continue;
            Matcher m = MRZ_NAME.matcher(l);
            if (m.matches()) {
                String ap = m.group(1).replace('<', ' ').trim();
                String no = m.group(2).replace('<', ' ').trim();
                if (!ap.isEmpty() && !no.isEmpty()) return titleCase(no + " " + ap);
            }
        }
        return p[0];
    }

    /** Línea en MAYÚSCULAS de 1 a 4 palabras que puede ser un nombre o apellido del DPI. */
    static String valorNombre(String raw) {
        if (raw == null || raw.matches(".*\\d.*")) return null; // fechas, números
        String v = cleanValue(raw);
        if (v == null || v.length() < 2) return null;
        if (!v.equals(v.toUpperCase(Locale.forLanguageTag("es")))) return null;
        if (v.split(" ").length > 4) return null;
        return v;
    }

    /** Lo que viene después de la etiqueta en la misma línea ("NOMBRE ELENA" -> "ELENA"). */
    static String restoTrasEtiqueta(String raw) {
        String[] partes = raw.trim().split("[\\s/:.,\\-]+");
        int k = 1;
        while (k < partes.length) {
            String p = sinTildes(partes[k]).toUpperCase(Locale.ROOT).replace("(S)", "S").replaceAll("[^A-Z]", "");
            if (!(p.isEmpty() || ETIQ_NOMBRE.contains(p) || ETIQ_APELLIDO.contains(p))) break;
            k++;
        }
        StringBuilder sb = new StringBuilder();
        for (int j = k; j < partes.length; j++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(partes[j]);
        }
        return sb.toString();
    }

    private static final String[] ETIQ_FIN = {
            "NACIONALIDAD", "SEXO", "FECHA", "PAIS", "FIRMA", "CODIGO", "LUGAR", "VECINDAD",
            "ESTADO", "NACIMIENTO", "REPUBLICA", "REGISTRO", "DOCUMENTO", "CENTROAMERICA", "EMISION", "VENCE"
    };

    /** 'N' = NOMBRE, 'A' = APELLIDO, 'X' = otra etiqueta del DPI (termina la lista), 0 = no es etiqueta. Tolera letras mal leídas. */
    static char etiquetaDpi(String raw) {
        String u = sinTildes(raw).toUpperCase(Locale.ROOT).replace("(S)", "S");
        String primera = null;
        for (String w : u.split("[^A-Z]+")) if (!w.isEmpty()) { primera = w; break; }
        if (primera == null) return 0;
        if (primera.startsWith("NOMB") || parecida(primera, "NOMBRE") || parecida(primera, "NOMBRES")
                || primera.equals("NAME") || primera.equals("NAMES")) return 'N';
        if (primera.startsWith("APEL") || parecida(primera, "APELLIDO") || parecida(primera, "APELLIDOS")
                || primera.equals("SURNAME") || primera.equals("SURNAMES")) return 'A';
        for (String f : ETIQ_FIN) {
            if (primera.equals(f) || (primera.length() >= 4 && f.startsWith(primera)) || parecida(primera, f)) return 'X';
        }
        return 0;
    }

    /** Igual salvo 1 letra (o 2 en palabras largas): "APELLDO" ≈ "APELLIDO". */
    static boolean parecida(String a, String b) {
        if (a.length() < 5) return false;
        int max = b.length() >= 8 ? 2 : 1;
        if (Math.abs(a.length() - b.length()) > max) return false;
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int c = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + c);
            }
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()] <= max;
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
