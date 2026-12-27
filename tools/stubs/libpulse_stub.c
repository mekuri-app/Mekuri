/*
 * Minimal libpulse.so.0 stub.
 *
 * The emulator's bundled QEMU links against PulseAudio for host audio output.
 * PulseAudio is not present in this minimal container and no audio device is
 * available anyway, so the emulator is always started with -no-audio.  The
 * stub only has to satisfy the dynamic linker and the handful of calls QEMU
 * makes while probing for a usable audio backend.
 *
 * Any call that would need a real server returns a benign failure value:
 *   - context/stream factories return NULL,
 *   - pa_stream_connect_* returns PA_STREAM_FAILED (-1),
 *   - state getters return PA_CONTEXT_UNCONNECTED (0).
 */

#include <stddef.h>

typedef void pa_context;
typedef void pa_stream;
typedef void pa_threaded_mainloop;
typedef void pa_mainloop_api;
typedef void pa_operation;

#define PA_STREAM_FAILED (-1)
#define PA_CONTEXT_UNCONNECTED 0

pa_context *pa_context_new(const char *server, const char *name) {
    (void)server; (void)name;
    return NULL;
}

int pa_context_connect(pa_context *c, const char *server, const char *name, int flags) {
    (void)c; (void)server; (void)name; (void)flags;
    return -1;
}

void pa_context_disconnect(pa_context *c) { (void)c; }
int pa_context_errno(pa_context *c) { (void)c; return 0; }
int pa_context_get_state(pa_context *c) { (void)c; return PA_CONTEXT_UNCONNECTED; }
void pa_context_set_state_callback(pa_context *c, void *cb, void *u) { (void)c; (void)cb; (void)u; }
void pa_context_unref(pa_context *c) { (void)c; }

int pa_context_set_sink_input_mute(pa_context *c, unsigned int idx, int mute, void *cb, void *u) {
    (void)c; (void)idx; (void)mute; (void)cb; (void)u; return 0;
}

int pa_context_set_sink_input_volume(pa_context *c, unsigned int idx, const void *v, void *cb, void *u) {
    (void)c; (void)idx; (void)v; (void)cb; (void)u; return 0;
}

int pa_context_set_source_mute_by_index(pa_context *c, unsigned int idx, int mute, void *cb, void *u) {
    (void)c; (void)idx; (void)mute; (void)cb; (void)u; return 0;
}

int pa_context_set_source_volume_by_index(pa_context *c, unsigned int idx, const void *v, void *cb, void *u) {
    (void)c; (void)idx; (void)v; (void)cb; (void)u; return 0;
}

void pa_cvolume_init(void *v) { (void)v; }

pa_stream *pa_stream_new(pa_context *c, const char *name, const void *ss) {
    (void)c; (void)name; (void)ss; return NULL;
}

int pa_stream_connect_playback(pa_stream *s, const void *dev, const void *attr, unsigned int flags,
                               const void *cb, void *u) {
    (void)s; (void)dev; (void)attr; (void)flags; (void)cb; (void)u;
    return PA_STREAM_FAILED;
}

int pa_stream_connect_record(pa_stream *s, const void *dev, const void *attr, unsigned int flags,
                              const void *cb, void *u) {
    (void)s; (void)dev; (void)attr; (void)flags; (void)cb; (void)u;
    return PA_STREAM_FAILED;
}

int pa_stream_cork(pa_stream *s, int enable) { (void)s; (void)enable; return 0; }
int pa_stream_drop(pa_stream *s) { (void)s; return 0; }
unsigned int pa_stream_get_device_index(const pa_stream *s) { (void)s; return 0; }
unsigned int pa_stream_get_index(const pa_stream *s) { (void)s; return 0; }
int pa_stream_get_state(const pa_stream *s) { (void)s; return 0; }
int pa_stream_is_corked(const pa_stream *s) { (void)s; return 0; }
void pa_stream_set_read_callback(pa_stream *s, void *cb, void *u) { (void)s; (void)cb; (void)u; }
void pa_stream_set_state_callback(pa_stream *s, void *cb, void *u) { (void)s; (void)cb; (void)u; }
void pa_stream_set_write_callback(pa_stream *s, void *cb, void *u) { (void)s; (void)cb; (void)u; }
void pa_stream_unref(pa_stream *s) { (void)s; }
unsigned long pa_stream_writable_size(const pa_stream *s) { (void)s; return 0; }
int pa_stream_write(pa_stream *s, const void *d, size_t n, void *cb, void *u) {
    (void)s; (void)d; (void)n; (void)cb; (void)u; return 0;
}

const char *pa_strerror(int err) { (void)err; return "pulseaudio stub"; }
void pa_operation_unref(pa_operation *o) { (void)o; }

pa_threaded_mainloop *pa_threaded_mainloop_new(void) { return NULL; }
pa_mainloop_api *pa_threaded_mainloop_get_api(pa_threaded_mainloop *m) { (void)m; return NULL; }
void pa_threaded_mainloop_lock(pa_threaded_mainloop *m) { (void)m; }
void pa_threaded_mainloop_unlock(pa_threaded_mainloop *m) { (void)m; }
int pa_threaded_mainloop_start(pa_threaded_mainloop *m) { (void)m; return 0; }
void pa_threaded_mainloop_stop(pa_threaded_mainloop *m) { (void)m; }
void pa_threaded_mainloop_signal(pa_threaded_mainloop *m, int sig) { (void)m; (void)sig; }
void pa_threaded_mainloop_free(pa_threaded_mainloop *m) { (void)m; }
int pa_threaded_mainloop_wait(pa_threaded_mainloop *m) { (void)m; return 0; }
size_t pa_usec_to_bytes(pa_threaded_mainloop *m, size_t usec) { (void)m; return usec; }
