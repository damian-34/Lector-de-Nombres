/**
 * Lector de Nombres – Wellkind Guatemala (versión Google Sheet)
 *
 * Guarda cada persona como una fila:
 *   No. | Nombre completo | CUI | Actividad | Fecha | Origen | ID
 * Si la app manda una corrección, cambia esa misma fila.
 *
 * Pégalo en el Sheet: Extensiones › Apps Script. Guarda en ese mismo Sheet.
 * La primera vez ejecuta la función "configurar" para dar permisos.
 */

// Si ya tienes un Sheet, pega aquí su ID (lo que va entre /d/ y /edit en su enlace).
// Si lo dejas vacío, usa el Sheet donde está pegado este código.
var SHEET_ID = '';
var HOJA = 'Registros';
var ENCABEZADOS = ['No.', 'Nombre completo', 'CUI', 'Actividad', 'Fecha', 'Origen', 'ID'];

/** Ejecútala una vez desde el editor (▶ Ejecutar) para dar permisos y crear el Sheet. */
function configurar() {
  var hoja = obtenerHoja();
  Logger.log('Listo. Abre tu Sheet aquí: ' + hoja.getParent().getUrl());
}

function obtenerHoja() {
  var props = PropertiesService.getScriptProperties();
  var id = SHEET_ID || props.getProperty('sheetId');
  var libro = null;
  if (id) {
    libro = SpreadsheetApp.openById(id);
  } else {
    libro = SpreadsheetApp.getActiveSpreadsheet(); // si el script está dentro de un Sheet
  }
  if (!libro) {
    libro = SpreadsheetApp.create('Lector de Nombres – Registros');
    props.setProperty('sheetId', libro.getId());
  }
  var hoja = libro.getSheetByName(HOJA);
  if (!hoja) {
    hoja = libro.getSheets()[0];
    if (hoja.getLastRow() > 0) hoja = libro.insertSheet(HOJA);
    else hoja.setName(HOJA);
  }
  if (hoja.getLastRow() === 0) {
    hoja.appendRow(ENCABEZADOS);
    hoja.getRange(1, 1, 1, ENCABEZADOS.length)
      .setFontWeight('bold').setFontColor('#FFFFFF').setBackground('#2E7D4F');
    hoja.setFrozenRows(1);
    hoja.getRange('C:C').setNumberFormat('@'); // el CUI como texto, sin perder ceros
    hoja.setColumnWidth(1, 45);
    hoja.setColumnWidth(2, 240);
    hoja.setColumnWidth(3, 130);
    hoja.setColumnWidth(4, 170);
    hoja.setColumnWidth(5, 130);
    hoja.hideColumns(7); // el ID solo lo usa la app
  }
  return hoja;
}

function doPost(e) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var registros = (JSON.parse(e.postData.contents).registros) || [];
    var hoja = obtenerHoja();
    var guardados = 0;

    registros.forEach(function (r) {
      if (!r.nombre || !r.id) return;
      var cui = formatoCui(r.cui);
      var fila = buscarFila(hoja, r.id);

      if (fila) {
        // Ya existe: solo se corrige si la app lo marcó como editado
        if (r.editado) {
          hoja.getRange(fila, 2, 1, 2).setValues([[r.nombre, cui]]);
        }
      } else {
        var nueva = hoja.getLastRow() + 1;
        hoja.getRange(nueva, 1, 1, 7).setValues([[
          nueva - 1, r.nombre, cui, r.actividad || '', r.fecha || '', r.tipo || '', r.id
        ]]);
      }
      guardados++;
    });

    return respuesta({ ok: true, guardados: guardados });
  } catch (err) {
    return respuesta({ ok: false, error: String(err) });
  } finally {
    lock.releaseLock();
  }
}

function buscarFila(hoja, id) {
  if (hoja.getLastRow() < 2) return 0;
  var celda = hoja.getRange(2, 7, hoja.getLastRow() - 1, 1)
    .createTextFinder(id).matchEntireCell(true).findNext();
  return celda ? celda.getRow() : 0;
}

function formatoCui(c) {
  c = String(c || '').replace(/\D/g, '');
  return c.length === 13 ? c.slice(0, 4) + ' ' + c.slice(4, 9) + ' ' + c.slice(9) : c;
}

// Para probar el enlace desde el navegador
function doGet() {
  return respuesta({ ok: true, mensaje: 'El Lector de Nombres está conectado.' });
}

function respuesta(obj) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
