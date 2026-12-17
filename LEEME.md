# Lector de Nombres – Wellkind Guatemala

App de Android que lee nombres con la cámara y los manda a un Google Sheet.

- **Modo DPI:** apuntas al frente del DPI y se llenan solos el **Nombre completo** y el **CUI**. Los revisas y tocas **Guardar**. La app comprueba que el CUI sea válido (dígito verificador, departamento y municipio).
- **Modo Hoja:** pasas la cámara sobre una lista impresa, tocas **Capturar**, marcas los nombres que quieres y tocas **Guardar**.
- **Foto:** también puede leer una foto que ya tengas en la galería.
- La lectura funciona **sin internet**. Los nombres se quedan en el teléfono y se mandan al Sheet cuando hay señal.
- **Privacidad:** guarda el nombre y el CUI, pero nunca la foto del DPI. Como el CUI es un dato personal, **comparte el Google Sheet solo con quien lo necesite** y pide permiso a cada persona antes de registrar su DPI.

---

## Paso 1 – Conectar el Google Sheet (una sola vez, en la computadora)

1. Abre Apps Script: puede ser el del Doc que ya usabas (**Extensiones › Apps Script**) o uno nuevo desde un Sheet.
2. Borra todo y pega el contenido de `apps-script/Code.gs`. Toca 💾.
3. Arriba elige la función **configurar** y toca **▶ Ejecutar**. Acepta los permisos.
   - Si sale "Google no verificó esta app": **Configuración avanzada › Ir a… › Permitir**.
   - Abajo, en el registro, sale el enlace del Sheet nuevo **"Lector de Nombres – Registros"**. También lo encuentras en tu Drive.
   - Si quieres usar un Sheet que ya tienes, pega su ID en `SHEET_ID` antes de ejecutar.
4. Publica:
   - **Si ya tenías implementación:** **Implementar › Administrar implementaciones › ✏️ › Versión: Nueva versión › Implementar**. El enlace `/exec` sigue igual.
   - **Si es la primera vez:** **Implementar › Nueva implementación › ⚙ Aplicación web**, "Ejecutar como: Yo", "Quién tiene acceso: Cualquier persona". Copia el enlace `/exec`.

Para comprobar, abre el enlace `/exec` en el navegador: debe decir "El Lector de Nombres está conectado".

El Sheet tiene las columnas **No. | Nombre completo | CUI | Actividad | Fecha | Origen** (y una columna ID oculta que usa la app; no la borres).

## Paso 1b – Enlace dentro de la app

El enlace ya va puesto en `app/src/main/res/values/config.xml`. Si algún día cambia, edítalo ahí y vuelve a construir el APK.

## Paso 2 – Construir el APK en GitHub

1. Crea un repositorio **nuevo** en GitHub, por ejemplo `lector-nombres`.
2. Descomprime el zip y entra a la carpeta **LectorNombres**.
3. En el repositorio toca **Add file › Upload files** y arrastra **todo lo que hay dentro**: `app`, `.github`, `apps-script`, `build.gradle`, `settings.gradle`, `gradle.properties` y `LEEME.md`. Toca **Commit changes**.
4. Entra a la pestaña **Actions**. "Construir APK" tarda unos 4–6 minutos.
5. Cuando tenga la palomita verde ✅, entra a esa ejecución, baja hasta **Artifacts** y descarga **LectorNombres-apk**. Descomprímelo e instala el APK en el teléfono.

**Ojo con la carpeta `.github`:** empieza con punto y la computadora puede ocultarla.
- Mac: dentro de la carpeta presiona **Cmd + Shift + punto**.
- Windows: Explorador › **Vista › Mostrar › Elementos ocultos**.

Si en Actions no aparece nada, en GitHub ve a **Add file › Create new file**, escribe como nombre `.github/workflows/construir-apk.yml` y pega el contenido de ese archivo.

## Paso 3 – Usar la app

1. Abre la app y acepta el permiso de cámara.
2. Toca **⚙** y escribe:
   - **Actividad o comunidad**, por ejemplo "Taller Pachoj 16-dic". En el Sheet va en la columna **Actividad**, así puedes filtrar por taller o comunidad.
   - El **enlace /exec** del Paso 1.
3. Escoge **DPI** u **Hoja** y empieza a leer.

En **Lista** ves todos los nombres. ✓ quiere decir que ya está en el Sheet y ⏳ que falta enviarlo. Desde ahí puedes:
- tocar una persona para corregir el nombre o agregar el CUI. Si ya estaba en el Sheet, **la fila del Sheet también se corrige**,
- **Enviar al Sheet** los pendientes,
- **Compartir** la lista por WhatsApp o correo,
- **Limpiar enviados** para empezar otra actividad.

La app no guarda el mismo nombre dos veces en la misma actividad, y el Sheet tampoco lo repite aunque se envíe de nuevo.

## Consejos para que lea bien

- Busca buena luz o usa la linterna 🔦.
- En el DPI usa el **frente**: ahí están el nombre con tildes y el CUI. Si la app avisa "⚠ Revisa el CUI", compara los números con el DPI antes de guardar.
- Funciona con hojas **impresas** o escritas con letra de molde clara. La letra cursiva a mano la lee mal.
- En las hojas, el CUI se toma si está en la misma línea que el nombre. Si no, agrégalo en **Lista**.
- Si una hoja es muy larga, captura una mitad y luego la otra. Los repetidos no se duplican.

## Para versiones nuevas

Cambia lo que necesites, sube `versionCode` en `app/build.gradle` (1 → 2) y sube los archivos otra vez. El APK nuevo se instala encima del anterior sin perder la lista, porque usa la misma clave (`app/wellkind-lector.jks`). **No borres ese archivo.**
