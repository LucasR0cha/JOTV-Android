# Decodificador de áudio das TVs

O som de outra fonte nas TVs (webOS e Samsung) tem de decodificar o áudio da outra fonte sem usar o player da TV, que só toca uma mídia por vez. O Web Audio da TV decodifica AAC e MP3, mas não AC-3, E-AC-3, DTS, TrueHD, Opus, Vorbis nem FLAC, que são o som da maior parte dos filmes em MKV. Esta pasta compila o decodificador do FFmpeg para WebAssembly e para JavaScript puro, e o motor (`src/js/dualaudio.js`) baixa o arquivo só quando uma fonte precisa dele.

## Arquivos

| Arquivo | Para quê |
|---|---|
| `jotv_audiodec.c` | Cola em C entre o FFmpeg e o JavaScript. Abre um decodificador, recebe pacotes, devolve PCM float estéreo e mistura 5.1 e 7.1 para dois canais |
| `build.sh` | Baixa o FFmpeg 7.1.1 (com o SHA-256 fixado), compila com o Emscripten e liga os dois módulos |
| `lower.mjs` | Reescreve a saída do Emscripten para o motor mais velho de cada módulo e grava só em ASCII |
| `LICENSE-ffmpeg.txt` | Aviso de licença e de código-fonte, copiado junto com os módulos |

## O que sai

| Módulo | Motor mínimo | Quem usa |
|---|---|---|
| `jotv-audiodec.js` (WebAssembly embutido) | Chromium 75 | webOS 6 e Tizen 6.0 (TVs de 2021) em diante |
| `jotv-audiodec-asm.js` (JavaScript puro) | Chromium 47 | todas as TVs mais velhas, com ou sem WebAssembly |

O binário WebAssembly que o Emscripten atual gera usa memória em bloco (com a seção datacount), extensão de sinal e conversão de ponto flutuante sem trap, recursos do Chromium 74 e 75. A LG e a Samsung de 2020 (Chromium 68 e 69) têm WebAssembly, mas recusam esse binário ("Wasm decoding failed: unexpected section: Code"). Por isso o motor (`dualaudio.js`) valida antes um módulo de prova com um pouco de cada recurso. Passou, carrega o WebAssembly. Não passou, vai direto ao asm.js. Se mesmo assim o WebAssembly falhar ao abrir, o asm.js entra no lugar. `App.dualAudio.decoder` diz qual dos dois está em uso. Os arquivos ficam em `lib/audiodec` do webOS e do Tizen (as duas pastas são iguais) e só são lidos quando a fonte escolhida tem um som que o navegador da TV não decodifica.

Pendente. Recompilar o WebAssembly com `-sMIN_CHROME_VERSION=57` (e as flags `-mno-bulk-memory -mno-sign-ext -mno-nontrapping-fptoint` no FFmpeg também) devolve a velocidade do WebAssembly às TVs de 2020, que hoje ficam no asm.js, mais lento.

O FFmpeg entra só com os decodificadores `aac`, `ac3`, `eac3`, `dca`, `truehd`, `mlp`, `opus`, `vorbis` e `flac`, sem código GPL e sem código de vídeo. O `aac` serve ao HE-AAC e ao AAC com layout de canais próprio, que o decodificador do navegador não aceita em ADTS. O AAC comum e o MP3 continuam pelo navegador.

## Compilar

Precisa do Emscripten. O resultado vai para a pasta dada e depois passa pelo `lower.mjs`.

No Linux (no Arch, `pacman -S emscripten`).

```sh
bash tools/audiodec/build.sh /root/audiodec-out
```

No Windows, pelo Git Bash, com o emsdk do Emscripten numa pasta qualquer. Em 25/12/2026, com o Emscripten 7.0.5, o `configure` e o `make` foram rodados à mão com esses mesmos passos e a ligação pelo script. O `make` pode ser o do NDK do Android. O `configure` leva uns 15 minutos, porque testa um recurso por vez, e a compilação uns 5.

```sh
./emsdk install latest && ./emsdk activate latest && source ./emsdk_env.sh
export MAKE="$LOCALAPPDATA/Android/Sdk/ndk/<versão>/prebuilt/windows-x86_64/bin/make.exe"
WORK=/c/caminho/para/rascunho bash tools/audiodec/build.sh /c/caminho/para/saida
```

Depois, nos dois casos.

```sh
node tools/audiodec/lower.mjs <pasta com a saída do build.sh> webos/lib/audiodec
cp webos/lib/audiodec/* tizen/lib/audiodec/
```

O `lower.mjs` usa o esbuild (de `tools/tizen-torrent`) e o Babel (de `tools/plugin-runtime`), que já têm `node_modules` no repositório. Sem os dois ele avisa qual falta. Rodar o `build.sh` de novo só religa os módulos, porque o FFmpeg compilado fica guardado em `~/jotv-audiodec-build` (ou na pasta de `WORK`). Mudou a lista de decodificadores, apague `install-wasm` e `src-wasm` dessa pasta.

## Testar

O repositório público do JOTV tem só o app Android e esta pasta. Os testes, `webos/`, `tizen/` e as ferramentas que o `lower.mjs` procura não estão lá. O `build.sh` funciona sozinho.

```sh
node tests/audiodec.test.cjs                                              # WebAssembly
node tests/audiodec.test.cjs webos/lib/audiodec/jotv-audiodec-asm.js      # asm.js
node tests/dualaudio-tv.test.cjs webos                                    # motor inteiro num Chromium moderno
node tests/dualaudio-old-chrome.test.cjs webos                            # motor com asm.js num Chromium 47
```

O primeiro gera sons com o ffmpeg, separa os pacotes e confere o resultado contra o que o próprio ffmpeg decodifica. Ele também cobre a faixa que muda de canais e de taxa no meio. Os outros dois rodam o motor de verdade contra arquivos MP4 e MKV gerados pelo ffmpeg.

## Limites conhecidos

- No JavaScript puro o E-AC-3 leva uns 4 segundos para decodificar um bloco de 8 segundos num PC. Numa TV de 2017 pode ficar mais lento que o som. O motor mede isso no primeiro bloco e avisa "Esta TV é lenta demais para decodificar o som dessa fonte" em vez de deixar a imagem parando. Só uma TV de verdade diz onde fica o limite.
- O decodificador devolve estéreo. O som de 5.1 e 7.1 é misturado com os níveis que o próprio fluxo declara (como o ffmpeg e o mpv fazem), sem normalizar.
- Opus, Vorbis, TrueHD e DTS foram testados com sons gerados pelo ffmpeg. Arquivos de fontes reais variam mais.
