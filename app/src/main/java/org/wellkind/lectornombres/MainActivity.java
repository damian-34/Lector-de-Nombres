package org.wellkind.lectornombres;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.Size;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.ImageProxy;
import androidx.camera.core.Preview;
import androidx.camera.core.resolutionselector.ResolutionSelector;
import androidx.camera.core.resolutionselector.ResolutionStrategy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;

import com.google.common.util.concurrent.ListenableFuture;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.latin.TextRecognizerOptions;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private static final int MODO_DPI = 0, MODO_HOJA = 1;

    private Store store;
    private TextRecognizer recognizer;
    private ExecutorService cameraExecutor, netExecutor;
    private final Handler main = new Handler(Looper.getMainLooper());

    private PreviewView preview;
    private TextView tvGuia, tvEstado, tvActividad;
    private EditText etNombre, etApellidos, etCui;
    private View filaDpi;
    private Button btnModoDpi, btnModoHoja, btnAccion, btnLista;

    private Camera camera;
    private ImageCapture imageCapture;
    private boolean linterna = false;

    private int modo = MODO_DPI;
    private volatile boolean ocupado = false;
    private volatile boolean pausado = false;
    private long ultimoAnalisis = 0;

    // DPI: el nombre se llena solo hasta que la persona lo edite
    private boolean llenandoSolo = false;
    private boolean editadoAMano = false;
    private boolean cuiEditadoAMano = false;
    private boolean apellidosEditadoAMano = false;
    private String apellidosAnterior = null;
    private String candidatoAnterior = null, cuiAnterior = null;
    private List<String[]> ultimasPersonasHoja = new ArrayList<>();

    private ActivityResultLauncher<String> permisoCamara;
    private ActivityResultLauncher<String> elegirFoto;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        store = new Store(this);
        recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS);
        cameraExecutor = Executors.newSingleThreadExecutor();
        netExecutor = Executors.newSingleThreadExecutor();

        preview = findViewById(R.id.preview);
        tvGuia = findViewById(R.id.tvGuia);
        tvEstado = findViewById(R.id.tvEstado);
        tvActividad = findViewById(R.id.tvActividad);
        etNombre = findViewById(R.id.etNombre);
        etApellidos = findViewById(R.id.etApellidos);
        etCui = findViewById(R.id.etCui);
        filaDpi = findViewById(R.id.filaDpi);
        btnModoDpi = findViewById(R.id.btnModoDpi);
        btnModoHoja = findViewById(R.id.btnModoHoja);
        btnAccion = findViewById(R.id.btnAccion);
        btnLista = findViewById(R.id.btnLista);

        btnModoDpi.setOnClickListener(v -> setModo(MODO_DPI));
        btnModoHoja.setOnClickListener(v -> setModo(MODO_HOJA));
        btnAccion.setOnClickListener(v -> accionPrincipal());
        btnLista.setOnClickListener(v -> mostrarLista());
        findViewById(R.id.btnAjustes).setOnClickListener(v -> mostrarAjustes());
        findViewById(R.id.btnGaleria).setOnClickListener(v -> elegirFoto.launch("image/*"));
        findViewById(R.id.btnLinterna).setOnClickListener(v -> {
            if (camera != null && camera.getCameraInfo().hasFlashUnit()) {
                linterna = !linterna;
                camera.getCameraControl().enableTorch(linterna);
            }
        });

        etNombre.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (!llenandoSolo) editadoAMano = s.length() > 0;
            }
        });
        etApellidos.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (!llenandoSolo) apellidosEditadoAMano = s.length() > 0;
            }
        });
        etCui.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                if (!llenandoSolo) cuiEditadoAMano = s.length() > 0;
            }
        });

        permisoCamara = registerForActivityResult(new ActivityResultContracts.RequestPermission(), ok -> {
            if (ok) iniciarCamara();
            else tvGuia.setText("Sin permiso de cámara. Puedes usar \"Foto\" para leer una imagen de la galería.");
        });
        elegirFoto = registerForActivityResult(new ActivityResultContracts.GetContent(), this::leerFotoGaleria);

        setModo(MODO_DPI);
        actualizarEncabezado();

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            iniciarCamara();
        } else {
            permisoCamara.launch(Manifest.permission.CAMERA);
        }

        if (store.getUrl().isEmpty() || store.getActividad().isEmpty()) {
            main.postDelayed(this::mostrarAjustes, 600);
        }
        if (!store.getUrl().isEmpty()) {
            enviarPendientes(false);
        }
    }

    // ---------- Cámara ----------

    private void iniciarCamara() {
        ListenableFuture<ProcessCameraProvider> future = ProcessCameraProvider.getInstance(this);
        future.addListener(() -> {
            try {
                ProcessCameraProvider provider = future.get();

                Preview p = new Preview.Builder().build();
                p.setSurfaceProvider(preview.getSurfaceProvider());

                ResolutionSelector res = new ResolutionSelector.Builder()
                        .setResolutionStrategy(new ResolutionStrategy(new Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                        .build();
                ImageAnalysis analysis = new ImageAnalysis.Builder()
                        .setResolutionSelector(res)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                        .build();
                analysis.setAnalyzer(cameraExecutor, this::analizarCuadro);

                imageCapture = new ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                        .build();

                provider.unbindAll();
                try {
                    camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, analysis, imageCapture);
                } catch (Exception e) {
                    // Algunos teléfonos no aceptan las tres cosas juntas
                    imageCapture = null;
                    camera = provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, p, analysis);
                }
            } catch (Exception e) {
                tvGuia.setText("No se pudo abrir la cámara: " + e.getMessage());
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /** Lectura en vivo, un cuadro cada ~0.6 s. */
    private void analizarCuadro(@NonNull ImageProxy image) {
        long ahora = System.currentTimeMillis();
        if (ocupado || pausado || ahora - ultimoAnalisis < 600) {
            image.close();
            return;
        }
        ocupado = true;
        ultimoAnalisis = ahora;
        final int rotacion = image.getImageInfo().getRotationDegrees();
        Bitmap bmp;
        try {
            bmp = image.toBitmap();
        } catch (Exception e) {
            image.close();
            ocupado = false;
            return;
        }
        image.close();
        InputImage input = InputImage.fromBitmap(bmp, rotacion);
        recognizer.process(input)
                .addOnSuccessListener(text -> {
                    if (!pausado) mostrarLecturaEnVivo(lineas(text));
                })
                .addOnCompleteListener(t -> ocupado = false);
    }

    private static List<String> lineas(Text text) {
        List<String> out = new ArrayList<>();
        for (Text.TextBlock b : text.getTextBlocks()) {
            for (Text.Line l : b.getLines()) out.add(l.getText());
        }
        return out;
    }

    private void mostrarLecturaEnVivo(List<String> lineas) {
        if (modo == MODO_DPI) {
            String[] partes = NameParser.partesDpi(lineas);
            String nombre = partes[0], apellidos = partes[1];
            String cui = NameParser.findCui(lineas);
            // Cada dato se escribe en cuanto se lee; si después sale otro igual dos veces seguidas, se actualiza.
            if (nombre != null && !editadoAMano) {
                String actual = etNombre.getText().toString();
                if (!nombre.equals(actual) && (actual.isEmpty() || nombre.equals(candidatoAnterior)
                        || nombre.toLowerCase().startsWith(actual.toLowerCase() + " "))) {
                    llenarNombre(nombre);
                }
            }
            if (apellidos != null && !apellidosEditadoAMano) {
                String actual = etApellidos.getText().toString();
                if (!apellidos.equals(actual) && (actual.isEmpty() || apellidos.equals(apellidosAnterior)
                        || apellidos.toLowerCase().startsWith(actual.toLowerCase() + " "))) {
                    llenarApellidos(apellidos);
                }
            }
            apellidosAnterior = apellidos;
            candidatoAnterior = nombre;
            if (cui != null && cui.equals(cuiAnterior) && !cuiEditadoAMano
                    && !NameParser.formatCui(cui).equals(etCui.getText().toString())) {
                llenarCui(cui);
            }
            cuiAnterior = cui;
            actualizarEstadoDpi();
        } else {
            ultimasPersonasHoja = NameParser.fromSheet(lineas);
            int n = ultimasPersonasHoja.size();
            tvEstado.setText(n == 0 ? "Acerca la cámara a la lista de nombres."
                    : "Veo " + n + (n == 1 ? " nombre" : " nombres") + ". Toca Capturar.");
        }
    }

    private void actualizarEstadoDpi() {
        boolean hayNombre = etNombre.length() > 0 && etApellidos.length() > 0;
        String cui = etCui.getText().toString();
        boolean hayCui = cui.replaceAll("\\D", "").length() == 13;
        if (hayNombre && hayCui) {
            tvEstado.setText(NameParser.cuiValido(cui)
                    ? "✓ CUI, nombres y apellidos leídos. Revísalos y toca Guardar."
                    : "⚠ Revisa el CUI: un número parece mal leído.");
        } else if (hayCui) {
            tvEstado.setText(etNombre.length() == 0 ? "✓ CUI leído. Buscando los nombres…" : "✓ CUI y nombres leídos. Buscando los apellidos…");
        } else if (hayNombre) {
            tvEstado.setText("✓ Nombres y apellidos leídos. Buscando el CUI…");
        } else {
            tvEstado.setText("Buscando CUI, nombres y apellidos…");
        }
    }

    // ---------- Modos ----------

    private void setModo(int m) {
        modo = m;
        int verde = ContextCompat.getColor(this, R.color.verde);
        int gris = ContextCompat.getColor(this, R.color.gris);
        btnModoDpi.setBackgroundTintList(ColorStateList.valueOf(m == MODO_DPI ? verde : gris));
        btnModoHoja.setBackgroundTintList(ColorStateList.valueOf(m == MODO_HOJA ? verde : gris));
        btnModoDpi.setTextColor(m == MODO_DPI ? 0xFFFFFFFF : 0xFF1E2B22);
        btnModoHoja.setTextColor(m == MODO_HOJA ? 0xFFFFFFFF : 0xFF1E2B22);
        candidatoAnterior = null;
        cuiAnterior = null;
        apellidosAnterior = null;
        if (m == MODO_DPI) {
            tvGuia.setText("Pon el frente del DPI dentro del cuadro, con buena luz.");
            tvEstado.setText("Buscando CUI, nombres y apellidos…");
            filaDpi.setVisibility(View.VISIBLE);
            btnAccion.setText("Guardar");
        } else {
            tvGuia.setText("Pasa la cámara sobre la hoja impresa con buena luz.");
            tvEstado.setText("Acerca la cámara a la lista de nombres.");
            filaDpi.setVisibility(View.GONE);
            btnAccion.setText("📷  Capturar");
        }
    }

    private void accionPrincipal() {
        if (modo != MODO_DPI) {
            capturarHoja();
            return;
        }
        final String nombres = etNombre.getText().toString().trim().replaceAll("\\s+", " ");
        final String apellidos = etApellidos.getText().toString().trim().replaceAll("\\s+", " ");
        final String nombre = (nombres + " " + apellidos).trim();
        final String cui = etCui.getText().toString().replaceAll("\\D", "");
        if (nombres.length() < 2) {
            Toast.makeText(this, "Faltan los nombres", Toast.LENGTH_SHORT).show();
            return;
        }
        if (apellidos.length() < 2) {
            Toast.makeText(this, "Faltan los apellidos", Toast.LENGTH_SHORT).show();
            return;
        }
        if (cui.isEmpty()) {
            new AlertDialog.Builder(this)
                    .setMessage("No hay CUI. ¿Guardar solo el nombre?")
                    .setPositiveButton("Guardar", (d, w) -> guardarDpi(nombre, ""))
                    .setNegativeButton("No", null)
                    .show();
        } else if (!NameParser.cuiValido(cui)) {
            new AlertDialog.Builder(this)
                    .setMessage("El CUI " + NameParser.formatCui(cui) + " no pasa la verificación. Puede que un número esté mal leído. ¿Guardar de todos modos?")
                    .setPositiveButton("Guardar", (d, w) -> guardarDpi(nombre, cui))
                    .setNegativeButton("Corregir", null)
                    .show();
        } else {
            guardarDpi(nombre, cui);
        }
    }

    private void guardarDpi(String nombre, String cui) {
        guardarPersonas(java.util.Collections.singletonList(new String[]{nombre, cui}), "DPI");
        llenarNombre("");
        llenarApellidos("");
        llenarCui("");
        candidatoAnterior = null;
        cuiAnterior = null;
        apellidosAnterior = null;
    }

    /** Toma una foto de mejor calidad para leer la hoja completa. */
    private void capturarHoja() {
        if (imageCapture == null) {
            elegirPersonas(new ArrayList<>(ultimasPersonasHoja));
            return;
        }
        pausado = true;
        tvEstado.setText("Leyendo la hoja…");
        imageCapture.takePicture(cameraExecutor, new ImageCapture.OnImageCapturedCallback() {
            @Override
            public void onCaptureSuccess(@NonNull ImageProxy image) {
                int rot = image.getImageInfo().getRotationDegrees();
                Bitmap bmp;
                try {
                    bmp = image.toBitmap();
                } catch (Exception e) {
                    image.close();
                    main.post(() -> elegirPersonas(new ArrayList<>(ultimasPersonasHoja)));
                    return;
                }
                image.close();
                recognizer.process(InputImage.fromBitmap(bmp, rot))
                        .addOnSuccessListener(text -> {
                            List<String[]> p = NameParser.fromSheet(lineas(text));
                            if (p.size() < ultimasPersonasHoja.size()) p = new ArrayList<>(ultimasPersonasHoja);
                            elegirPersonas(p);
                        })
                        .addOnFailureListener(e -> elegirPersonas(new ArrayList<>(ultimasPersonasHoja)));
            }

            @Override
            public void onError(@NonNull ImageCaptureException exception) {
                main.post(() -> elegirPersonas(new ArrayList<>(ultimasPersonasHoja)));
            }
        });
    }

    private void leerFotoGaleria(Uri uri) {
        if (uri == null) return;
        InputImage img;
        try {
            img = InputImage.fromFilePath(this, uri);
        } catch (Exception e) {
            Toast.makeText(this, "No se pudo abrir la foto", Toast.LENGTH_SHORT).show();
            return;
        }
        pausado = true;
        tvEstado.setText("Leyendo la foto…");
        recognizer.process(img)
                .addOnSuccessListener(text -> {
                    List<String> l = lineas(text);
                    if (modo == MODO_DPI) {
                        pausado = false;
                        String[] p = NameParser.partesDpi(l);
                        String n = p[0], ap = p[1];
                        String c = NameParser.findCui(l);
                        if (n != null || ap != null || c != null) {
                            if (n != null) { llenarNombre(n); editadoAMano = true; }
                            if (ap != null) { llenarApellidos(ap); apellidosEditadoAMano = true; }
                            if (c != null) { llenarCui(c); cuiEditadoAMano = true; }
                            actualizarEstadoDpi();
                        } else {
                            // Si no encuentra el formato del DPI, deja escoger entre lo leído
                            elegirPersonas(NameParser.fromSheet(l));
                        }
                    } else {
                        elegirPersonas(NameParser.fromSheet(l));
                    }
                })
                .addOnFailureListener(e -> {
                    pausado = false;
                    tvEstado.setText("No se pudo leer la foto.");
                });
    }

    /** Muestra las personas leídas con casillas para escoger cuáles guardar. */
    private void elegirPersonas(List<String[]> personas) {
        if (personas.isEmpty()) {
            pausado = false;
            tvEstado.setText("No encontré nombres. Prueba con más luz o más cerca.");
            return;
        }
        final String[] items = new String[personas.size()];
        for (int i = 0; i < items.length; i++) {
            String[] p = personas.get(i);
            items[i] = p[0] + (p[1].isEmpty() ? "" : "  · " + NameParser.formatCui(p[1]));
        }
        final boolean[] marcados = new boolean[items.length];
        java.util.Arrays.fill(marcados, true);
        new AlertDialog.Builder(this)
                .setTitle("Nombres leídos (" + items.length + ")")
                .setMultiChoiceItems(items, marcados, (d, which, isChecked) -> marcados[which] = isChecked)
                .setPositiveButton("Guardar", (d, w) -> {
                    List<String[]> sel = new ArrayList<>();
                    for (int i = 0; i < items.length; i++) if (marcados[i]) sel.add(personas.get(i));
                    guardarPersonas(sel, "Hoja");
                })
                .setNegativeButton("Cancelar", null)
                .setOnDismissListener(d -> pausado = false)
                .show();
    }

    private void llenarNombre(String n) {
        llenandoSolo = true;
        etNombre.setText(n);
        etNombre.setSelection(n.length());
        llenandoSolo = false;
        editadoAMano = false;
    }

    private void llenarApellidos(String a) {
        llenandoSolo = true;
        etApellidos.setText(a);
        llenandoSolo = false;
        apellidosEditadoAMano = false;
    }

    private void llenarCui(String c) {
        llenandoSolo = true;
        etCui.setText(c.isEmpty() ? "" : NameParser.formatCui(c));
        llenandoSolo = false;
        cuiEditadoAMano = false;
    }

    private void guardarPersonas(List<String[]> personas, String tipo) {
        int nuevos = 0, repetidos = 0;
        for (String[] p : personas) {
            if (store.add(p[0], p[1], tipo)) nuevos++; else repetidos++;
        }
        String msg = nuevos + (nuevos == 1 ? " persona guardada" : " personas guardadas");
        if (repetidos > 0) msg += " (" + repetidos + " ya estaban)";
        if (tipo.equals("Hoja") && nuevos > 0) msg += ". Si falta algún CUI, agrégalo en Lista.";
        tvEstado.setText("✓ " + msg);
        actualizarEncabezado();
        if (nuevos > 0) enviarPendientes(false);
    }

    // ---------- Envío ----------

    private void enviarPendientes(boolean avisar) {
        if (store.getUrl().isEmpty() || store.pendingCount() == 0) {
            if (avisar) Toast.makeText(this, store.getUrl().isEmpty()
                    ? "Primero pega el enlace del Google Sheet en Ajustes" : "No hay nombres pendientes", Toast.LENGTH_LONG).show();
            return;
        }
        netExecutor.execute(() -> {
            String r = store.sendPending();
            main.post(() -> {
                actualizarEncabezado();
                if (avisar || r.startsWith("✓")) tvEstado.setText(r);
            });
        });
    }

    private void actualizarEncabezado() {
        int total = store.all().length();
        int pend = store.pendingCount();
        btnLista.setText(pend > 0 ? "Lista " + total + " (⏳" + pend + ")" : "Lista " + total);
        String act = store.getActividad();
        tvActividad.setText(act.isEmpty() ? "Sin actividad (toca ⚙)" : act);
    }

    // ---------- Lista ----------

    private void mostrarLista() {
        JSONArray arr = store.all();
        if (arr.length() == 0) {
            Toast.makeText(this, "La lista está vacía", Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] items = new String[arr.length()];
        final String[] ids = new String[arr.length()];
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            ids[i] = o.optString("id");
            String cui = o.optString("cui", "");
            items[i] = (o.optBoolean("enviado") ? "✓ " : "⏳ ") + o.optString("nombre")
                    + (cui.isEmpty() ? "  · sin CUI" : "  · " + NameParser.formatCui(cui))
                    + (o.optString("actividad").isEmpty() ? "" : "  · " + o.optString("actividad"));
        }
        new AlertDialog.Builder(this)
                .setTitle("Nombres (" + arr.length() + ")  ✓ enviado  ⏳ pendiente")
                .setItems(items, (d, which) -> editarNombre(ids[which]))
                .setPositiveButton("Enviar al Sheet", (d, w) -> enviarPendientes(true))
                .setNeutralButton("Compartir", (d, w) -> compartirLista())
                .setNegativeButton("Limpiar enviados", (d, w) -> confirmarLimpiar())
                .show();
    }

    private void editarNombre(String id) {
        JSONArray arr = store.all();
        JSONObject reg = null;
        for (int i = 0; i < arr.length(); i++) {
            if (arr.optJSONObject(i).optString("id").equals(id)) reg = arr.optJSONObject(i);
        }
        if (reg == null) return;
        final boolean enviado = reg.optBoolean("enviado");
        int tipoTexto = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS;
        final EditText etNo = new EditText(this);
        etNo.setInputType(tipoTexto);
        etNo.setHint("Nombre completo");
        etNo.setText(reg.optString("nombre"));
        final EditText etAp = new EditText(this);
        etAp.setInputType(InputType.TYPE_CLASS_PHONE);
        etAp.setHint("CUI (13 números)");
        etAp.setText(NameParser.formatCui(reg.optString("cui", "")));
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 16, 48, 0);
        TextView l1 = new TextView(this);
        l1.setText("Nombre completo");
        TextView l2 = new TextView(this);
        l2.setText("CUI");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        box.addView(l1);
        box.addView(etNo, lp);
        box.addView(l2);
        box.addView(etAp, lp);
        new AlertDialog.Builder(this)
                .setTitle(enviado ? "Corregir (también se corrige en el Sheet)" : "Corregir")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    String n = etNo.getText().toString().trim();
                    if (!n.isEmpty()) store.rename(id, n, etAp.getText().toString().trim());
                    actualizarEncabezado();
                    enviarPendientes(false);
                })
                .setNegativeButton("Eliminar", (d, w) -> {
                    store.delete(id);
                    actualizarEncabezado();
                })
                .setNeutralButton("Cancelar", null)
                .show();
    }

    private void confirmarLimpiar() {
        new AlertDialog.Builder(this)
                .setMessage("¿Quitar del teléfono los nombres que ya están en el Google Sheet? Los pendientes se quedan.")
                .setPositiveButton("Sí, limpiar", (d, w) -> {
                    store.clearSent();
                    actualizarEncabezado();
                })
                .setNegativeButton("No", null)
                .show();
    }

    private void compartirLista() {
        JSONArray arr = store.all();
        StringBuilder sb = new StringBuilder();
        String act = store.getActividad();
        if (!act.isEmpty()) sb.append(act).append("\n\n");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            sb.append(i + 1).append(". ").append(o.optString("nombre"));
            if (!o.optString("cui", "").isEmpty()) sb.append(" – CUI ").append(NameParser.formatCui(o.optString("cui")));
            sb.append('\n');
        }
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType("text/plain");
        send.putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(send, "Compartir lista"));
    }

    // ---------- Ajustes ----------

    private void mostrarAjustes() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(48, 16, 48, 0);

        TextView l1 = new TextView(this);
        l1.setText("Actividad o comunidad (sale en el Sheet en su propia columna):");
        final EditText etAct = new EditText(this);
        etAct.setHint("Ej.: Taller Pachoj 16-dic");
        etAct.setText(store.getActividad());

        final boolean fija = store.tieneUrlFija();
        TextView l2 = new TextView(this);
        final EditText etUrl = new EditText(this);
        etUrl.setHint("https://script.google.com/macros/s/…/exec");
        etUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);

        box.addView(l1);
        box.addView(etAct);
        if (fija) {
            l2.setText("\n✓ Conectada al Google Sheet de Wellkind.");
            box.addView(l2);
        } else {
            l2.setText("\nEnlace del Apps Script del Google Sheet (termina en /exec):");
            etUrl.setText(store.getUrl());
            box.addView(l2);
            box.addView(etUrl);
        }

        new AlertDialog.Builder(this)
                .setTitle("Ajustes")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    store.setActividad(etAct.getText().toString());
                    if (!fija) {
                        String u = etUrl.getText().toString().trim();
                        if (!u.isEmpty() && !u.startsWith("https://script.google.com/")) {
                            Toast.makeText(this, "El enlace debe empezar con https://script.google.com/", Toast.LENGTH_LONG).show();
                        }
                        store.setUrl(u);
                    }
                    actualizarEncabezado();
                    enviarPendientes(false);
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        cameraExecutor.shutdown();
        netExecutor.shutdown();
        recognizer.close();
    }
}
