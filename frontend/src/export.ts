// Les guillemets CSV protègent les séparateurs, pas les formules de tableur.
// Le préfixe apostrophe force les valeurs suspectes à rester du texte.
export function toCsv(rows: string[][]) {
  return rows.map(row => row.map(value => {
    const text = /^\s*[=+@-]|^[\t\r\n]/.test(value) ? "'" + value : value;
    return '"' + text.replaceAll('"', '""') + '"';
  }).join(",")).join("\r\n");
}

export function download(filename: string, content: string) {
  const type = filename.endsWith(".json") ? "application/json" : "text/csv;charset=utf-8";
  const url = URL.createObjectURL(new Blob([content], { type }));
  const link = document.createElement("a");
  link.href = url;
  link.download = filename;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
