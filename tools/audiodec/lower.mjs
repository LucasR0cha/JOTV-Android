// Passo final da build do decodificador de áudio das TVs. O Emscripten solta JavaScript de hoje (async, ?., globalThis),
// que o motor das TVs antigas não lê. Este passo reescreve os dois arquivos para o motor mais velho de cada um.
//   jotv-audiodec.js      WebAssembly, Chromium 58 em diante (webOS 5, Tizen 5.5)
//   jotv-audiodec-asm.js  JavaScript puro, Chromium 47 em diante (Tizen 3.0 a 5.0, webOS 4)
// Saída só em ASCII, porque o binário vai dentro do arquivo como texto e uma leitura em outra codificação o estraga.
// Roda com node tools/audiodec/lower.mjs <pasta da saída do build.sh> <pasta de destino>
import { copyFileSync, existsSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const [from, to] = [process.argv[2], process.argv[3]];
if (!from || !to) throw new Error('Uso: node tools/audiodec/lower.mjs <saída do build.sh> <destino>');

const require = createRequire(import.meta.url);
/** Procura um pacote do npm nas pastas de ferramentas que já têm node_modules (nenhuma instalação nova). */
function load(name) {
  for (const tool of ['audiodec', 'tizen-torrent', 'tizen-legacy', 'plugin-runtime']) {
    try { return require(join(here, '..', tool, 'node_modules', name)); } catch (e) { /* tenta o próximo */ }
  }
  throw new Error(name + ' não encontrado. Rode npm install em tools/plugin-runtime (Babel) e em tools/tizen-torrent (esbuild).');
}
const esbuild = load('esbuild');
mkdirSync(resolve(to), { recursive: true });

/** O esbuild reescreve a sintaxe nova até o Chromium 58. Mais velho que isso ele não consegue (async e argumento padrão), então o Babel entra antes. */
function lowerWithBabel(code) {
  const babel = load('@babel/core');
  return babel.transformSync(code, {
    presets: [[load('@babel/preset-env'), { targets: { chrome: '47' }, modules: false, loose: true }]],
    sourceType: 'script', compact: true, comments: false, configFile: false, babelrc: false
  }).code;
}

for (const [file, target, babel] of [['jotv-audiodec.js', 'chrome58', false], ['jotv-audiodec-asm.js', 'chrome47', true]]) {
  const src = join(resolve(from), file);
  if (!existsSync(src)) { console.log('sem ' + file + ', pulado'); continue; }
  let code = readFileSync(src, 'utf8');
  if (babel) code = lowerWithBabel(code);
  const out = esbuild.transformSync(code, { loader: 'js', target, charset: 'ascii', minifyWhitespace: true, legalComments: 'none', sourcefile: file });
  // O motor antigo não tem globalThis (Chromium até 70) e sem ele o arquivo nem começa.
  const final = '(function(){if(typeof globalThis==="undefined")window.globalThis=window})();' + out.code;
  writeFileSync(join(resolve(to), file), final);
  console.log(file, target, Buffer.byteLength(final) + ' bytes');
}
// Aviso de licença e de código-fonte, que acompanha o decodificador onde ele for.
copyFileSync(join(here, 'LICENSE-ffmpeg.txt'), join(resolve(to), 'LICENSE-ffmpeg.txt'));
