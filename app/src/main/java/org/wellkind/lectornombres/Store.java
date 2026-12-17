package org.wellkind.lectornombres;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** Guarda la lista en el teléfono y la envía al Google Sheet cuando hay señal. */
public class Store {

    private static final String PREFS = "lector_nombres";
    private static final String KEY_REG = "registros";
    private static final String KEY_URL = "url_script";
    private static final String KEY_ACT = "actividad";

    private final SharedPreferences prefs;
    private final String urlFija;

    public Store(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String u = ctx.getString(R.string.url_doc).trim();
        urlFija = u.startsWith("https://script.google.com/") ? u : "";
    }

    /** true si el enlace viene ya puesto dentro del APK. */
    public boolean tieneUrlFija() { return !urlFija.isEmpty(); }

    /** Usa el enlace que viene en el APK; si no trae, el escrito en Ajustes. */
    public String getUrl() {
        return urlFija.isEmpty() ? prefs.getString(KEY_URL, "") : urlFija;
    }
    public void setUrl(String u) { prefs.edit().putString(KEY_URL, u.trim()).apply(); }
    public String getActividad() { return prefs.getString(KEY_ACT, ""); }
    public void setActividad(String a) { prefs.edit().putString(KEY_ACT, a.trim()).apply(); }

    public synchronized JSONArray all() {
        try {
            return new JSONArray(prefs.getString(KEY_REG, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private synchronized void save(JSONArray arr) {
        prefs.edit().putString(KEY_REG, arr.toString()).apply();
    }

    /** Agrega una persona. Devuelve false si ya estaba en la lista de esta actividad. */
    public synchronized boolean add(String nombre, String cui, String tipo) {
        nombre = nombre.trim();
        cui = cui == null ? "" : cui.replaceAll("\\D", "");
        JSONArray arr = all();
        String act = getActividad();
        String key = NameParser.sinTildes(nombre).toLowerCase(Locale.ROOT);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || !o.optString("actividad").equals(act)) continue;
            boolean mismoCui = !cui.isEmpty() && cui.equals(o.optString("cui"));
            boolean mismoNombre = NameParser.sinTildes(o.optString("nombre")).toLowerCase(Locale.ROOT).equals(key);
            if (mismoCui || (mismoNombre && (cui.isEmpty() || o.optString("cui").isEmpty()))) return false;
        }
        try {
            JSONObject o = new JSONObject();
            o.put("id", UUID.randomUUID().toString());
            o.put("nombre", nombre);
            o.put("cui", cui);
            o.put("tipo", tipo);
            o.put("actividad", act);
            o.put("fecha", new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date()));
            o.put("enviado", false);
            arr.put(o);
            save(arr);
        } catch (JSONException ignored) {}
        return true;
    }

    public synchronized void rename(String id, String nombre, String cui) {
        JSONArray arr = all();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && o.optString("id").equals(id)) {
                try {
                    o.put("nombre", nombre.trim());
                    o.put("cui", cui == null ? "" : cui.replaceAll("\\D", ""));
                    // Si ya estaba en el Sheet, se vuelve a enviar para corregir la fila
                    if (o.optBoolean("enviado")) o.put("editado", true);
                    o.put("enviado", false);
                } catch (JSONException ignored) {}
            }
        }
        save(arr);
    }

    public synchronized void delete(String id) {
        JSONArray arr = all();
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optString("id").equals(id)) out.put(o);
        }
        save(out);
    }

    public synchronized void clearSent() {
        JSONArray arr = all();
        JSONArray out = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optBoolean("enviado")) out.put(o);
        }
        save(out);
    }

    public synchronized int pendingCount() {
        JSONArray arr = all();
        int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optBoolean("enviado")) n++;
        }
        return n;
    }

    private synchronized void markSent(List<String> ids) {
        JSONArray arr = all();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && ids.contains(o.optString("id"))) {
                try { o.put("enviado", true); } catch (JSONException ignored) {}
            }
        }
        save(arr);
    }

    /**
     * Envía los pendientes al Apps Script. Se llama desde un hilo de fondo.
     * Devuelve un mensaje para mostrar.
     */
    public String sendPending() {
        String url = getUrl();
        if (url.isEmpty()) return "Falta pegar el enlace del Google Sheet en Ajustes.";
        JSONArray arr = all();
        JSONArray pend = new JSONArray();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && !o.optBoolean("enviado")) {
                pend.put(o);
                ids.add(o.optString("id"));
            }
        }
        if (pend.length() == 0) return "No hay nombres pendientes.";
        HttpURLConnection c = null;
        try {
            JSONObject body = new JSONObject();
            body.put("registros", pend);
            byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            try (OutputStream os = c.getOutputStream()) { os.write(data); }
            int code = c.getResponseCode();
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(
                    code >= 400 ? c.getErrorStream() : c.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            if (code >= 400) return "El Google Sheet respondió con error " + code + ". Revisa el enlace.";
            JSONObject res;
            try {
                res = new JSONObject(sb.toString());
            } catch (JSONException e) {
                return "La respuesta no es del script. Revisa que el acceso sea \"Cualquier persona\".";
            }
            if (!res.optBoolean("ok")) return "Error del script: " + res.optString("error");
            markSent(ids);
            return "✓ " + ids.size() + (ids.size() == 1 ? " nombre enviado" : " nombres enviados") + " al Google Sheet.";
        } catch (Exception e) {
            return "Sin conexión. Los nombres quedan guardados en el teléfono.";
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
