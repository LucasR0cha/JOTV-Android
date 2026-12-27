#!/bin/bash
# Compila o decodificador de áudio das TVs (ffmpeg + jotv_audiodec.c) para WebAssembly.
# Roda num Linux com Emscripten (no Arch, pacman -S emscripten) ou no Git Bash do Windows com o emsdk, com bash tools/audiodec/build.sh e a pasta
# de saída como argumento. O README diz como preparar o Windows.
# Gera jotv-audiodec.js (WebAssembly embutido, arquivo único) e jotv-audiodec-asm.js (asm.js, para navegador sem WebAssembly).
# Depois disso roda tools/audiodec/lower.mjs, que reescreve os dois para os motores antigos das TVs.
set -euo pipefail

FFMPEG_VERSION=7.1.1
FFMPEG_URL="https://ffmpeg.org/releases/ffmpeg-${FFMPEG_VERSION}.tar.xz"
# Hash do ffmpeg-7.1.1.tar.xz baixado em 15/11/2026. Se mudar, o build para antes de compilar.
FFMPEG_SHA256="${FFMPEG_SHA256:-733984395e0dbbe5c046abda2dc49a5544e7e0e1e2366bba849222ae9e3a03b1}"

HERE=$(cd "$(dirname "$0")" && pwd)
WORK="${WORK:-$HOME/jotv-audiodec-build}"
OUT="${1:-$HERE/dist}"
mkdir -p "$WORK" "$OUT"

# shellcheck disable=SC1091
source /etc/profile.d/emscripten.sh 2>/dev/null || true
[ -n "${EMSDK:-}" ] || export PATH=/usr/lib/emscripten:$PATH
# No Windows o emconfigure e o emmake não abrem script de shell, e não fazem falta porque as ferramentas vão por parâmetro. O configure também
# não entende a pasta temporária com barra invertida.
MAKE="${MAKE:-make}" CONFIGURE="emconfigure ./configure" EMMAKE=emmake
case "$(uname -s)" in MINGW*|MSYS*)
  CONFIGURE="sh ./configure --host-cc=emcc" EMMAKE=
  mkdir -p "$WORK/tmp"; export TMPDIR="$WORK/tmp" TMP="$WORK/tmp" TEMP="$WORK/tmp" ;;
esac
command -v emcc >/dev/null || { echo "Emscripten não encontrado"; exit 1; }
echo "emcc $(emcc --version 2>/dev/null | head -1)"

cd "$WORK"
if [ ! -f "ffmpeg-${FFMPEG_VERSION}.tar.xz" ]; then
  curl -fsSL -o "ffmpeg-${FFMPEG_VERSION}.tar.xz" "$FFMPEG_URL"
fi
HASH=$(sha256sum "ffmpeg-${FFMPEG_VERSION}.tar.xz" | cut -d' ' -f1)
echo "sha256 do ffmpeg-${FFMPEG_VERSION}.tar.xz ${HASH}"
if [ -n "$FFMPEG_SHA256" ] && [ "$HASH" != "$FFMPEG_SHA256" ]; then
  echo "O arquivo do ffmpeg não bate com o hash fixado"; exit 1
fi

# aac só entra para o HE-AAC e o AAC com layout de canais próprio, que o decodificador do navegador não aceita em ADTS.
DECODERS=aac,ac3,eac3,dca,truehd,mlp,opus,vorbis,flac

build_ffmpeg() {
  local name="$1" extra="$2"
  local src="$WORK/src-${name}" prefix="$WORK/install-${name}"
  if [ -f "$prefix/lib/libavcodec.a" ]; then return; fi
  rm -rf "$src" "$prefix"
  mkdir -p "$src"
  tar -xJf "ffmpeg-${FFMPEG_VERSION}.tar.xz" -C "$src" --strip-components=1
  (
    cd "$src"
    $CONFIGURE \
      --prefix="$prefix" \
      --target-os=none --arch=x86_32 --enable-cross-compile \
      --cc=emcc --cxx=em++ --ar=emar --ranlib=emranlib --nm=emnm \
      --disable-everything --disable-programs --disable-doc --disable-debug --disable-stripping \
      --disable-autodetect --disable-asm --disable-inline-asm --disable-runtime-cpudetect \
      --disable-network --disable-pthreads --disable-w32threads --disable-os2threads \
      --disable-avformat --disable-avdevice --disable-avfilter --disable-swscale --disable-postproc \
      --enable-avcodec --enable-avutil --enable-swresample \
      --enable-decoder=${DECODERS} \
      --extra-cflags="-O3 ${extra}"
    $EMMAKE "$MAKE" -j"${JOBS:-$(nproc)}"
    $EMMAKE "$MAKE" install
  )
}

link_module() {
  local name="$1" file="$2"; shift 2
  emcc -O3 "$HERE/jotv_audiodec.c" -I"$WORK/install-${name}/include" -L"$WORK/install-${name}/lib" \
    -lswresample -lavcodec -lavutil -lm -o "$OUT/$file" \
    -sMODULARIZE=1 -sEXPORT_NAME=JotvAudioDec -sSINGLE_FILE=1 -sENVIRONMENT=web,worker,node \
    -sFILESYSTEM=0 -sALLOW_MEMORY_GROWTH=1 -sINITIAL_MEMORY=33554432 -sSTACK_SIZE=1048576 -sASSERTIONS=0 \
    -sNO_EXIT_RUNTIME=1 -sMALLOC=emmalloc \
    -sEXPORTED_FUNCTIONS=_malloc,_free,_jotv_open,_jotv_decode,_jotv_plane,_jotv_len,_jotv_rate,_jotv_channels,_jotv_bad,_jotv_clear,_jotv_reset,_jotv_close \
    -sEXPORTED_RUNTIME_METHODS=HEAPU8,HEAPF32 "$@"
  ls -l "$OUT/$file"
}

echo "== WebAssembly"
build_ffmpeg wasm ""
link_module wasm jotv-audiodec.js

if [ "${ASMJS:-1}" = "1" ]; then
  # Mesmos objetos do WebAssembly. O Emscripten converte o resultado em JavaScript puro (wasm2js), para a TV sem WebAssembly.
  echo "== asm.js"
  link_module wasm jotv-audiodec-asm.js -sWASM=0
fi
echo "PRONTO"
