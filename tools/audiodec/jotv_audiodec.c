/*
 * Decodificador de áudio do som de outra fonte nas TVs (webOS e Samsung) e no que mais precisar.
 *
 * Recebe pacotes já separados do container (MP4, Matroska ou TS, que o JavaScript lê) e devolve PCM
 * float estéreo na taxa de origem. A mistura para estéreo (5.1 e 7.1 viram 2 canais, sem o LFE) fica
 * por conta do swresample, então o JavaScript só enxerga dois planos de float.
 *
 * Só usa o libavcodec, o libswresample e o libavutil do ffmpeg, licença LGPL 2.1 ou mais nova,
 * compilados por tools/audiodec/build.sh com somente os decodificadores de áudio que importam.
 */
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <emscripten.h>
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/downmix_info.h>
#include <libavutil/log.h>
#include <libavutil/mem.h>
#include <libavutil/opt.h>
#include <libavutil/samplefmt.h>
#include <libswresample/swresample.h>

typedef struct {
    AVCodecContext *ctx;
    AVPacket *pkt;
    AVFrame *frame;
    SwrContext *swr;
    float *plane[2];
    int cap;        /* amostras por canal que cabem em cada plano */
    int len;        /* amostras por canal já escritas */
    int rate;       /* taxa de saída, a do primeiro quadro do bloco */
    int channels;   /* canais do que o decodificador entrega, 0 antes do primeiro quadro */
    int bad;        /* pacotes recusados pelo decodificador desde o começo */
    AVChannelLayout in; /* o que a mistura montada espera receber */
    int in_format;
    int in_rate;
} Dec;

static int grow(Dec *d, int need) {
    if (d->len + need <= d->cap) return 0;
    int cap = d->cap ? d->cap : 8192;
    while (cap < d->len + need) cap *= 2;
    for (int i = 0; i < 2; i++) {
        float *p = (float *)realloc(d->plane[i], (size_t)cap * sizeof(float));
        if (!p) return -1;
        d->plane[i] = p;
    }
    d->cap = cap;
    return 0;
}

static void drop_swr(Dec *d) {
    if (d->swr) swr_free(&d->swr);
}

EMSCRIPTEN_KEEPALIVE
Dec *jotv_open(const char *name, int channels, int rate, const uint8_t *extra, int extra_size) {
    /* Aviso do ffmpeg (por exemplo o Opus sem marcação de tempo nos pacotes) não ajuda quem usa a TV e entope o console. */
    av_log_set_level(AV_LOG_ERROR);
    const AVCodec *codec = avcodec_find_decoder_by_name(name);
    if (!codec) return NULL;
    Dec *d = (Dec *)calloc(1, sizeof(Dec));
    if (!d) return NULL;
    d->ctx = avcodec_alloc_context3(codec);
    d->pkt = av_packet_alloc();
    d->frame = av_frame_alloc();
    if (!d->ctx || !d->pkt || !d->frame) goto fail;
    if (rate > 0) d->ctx->sample_rate = rate;
    if (channels > 0) av_channel_layout_default(&d->ctx->ch_layout, channels);
    if (extra && extra_size > 0) {
        d->ctx->extradata = (uint8_t *)av_mallocz((size_t)extra_size + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!d->ctx->extradata) goto fail;
        memcpy(d->ctx->extradata, extra, (size_t)extra_size);
        d->ctx->extradata_size = extra_size;
    }
    if (avcodec_open2(d->ctx, codec, NULL) < 0) goto fail;
    d->rate = d->ctx->sample_rate;
    return d;
fail:
    if (d->ctx) avcodec_free_context(&d->ctx);
    if (d->pkt) av_packet_free(&d->pkt);
    if (d->frame) av_frame_free(&d->frame);
    free(d);
    return NULL;
}

/* O pacote precisa estar numa área com pelo menos 64 bytes zerados depois do fim (AV_INPUT_BUFFER_PADDING_SIZE). */
EMSCRIPTEN_KEEPALIVE
int jotv_decode(Dec *d, const uint8_t *data, int size) {
    int added = 0;
    d->pkt->data = (uint8_t *)data;
    d->pkt->size = size;
    int r = avcodec_send_packet(d->ctx, d->pkt);
    if (r < 0) { d->bad++; return r; }
    for (;;) {
        r = avcodec_receive_frame(d->ctx, d->frame);
        if (r == AVERROR(EAGAIN) || r == AVERROR_EOF) break;
        if (r < 0) { d->bad++; return r; }
        /* A faixa pode trocar de canais, de formato ou de taxa no meio (AC-3 que passa de 5.1 para estéreo, DTS-HD que começa só com o
           núcleo). A mistura antiga leria o quadro novo errado, e o som sairia em chiado até o fim do bloco. */
        if (d->swr && (d->in_format != d->frame->format || d->in_rate != d->frame->sample_rate || av_channel_layout_compare(&d->in, &d->frame->ch_layout))) drop_swr(d);
        if (!d->swr) {
            if (!d->len) d->rate = d->frame->sample_rate;
            AVChannelLayout stereo = AV_CHANNEL_LAYOUT_STEREO;
            AVChannelLayout in = d->frame->ch_layout;
            if (in.order == AV_CHANNEL_ORDER_UNSPEC) av_channel_layout_default(&in, in.nb_channels > 0 ? in.nb_channels : 2);
            /* A mistura segue o que o ffmpeg e o mpv fazem. Os níveis de centro e surround vêm do que o fluxo declara (AC-3 e E-AC-3
               mandam isso no quadro) e, sem aviso, valem os padrões do swresample. Sem normalizar, igual a eles. */
            AVFrameSideData *sd = av_frame_get_side_data(d->frame, AV_FRAME_DATA_DOWNMIX_INFO);
            if (swr_alloc_set_opts2(&d->swr, &stereo, AV_SAMPLE_FMT_FLTP, d->rate, &in, (enum AVSampleFormat)d->frame->format, d->frame->sample_rate, 0, NULL) < 0) {
                drop_swr(d);
                av_frame_unref(d->frame);
                return -1;
            }
            if (sd && sd->size >= sizeof(AVDownmixInfo)) {
                const AVDownmixInfo *dm = (const AVDownmixInfo *)sd->data;
                av_opt_set_double(d->swr, "center_mix_level", dm->center_mix_level, 0);
                av_opt_set_double(d->swr, "surround_mix_level", dm->surround_mix_level, 0);
            }
            if (swr_init(d->swr) < 0) {
                drop_swr(d);
                av_frame_unref(d->frame);
                return -1;
            }
            d->channels = d->frame->ch_layout.nb_channels;
            d->in_format = d->frame->format;
            d->in_rate = d->frame->sample_rate;
            if (av_channel_layout_copy(&d->in, &d->frame->ch_layout) < 0) { av_frame_unref(d->frame); return -2; }
        }
        int n = d->frame->nb_samples, room = swr_get_out_samples(d->swr, n) + 64;
        if (grow(d, room) < 0) { av_frame_unref(d->frame); return -2; }
        uint8_t *out[2] = { (uint8_t *)(d->plane[0] + d->len), (uint8_t *)(d->plane[1] + d->len) };
        int got = swr_convert(d->swr, out, room, (const uint8_t **)d->frame->extended_data, n);
        av_frame_unref(d->frame);
        if (got < 0) return got;
        d->len += got;
        added += got;
    }
    return added;
}

EMSCRIPTEN_KEEPALIVE float *jotv_plane(Dec *d, int i) { return d->plane[i & 1]; }
EMSCRIPTEN_KEEPALIVE int jotv_len(Dec *d) { return d->len; }
EMSCRIPTEN_KEEPALIVE int jotv_rate(Dec *d) { return d->rate; }
EMSCRIPTEN_KEEPALIVE int jotv_channels(Dec *d) { return d->channels; }
EMSCRIPTEN_KEEPALIVE int jotv_bad(Dec *d) { return d->bad; }
EMSCRIPTEN_KEEPALIVE void jotv_clear(Dec *d) { d->len = 0; }

/* Esquece o estado entre dois trechos que não são vizinhos (busca no filme). */
EMSCRIPTEN_KEEPALIVE
void jotv_reset(Dec *d) {
    avcodec_flush_buffers(d->ctx);
    drop_swr(d);
    d->len = 0;
}

EMSCRIPTEN_KEEPALIVE
void jotv_close(Dec *d) {
    if (!d) return;
    drop_swr(d);
    av_channel_layout_uninit(&d->in);
    avcodec_free_context(&d->ctx);
    av_packet_free(&d->pkt);
    av_frame_free(&d->frame);
    free(d->plane[0]);
    free(d->plane[1]);
    free(d);
}
